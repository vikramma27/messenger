package app.relay.ui

import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.platform.LocalDensity
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.PagingConfig
import androidx.paging.compose.itemKey
import app.relay.R
import app.relay.calls.rememberCaller
import app.relay.core.Bond
import app.relay.core.ChatItem
import app.relay.core.ChatKind
import app.relay.core.Contact
import app.relay.core.Everyone
import app.relay.core.FileKind
import app.relay.core.FileRow
import app.relay.core.FileState
import app.relay.core.Message
import app.relay.core.MessageItem
import app.relay.core.MessageKind
import app.relay.core.Notes
import app.relay.work.ShareProvider
import kotlin.math.ceil
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Where the list starts: how many messages are new, and the position to show first. [top]: the message that had come last when the page opened. */
private class Start(val fresh: Int, val index: Int, val draft: String, val first: String?, val names: String = "", val top: Long = 0, /** How many messages stand from the first new one down to the newest. */ val behind: Int = 0)

/**
 * How far one has read while the page is open, as its thread shows it. It is only drawn; what counts as read is decided elsewhere.
 * [behind]: so many of the newest messages have not been in sight yet, the last of them perhaps in part.
 */
private class ReadSoFar(behind: Int) { var behind by mutableFloatStateOf(behind.toFloat()) }

/** So many of the newest messages lie below the edge of the page, the last of them perhaps in part. [below]: rows that stand under the newest one. */
private fun LazyListState.outOfSight(below: Int): Float {
    val l = layoutInfo
    val low = l.visibleItemsInfo.firstOrNull { it.index > below } ?: return Float.MAX_VALUE
    return low.index - 1 - below + ((l.viewportStartOffset - low.offset) / low.size.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
}

@Composable
fun Conversation(chat: String, jump: String?, embedded: Boolean = false, write: Boolean = false, /** The words by which [jump] was found: the chat opens with them marked. */ find: String? = null, reply: String? = null) = key(chat) {
    val a = LocalActs.current
    val start by produceState<Start?>(null) {
        value = a.engine.tx {
            val waiting = unread(chat)
            val fresh = waiting.size
            val target = jump?.let(::message)
            Start(fresh, if (target != null) (if (!embedded && chat(chat)?.kind == ChatKind.SELF) newerNotes(chat, target.at, target.id) else newerThan(chat, target.at, target.id)) else if (fresh > 6) fresh - 1 else 0, a.graph.going.without(chat, chat(chat)?.draft.orEmpty()), waiting.firstOrNull()?.guid, with(a.chats) { namesOf(chat) }, latest(chat, 5).maxOfOrNull { it.message.id } ?: 0, waiting.firstOrNull()?.let { newerThan(chat, it.at, it.id) + 1 } ?: 0)
        }
    }
    val item by remember { a.dao.chatFlow(chat) }.collectAsStateWithLifecycle(null)
    val s = start
    val x = item
    if (s == null || x == null) Column(Modifier.fillMaxSize()) { if (!embedded) TopBar("", LocalNav.current::back) } else Dyed(chat) { Open(x, s, jump, embedded, write, find, reply) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Open(x: ChatItem, start: Start, jump: String?, embedded: Boolean, write: Boolean = false, find: String? = null, reply: String? = null) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = Ui.c
    val e = a.engine
    val context = LocalContext.current
    val chat = x.chat.id
    val group = x.chat.kind == ChatKind.GROUP
    val scope = rememberCoroutineScope()
    val me = e.me.collectAsStateWithLifecycle().value?.id ?: return
    val s by e.settings.collectAsStateWithLifecycle()
    val everyone by remember { a.dao.everyoneFlow() }.collectAsStateWithLifecycle(emptyList())
    val members by remember { a.dao.peopleFlow(chat) }.collectAsStateWithLifecycle(emptyList())
    val who = remember(everyone) { everyone.associateBy { it.id } }
    val names by rememberUpdatedState(who)
    // Messages that come while the chat is open are woven in once; the ones already there when it opened just stand.
    val opened = remember { e.now() }
    val woven = remember { HashSet<String>() }
    fun name(id: String) = if (id == me) "You" else names[id]?.shown ?: "Somebody"
    // Notes to oneself: all of them for the cloth, and the kind that is chosen under it.
    val self = x.chat.kind == ChatKind.SELF && !embedded
    val notes by remember { if (self) a.dao.notesFlow(chat) else flowOf(null) }.collectAsStateWithLifecycle(null)
    var sieve by rememberSaveable { mutableStateOf("") }
    val tag = if (sieve.startsWith("#")) sieve.drop(1) else ""
    val what = remember(sieve, notes) { if (sieve.isEmpty()) Notes.ALL else if (tag.isNotEmpty()) Notes.TAGGED else sieves(notes.orEmpty()).find { it.key == sieve }?.what ?: Notes.ALL }
    val rows = remember(notes, what, tag) { notes.orEmpty().filter { it.fits(what, tag) }.let { if (what == Notes.TAGGED) it.take(Notes.MOST) else it } }
    val tagged = remember(rows, what) { if (what == Notes.TAGGED) rows.map { it.guid } else emptyList() }
    val namedNow by rememberUpdatedState(tagged)
    val items = pages(if (self) Triple(chat, what, tag) else chat, PagingConfig(60, 40, true, 120, jumpThreshold = 300), tagged) {
        when (what) { Notes.ALL -> if (self) a.dao.notesPage(chat, what) else a.dao.page(chat); Notes.TAGGED -> a.dao.notesNamed(chat, namedNow); else -> a.dao.notesPage(chat, what) }
    }
    val paged by rememberUpdatedState(items)
    val list = rememberLazyListState()
    var placed by remember { mutableStateOf(start.index == 0) } // false until the list shows the message it shall open at
    var lit by remember { mutableStateOf(jump) }
    val w = rememberSaveable(saver = Writing.saver) { Writing(start.draft).apply { named += Writing.pairs(start.names) } } // also the answer or the change in progress, after the lock or turning
    LaunchedEffect(w) { w.reread { g -> a.engine.tx { message(g) } } }
    // The answered message was deleted meanwhile, here or by its sender: the bar goes too (a status answered is not a message).
    val answering = w.reply?.guid
    LaunchedEffect(answering) {
        if (answering != null) a.dao.messageFlow(answering).collect { x ->
            val m = x?.message
            val went = if (m == null) a.engine.tx { story(answering) } == null else m.deleted || m.away > 0
            if (went && w.reply?.guid == answering) w.reply = null
        }
    }
    var picked by remember { mutableStateOf(emptyMap<String, MessageItem>()) }
    var actions by remember { mutableStateOf<MessageItem?>(null) }
    var files by rememberSaveable { mutableStateOf<List<Uri>?>(null) } // what was picked is still here after the lock
    var asDocs by rememberSaveable { mutableStateOf(false) }
    var camera by rememberSaveable { mutableStateOf(false) } // taken here, so that the answer in progress goes with the photo
    var shot by rememberSaveable { mutableStateOf(false) } // the files are the camera's: thrown away, they go
    var seeking by rememberSaveable { mutableStateOf(find != null) }
    var sought by rememberSaveable { mutableStateOf(find.orEmpty()) }
    var stands by rememberSaveable { mutableStateOf(if (find != null) jump else null) } // the message the search is at, once the list shows it
    var asking by remember { mutableStateOf(false) } // the keyboard writes what is looked for
    var dating by rememberSaveable { mutableStateOf(false) }
    val marks = remember(seeking, sought, stands) { if (seeking) Sought(sought, stands) else null }
    val later by remember { a.dao.laterFlow(chat) }.collectAsStateWithLifecycle(emptyList())
    val next = if (embedded) emptyList() else later.take(3)
    val ahead = if (next.isEmpty()) 0 else next.size + 1 + (if (later.size > next.size) 1 else 0) // rows below the NOW line
    val pluck = rememberPluck()
    val still = Ui.still
    val stage = rememberTheatre()?.also { it.rows = list }
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    val call = rememberCaller()
    val admin = members.find { it.contact.id == me }?.admin == true

    LifecycleResumeEffect(chat) {
        (if (embedded) e.beside else e.open).value = chat
        a.run { chats.read(chat); if (x.chat.kind == ChatKind.DIRECT) chats.hereIAm(listOf(chat)) else chats.hereIAm(engine.tx { members(chat) }.takeIf { it.size <= app.relay.core.Engine.SMALL_GROUP }.orEmpty().filter { it != me }) }
        onPauseOrDispose { (if (embedded) e.beside else e.open).compareAndSet(chat, null) }
    }
    val looks = LocalLooks.current; val dyes = Ui.c.dyes; val ownInk = Ui.c.text
    // Stay at the newest message, unless the person has scrolled away to read.
    val newest = if (items.itemCount > 0) items.peek(0) else null
    val low by rememberUpdatedState(ahead)
    val away by remember { derivedStateOf { list.firstVisibleItemIndex > 3 + low } }
    LaunchedEffect(ahead) { if (placed && list.firstVisibleItemIndex <= ahead + 1) list.scrollToItem(0) }
    /** Shows a message with some of what came after it below. */
    suspend fun show(index: Int, part: Float) = list.scrollToItem(index + 1 + low, -(list.layoutInfo.viewportSize.height * part).toInt())
    LaunchedEffect(Unit) {
        if (placed) return@LaunchedEffect
        withTimeoutOrNull(4_000) { snapshotFlow { items.itemCount }.first { it > start.index }; show(start.index, if (jump != null) 0.4f else 0.7f) }
        placed = true
    }
    // The thread becomes whole as what is new comes into sight: at first in the pace of reading, later it keeps up with the finger.
    val read = remember { ReadSoFar(start.behind) }
    LaunchedEffect(placed) {
        if (!placed) return@LaunchedEffect
        if (read.behind > 0f) delay(if (still) 1_000 else 600)
        val pace = (read.behind - list.outOfSight(low)).coerceAtLeast(1f) / 1.6f; var begun = false
        while (true) {
            snapshotFlow { list.outOfSight(low) < read.behind }.first { it }
            if (still) { read.behind = list.outOfSight(low); continue }
            var last = withFrameNanos { it }
            while (true) {
                val now = withFrameNanos { it }; val passed = ((now - last) / 1e9f).coerceIn(0f, 0.05f); last = now
                val to = list.outOfSight(low); val gap = read.behind - to
                if (gap <= 0f) break
                read.behind = (read.behind - passed * if (begun || list.isScrollInProgress) maxOf(pace, 4f + 12f * gap) else pace).coerceAtLeast(to)
            }
            begun = true
        }
    }
    var below by remember { mutableIntStateOf(0) }
    val top = remember { longArrayOf(start.top) }
    LaunchedEffect(newest?.message?.guid) {
        val m = newest?.message ?: return@LaunchedEffect
        // One that was there already when the page opened, or that only changed its place, moves nothing: who jumped to an old message stays there.
        val came = m.id > top[0]
        if (came) {
            val more = (0 until minOf(items.itemCount, 60)).indexOfFirst { items.peek(it)?.message?.id == top[0] }.coerceAtLeast(1)
            if (!m.mine || read.behind > 0f) read.behind += more // it has not been in sight yet; one's own has
            top[0] = m.id
        }
        if (!placed || !came) Unit else if (m.mine && m.at > e.now() - 5_000 || !away) { list.animateScrollToItem(0); below = 0 } else if (away && !m.mine && !m.read) below++
        if (s.sounds && !m.mine && !m.read) Sounds.pluck(context, looks.dye(m.sender))
        if (!m.mine && m.at > e.now() - 4_000 && !still) pluck.go()
        // The first words to somebody: a scene of its own, once.
        if (stage != null && came && m.mine && x.chat.kind == ChatKind.DIRECT && e.tx { latest(chat, 6) }.count { it.message.kind != MessageKind.NOTICE } == 1) stage.play(FirstKnot(dyes[looks.dye(me)].solid.let { own -> if (own == dyes[looks.dye(chat)].solid) ownInk else own }))
    }
    LaunchedEffect(away) { if (!away) below = 0 }
    /** Where a message stands in the list, counted from the newest; among notes only notes count. Null: it is gone. */
    suspend fun placeOf(guid: String) = e.tx { message(guid)?.let { if (self) newerNotes(chat, it.at, it.id) else newerThan(chat, it.at, it.id) } }
    val going = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }
    val trip = remember { Animatable(0f) } // the page is on the way through time: how far it is drawn off, in pages
    /** Goes to a message; the last wish counts. [found]: the search stands on it then. [day]: it is the first of a day, whose name comes to the top. */
    fun jumpTo(guid: String, found: Boolean = false, day: Boolean = false) { going[0]?.cancel(); going[0] = scope.launch {
        val i = placeOf(guid)
        if (i == null) return@launch a.say("That message is no longer here.")
        if (sieve.isNotEmpty()) { val old = paged; sieve = ""; withTimeoutOrNull(4_000) { snapshotFlow { paged !== old && paged.itemCount > i }.first { it } } } // it may not be among the chosen ones
        val far = stage != null && placed && list.layoutInfo.visibleItemsInfo.none { it.key == guid }
        val now = (list.firstVisibleItemIndex - 1 - low).coerceIn(0, maxOf(0, items.itemCount - 1)); val up = if (i >= now) 1f else -1f
        try {
        if (far) {
            val a0 = if (items.itemCount > 0) items.peek(now)?.message?.at else null; val a1 = e.tx { message(guid)?.at }
            stage?.play(Flyby(if (a0 == null || a1 == null) emptyList() else (0..8).map { day(a0 + (a1 - a0) * it / 8) }.distinct(), up > 0))
            trip.animateTo(up, tween(160, easing = FastOutLinearInEasing))
        }
        show(i, 0.4f)
        if (day) withTimeoutOrNull(2_000) { snapshotFlow { list.layoutInfo.visibleItemsInfo.find { it.key == guid } }.first { it != null } }?.let { list.scrollBy((it.offset + it.size - list.layoutInfo.viewportEndOffset).toFloat()) }
        if (found) stands = guid
        if (far) { trip.snapTo(-up); trip.animateTo(0f, spring(0.78f, 420f)) }
        } finally { if (trip.value != 0f) withContext(NonCancellable) { trip.snapTo(0f) } }
        lit = null; delay(30); lit = guid
        stage?.let { s -> withTimeoutOrNull(500) { while (s.cloths[guid]?.alive != true) delay(16) }; s.cloths[guid]?.let { s.play(Lamp(it)) } }
    } }
    val index = remember(rows) { HashMap<String, Int>(rows.size * 2).also { m -> rows.forEachIndexed { i, r -> m[r.guid] = i } } }
    val indexNow by rememberUpdatedState(index)
    val rowsNow by rememberUpdatedState(rows)
    /** Which rows of the cloth are in the list on the screen. */
    fun seen(): IntRange { var lo = Int.MAX_VALUE; var hi = -1; list.layoutInfo.visibleItemsInfo.forEach { v -> indexNow[v.key as? String]?.let { lo = minOf(lo, it); hi = maxOf(hi, it) } }; return if (hi < 0) IntRange.EMPTY else lo..hi }
    /** The place of the list on the cloth: 0 at the newest, the last one at its very beginning. */
    fun place(): Float { val r = seen(); if (r.isEmpty()) return 0f; val span = r.last - r.first; val rest = rowsNow.size - span - 1; return r.first + if (rest <= 0) 0f else span * r.first.toFloat() / rest }
    var seek by remember { mutableIntStateOf(-1) }
    LaunchedEffect(Unit) { snapshotFlow { seek }.collectLatest { i ->
        val r = rowsNow.getOrNull(i) ?: return@collectLatest
        val at = if (sieve.isEmpty()) placeOf(r.guid) ?: return@collectLatest else i
        if (i == 0) list.scrollToItem(0) else show(at, 0.35f)
    } }
    val bells = remember { if (self) a.dao.bellsFlow(chat).map { l -> l.associate { it.message!! to it.at } } else flowOf(emptyMap()) }.collectAsStateWithLifecycle(emptyMap())
    var begun by rememberSaveable { mutableStateOf(false) } // once: not on the way back from another page
    LaunchedEffect(Unit) {
        if (reply != null && !begun && w.edit == null) a.engine.tx { message(reply) }?.takeIf { !it.deleted }?.let { w.reply = it } // begun in the large look of a picture
        if ((write || reply != null) && !begun && w.edit == null) runCatching { w.focus.requestFocus() }; begun = true
    }
    fun openFile(m: MessageItem, f: FileRow) {
        when {
            f.once && m.message.mine -> Unit
            f.state != FileState.READY -> a.run { if (load(f) && f.once) nav.go(Page.Viewer(f.id, null)) }
            f.kind == FileKind.IMAGE || f.kind == FileKind.VIDEO -> nav.go(Page.Viewer(f.id, if (f.once) null else chat))
            ownLook(f.kind, f.mime) -> nav.go(Page.Look(f.id))
            else -> openOutside(context, f)
        }
    }
    fun play(m: MessageItem, f: FileRow) {
        if (f.state != FileState.READY) return openFile(m, f)
        // What follows the one that just ended: the next voice message of the same person, each once, then silence.
        a.graph.voice.play(e, f, chat, name(m.message.sender)) { done ->
            e.tx { message(done.message)?.let { cur -> saidAfter(chat, cur.sender, cur.at, 200).filter { v -> v.files.singleOrNull()?.let { it.kind == FileKind.VOICE && it.state == FileState.READY } == true }.minByOrNull { it.message.at } } }?.let { Triple(it.files[0], chat, name(it.message.sender)) }
        }
    }
    fun pick(m: MessageItem) { picked = if (m.message.guid in picked) picked - m.message.guid else picked + (m.message.guid to m) }
    val hand = remember(chat) { Handover() } // a message that comes out of a worked thread takes its place
    val crowd by rememberUpdatedState(members.size)
    val thread = remember(who, me) { Thread(me, group, x.chat.kind == ChatKind.SELF, ::name, { names[it]?.avatar }, { actions = it }, ::pick, { if (w.edit != null) w.unchange(); w.reply = it; w.focus.requestFocus() }, { nav.go(Page.Forward(listOf(it.guid))) }, { jumpTo(it) }, ::openFile, { if (it != me) nav.go(Page.Info(it)) }, ::play, { v -> call(chat, v) }, { id -> if (pluck.still) 0f else list.layoutInfo.let { l -> l.visibleItemsInfo.find { it.key == id }?.let { i -> SWING * density * pluck.at(1f - (i.offset + i.size) / l.viewportSize.height.toFloat()) } ?: 0f } }, { it.at > e.now() - 3_000 }, tied = { hand.take(it.sender) },
        kept = if (self) Patches({ t -> sieve = if (sieve == "#$t") "" else "#$t"; scope.launch { list.scrollToItem(0) } }, { m, on -> a.run { chats.react(m.message, if (on) Notes.DONE else null) } }, bells) else null, crowd = { crowd }) }
    BackHandler(picked.isNotEmpty()) { picked = emptyMap() }
    // Found by the common search: back goes to what was found there. Else it only ends the search.
    fun unseek() { if (find != null && stands != null && sought == find) nav.back() else { seeking = false; sought = ""; stands = null; asking = false } }
    BackHandler(seeking && picked.isEmpty()) { unseek() }

    val dye = Ui.dye
    SideEffect { stage?.patch = self }
    CompositionLocalProvider(LocalTheatre provides stage) { Column(Modifier.fillMaxSize().then(if (stage?.room == true) Modifier.clearAndSetSemantics { } else Modifier).background(dye.ground)) {
        when {
            picked.isNotEmpty() -> PickBar(stage, picked.values.toList(), x.chat.kind == ChatKind.SELF, writable(x), group && admin, ::name) { picked = emptyMap() }
            seeking -> SeekBar(chat, members.map { it.contact }, sought, { sought = it }, stands, ::unseek, { dating = true }, { asking = it }) { g -> if (g == null) stands = null else jumpTo(g, found = true) }
            !embedded -> TalkBar(x, notes?.size ?: 0, members.map { it.contact }, me, call, { seeking = true }) { dating = true }
        }
        ConnectionBanner()
        if (group) app.relay.calls.CallGoingOn(chat)
        if (x.chat.until > 0 || x.chat.timer > 0) Box(Modifier.fillMaxWidth().heightIn(min = 2.dp).background(dye.solid))
        x.contact?.takeIf { it.changedAt > 0 }?.let { p ->
            Row(Modifier.fillMaxWidth().background(c.surface2).padding(start = 16.dp, end = 4.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                Say("The safety code with ${p.shown} has changed. Messages wait until you accept it.", Type.bodySmall, Modifier.weight(1f).padding(vertical = 10.dp), c.warn)
                Button("Check", kind = Btn.TEXT, small = true) { nav.go(Page.Safety(p.id)) }
            }
        }
        if (self) {
            val high = with(androidx.compose.ui.platform.LocalDensity.current) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height.toDp() }
            val typing = WindowInsets.isImeVisible
            if (notes != null && !seeking && !(typing && high < 480.dp)) NotesHead(notes!!, rows, sieve, typing || high < 520.dp, ::place, ::seen, { k -> sieve = k; scope.launch { list.scrollToItem(0) } }) { seek = it }
        } else PinnedStrip(chat, ::name) { jumpTo(it) }
        // Nothing of the list goes over the bars, however far it is thrown.
        Box(Modifier.weight(1f).fillMaxWidth().then(if (stage == null) Modifier else Modifier.onPlaced { stage.list = it }.clipToBounds())) {
            ChatWallpaper(chat, Modifier.matchParentSize())
            // The thread of this conversation: from its first message to NOW, and dashed from there on.
            Canvas(Modifier.fillMaxSize()) {
                val l = list.layoutInfo; val h = size.height; val x = (if (self) 24.dp else 10.dp).toPx()
                fun top(i: androidx.compose.foundation.lazy.LazyListItemInfo) = h - l.beforeContentPadding - i.offset - i.size
                val oldest = l.visibleItemsInfo.lastOrNull()?.takeIf { it.index == l.totalItemsCount - 1 }?.let { top(it) + 20.dp.toPx() } ?: 0f
                val now = l.visibleItemsInfo.find { it.key == "now" }?.let { top(it) + 17.dp.toPx() }
                val end = now ?: if (l.visibleItemsInfo.firstOrNull()?.let { ahead > 0 && it.index >= ahead } != false || ahead == 0) h else 0f
                // Whole as far as it was read, and dashed through what has not been in sight yet.
                val far = read.behind; val at = ceil(far).toInt() + ahead // the row through which the end of the whole part runs
                val upTo = if (far <= 0f) end else l.visibleItemsInfo.find { it.index == at }?.let { top(it) + it.size * (ceil(far) - far) } ?: if ((l.visibleItemsInfo.firstOrNull { it.index > ahead }?.index ?: 0) > at) end else 0f
                if (items.itemCount > 0 && end > oldest) {
                    val from = Offset(x, oldest.coerceAtLeast(0f))
                    if (upTo > from.y) clipRect(-size.width, -h, size.width, if (upTo >= end) 2 * h else upTo) { thread(from, Offset(x, end), dye.solid, 4.dp.toPx(), pluck, SWING.dp.toPx()) }
                    if (upTo < end) clipRect(-size.width, maxOf(upTo, from.y) + 2.dp.toPx(), size.width, 2 * h) { thread(from, Offset(x, end), dye.solid, 2.4.dp.toPx(), pluck, SWING.dp.toPx(), effect = future()) }
                }
                if (ahead > 0 && end < h) thread(Offset(x, end), Offset(x, h), dye.solid, 2.4.dp.toPx(), effect = future())
            }
            CompositionLocalProvider(LocalSought provides marks) { LazyColumn(Modifier.fillMaxSize().then(if (stage == null) Modifier else Modifier.nestedScroll(remember(stage) { object : NestedScrollConnection { override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset { stage.scrolled(consumed.y); return Offset.Zero } } }).graphicsLayer { translationY = trip.value * size.height }).alpha(if (placed) 1f else 0f).semantics { contentDescription = "Messages" }, list, PaddingValues(top = 12.dp, bottom = 8.dp), reverseLayout = true) {
                if (next.isNotEmpty()) {
                    if (later.size > next.size) item("more") { MoreLater(later.size - next.size) { nav.go(Page.Waiting(chat)) } }
                    items(next.reversed(), { "later/${it.later.guid}" }) { LaterBubble(it) { nav.go(Page.Waiting(chat)) } }
                    item("now") { NowLine() }
                }
                item("end") { Box(Modifier.holding(stage, "end", if (items.itemCount > 0) items.peek(0)?.message?.guid else null)) { Typers(chat, group, ::name, hand) } }
                items(items.itemCount, items.itemKey { it.message.guid }, { items.peek(it)?.message?.kind }) { i ->
                    val m = items[i]
                    if (m == null) return@items Box(Modifier.fillMaxWidth().heightIn(min = 56.dp))
                    val older = if (i + 1 < items.itemCount) items.peek(i + 1)?.message else null
                    val newer = if (i > 0) items.peek(i - 1)?.message else null
                    val newDay = older == null && i + 1 >= items.itemCount || older != null && day(older.at) != day(m.message.at)
                    fun near(o: Message?) = o != null && o.kind != MessageKind.NOTICE && o.sender == m.message.sender && kotlin.math.abs(o.at - m.message.at) < 180_000
                    val mark = m.message.guid == start.first
                    val fresh = remember(m.message.guid) { (if (stage == null) i == 0 && m.message.at >= opened else placed && !away && i < 6 && m.message.id > start.top && (!m.message.mine || m.message.at > e.now() - 5_000)) && woven.add(m.message.guid) }
                    Column(woven(stage?.closing != true).holding(stage, m.message.guid, older?.guid).fillMaxWidth().arrive(m.message.mine, fresh && stage == null)) { // the others make room without a jump; a taken-back one is unpicked
                        if (newDay) DayMark(m.message.at, if (self) 24.dp else 10.dp)
                        if (mark) NewMark(start.fresh, if (s.ai && !x.chat.locked && start.fresh >= MANY) { { a.graph.assistant.about(chat, x.shown, start.fresh); nav.home(); nav.tab = Spot.ASSISTANT } } else null)
                        if (m.message.kind == MessageKind.NOTICE) SystemLine(m.message, thread)
                        else Bubble(m, if (self) Run(true, true) else Run(newDay || mark || !near(older), !near(newer) || newer != null && day(newer.at) != day(m.message.at)), thread, m.message.guid in picked, picked.isNotEmpty(), lit == m.message.guid, s.swipeReply, closed = !writable(x) || !admin && Everyone.quiet(x.chat.everyone), came = fresh && stage != null, place = i)
                    }
                }
            }
            }
            if (self && notes != null && rows.isEmpty()) NotesEmpty(sieve.isNotEmpty()) { sieve = "" }
            if (away) Row(Modifier.align(Alignment.BottomEnd).padding(12.dp).clip(Shape.full).background(c.surface).border(1.dp, c.line, Shape.full).clickable(onClickLabel = "Go to the newest message") { scope.launch { if (list.firstVisibleItemIndex > 60) list.scrollToItem(30); list.animateScrollToItem(0) } }.heightIn(min = 44.dp).padding(horizontal = 14.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                writers(chat, ::name).firstOrNull()?.let { StrandMark(it, if (group) dyeOf(it.id).solid else dye.solid) } // they write down there
                if (below > 0) Say("$below new", Type.label, color = c.text)
                Glyph(R.drawable.ic_keyboard_arrow_down, tint = c.text, label = "Newest message")
            }
        }
        if (!embedded && later.any { it.later.failed.isNotEmpty() }) WaitingStrip(chat)
        val pad = if (embedded) Modifier.imePadding() else Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
        // While the keyboard writes what is looked for, nothing is written here: the messages get that room. It stays as it is, only out of sight.
        val aside = seeking && asking && WindowInsets.isImeVisible
        Column(pad.layout { m, k -> val p = m.measure(k); layout(p.width, if (aside) 0 else p.height) { if (!aside) p.place(0, 0) } }) {
            if (writable(x) && (admin || !Everyone.quiet(x.chat.everyone))) {
                if (!embedded && s.aiReplies) Offers(chat, newest?.message, w)
                Composer(chat, w, members.map { it.contact }.filter { it.id != me }, ::name, embedded, { all, docs -> files = all; asDocs = docs }, { f -> val r = w.reply; w.reply = null; try { a.chats.send(chat, "", listOf(f), r) } catch (x: Exception) { if (w.reply == null) w.reply = r; throw x } }, onCamera = { camera = true }, hint = if (x.chat.kind == ChatKind.SELF) "Note" else "Message") { if (s.sounds) Sounds.sent(context) }
            } else Closed(x)
        }
    } }
    stage?.let { Stagecloth(it) }
    if (dating) {
        val days by produceState<Set<Long>?>(null, chat) { value = runCatching { a.chats.days(chat) }.getOrDefault(emptySet()) }
        DaySheet(days, { dating = false }) { d -> dating = false; a.run { chats.firstFrom(chat, d.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli())?.let { g -> jumpTo(g, day = true) } ?: say("Nothing was written from that day on.") } }
    }
    val saver = rememberSaver() // of the page and not of the menu: the menu is gone long before the answer comes
    actions?.let { m -> ActionSheet(m, x, admin, thread, stage?.takeIf { !embedded }, saver, { actions = null }, { w.change(it); w.focus.requestFocus() }, ::pick, w::insert) }
    if (camera) Box(Modifier.fillMaxSize().background(Ui.c.bg)) { Shutter({ camera = false }) { u -> camera = false; asDocs = false; shot = true; files = listOf(u) } }
    files?.let { all -> SendPage(chat, all, asDocs, w.text.text.toString(), w.reply, { if (shot) all.forEach(::drop) else all.forEach { hold(context, it, false) }; shot = false; files = null }, onFailed = { t -> if (w.text.text.isBlank()) w.set(t) else w.set(w.text.text.toString().trimEnd() + " " + t) }) { if (!shot) all.forEach { hold(context, it, false) }; files = null; shot = false; w.done() } }
}

private const val SWING = 6f
/** How the line under a name begins for somebody who is not here now. */
private const val LAST_HERE = "Last here "

internal fun writable(x: ChatItem) = !x.chat.left && (x.chat.kind != ChatKind.DIRECT || x.contact?.bond == Bond.FRIEND)

@Composable
private fun TalkBar(x: ChatItem, notes: Int, members: List<Contact>, me: String, call: (String, Boolean) -> Unit, onSearch: () -> Unit, onDate: () -> Unit) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = Ui.c
    val context = LocalContext.current
    val live by a.engine.live.collectAsStateWithLifecycle()
    val s by a.engine.settings.collectAsStateWithLifecycle()
    val now = rememberNow(1_000)
    var mute by remember { mutableStateOf(false) }
    val group = x.chat.kind == ChatKind.GROUP
    val writing = writers(x.chat.id) { id -> if (group) members.find { it.id == id }?.shown ?: "Somebody" else x.shown }
    val status = when {
        x.chat.kind == ChatKind.SELF -> notes.let { if (it > 0) "${plural(it, "note")} · only on your devices" else "Only on your devices" }
        writing.isNotEmpty() -> writingLine(writing, group)
        group && x.chat.left -> OUT
        group -> plural(members.size, "member") + (if (x.chat.until > 0) " · until ${moment(context, x.chat.until)}" else "") + " · Encrypted" // what matters most first: on a narrow phone the end is cut
        else -> (if (s.presence) seen(context, x.contact ?: Contact(""), live[x.chat.id]?.online == true) else "").replaceFirstChar(Char::uppercase).ifEmpty { "Encrypted" }
    }
    val width = LocalConfiguration.current.screenWidthDp
    var cut by remember(status, width) { mutableStateOf(false) } // then only how many there are, instead of half a word; and of "Last here at 5:41 PM" the time, which is what one looks for
    val gone = status.startsWith(LAST_HERE)
    val brief = if (!cut) status else if (gone) status.removePrefix(LAST_HERE).removePrefix("at ").replaceFirstChar(Char::uppercase) else status.removeSuffix(" · Encrypted")
    // What stands below a name is never larger than the name: a long one gets smaller to be whole, and with the largest letters the line below it was the larger one.
    var nameHigh by remember(x.shown, width) { mutableFloatStateOf(0f) }; val near = LocalDensity.current
    val most = with(near) { Type.caption.fontSize.toPx() }; val held = nameHigh > 0f && most > nameHigh * 0.85f
    TopBar("", { nav.back() }, line = false, actions = {
        Row(Modifier.weight(1000f).clip(Shape.m).clickable(onClickLabel = "Chat details") { nav.go(Page.Info(x.chat.id)) }.heightIn(min = 52.dp).padding(vertical = 2.dp), Arrangement.spacedBy(if (width < 360) 8.dp else 10.dp), Alignment.CenterVertically) {
            if (x.chat.kind == ChatKind.SELF) ClothTile(40.dp) else if (!group) StatusRing(x.chat.id, 40.dp, Modifier.padding(start = 4.dp)) { Avatar(x.chat.id, x.shown, x.avatar, 40.dp, Modifier.shared(Travel.face(x.chat.id), Shape.full)) } // their ring while they have a status
            else Avatar(x.chat.id, x.shown, x.avatar, 40.dp, Modifier.shared(Travel.face(x.chat.id), Shape.full), group = group)
            Column {
                // A long name gets smaller before it is cut, also with the largest letters; what has no room in one line even then gets a second one, and with usual letters the bar keeps its height. With larger ones it grows by some millimetres, and the name with it. Two lines are as high as 2.6 letters, for these stand 1.41 high.
                val tamil = x.shown.any { it in '\u0B80'..'\u0BFF' } // taller letters
                val high = with(androidx.compose.ui.platform.LocalDensity.current) { val l = 19.sp.toDp(); maxOf(if (tamil) 45.dp else 41.dp, l * 1.45f, minOf(l * 1.9f, if (tamil) 60.dp else 56.dp)) }
                Text(x.shown, Modifier.heightIn(max = high), style = (if (width < 360) Type.titleSmall else Type.title).forText(x.shown).copy(lineHeight = if (tamil) 1.4.em else 1.2.em), onTextLayout = { l -> nameHigh = with(l.layoutInput) { with(density) { style.fontSize.toPx() } } }, maxLines = 2, overflow = TextOverflow.Ellipsis, autoSize = Unbroken(with(androidx.compose.ui.platform.LocalDensity.current) { 15.dp.toSp() }.let { if (it.value < 15f) it else 15.sp }, 19.sp))
                Row(verticalAlignment = Alignment.CenterVertically) { // the small strand at the name, in the writer's dye
                    writing.firstOrNull()?.let { StrandMark(it, if (group) dyeOf(it.id).solid else Ui.dye.solid, Modifier.padding(end = 5.dp)) }
                    Whole(brief, Type.caption.copy(lineHeight = 1.35.em).let { if (held) it.copy(fontSize = with(near) { (nameHigh * 0.85f).toSp() }) else it }, if (cut && gone) Modifier.clearAndSetSemantics { text = AnnotatedString(status) } else Modifier, color = if (writing.isNotEmpty()) Ui.dye.solid else c.text2, least = when { cut -> 0.5f; gone -> (0.7f / LocalDensity.current.fontScale).coerceIn(0.5f, 0.7f); status.endsWith(" · Encrypted") -> 0.8f; else -> 0.5f }.let { if (held) (it * most / (nameHigh * 0.85f)).coerceAtMost(0.98f) else it } /* rather without its end than tiny; what has no end to leave out gets smaller */, onCut = { cut = true }) // "45 notes · only on y…" with large text
                }
            }
        }
        if (writable(x) && x.chat.kind != ChatKind.SELF) {
            IconBtn(R.drawable.ic_videocam, "Video call") { call(x.chat.id, true) }
            IconBtn(R.drawable.ic_call, "Voice call") { call(x.chat.id, false) }
        }
        val muted = x.chat.mutedUntil > now
        Menu(listOfNotNull(
            MenuItem("Search in this chat", R.drawable.ic_search, onClick = onSearch),
            MenuItem("Go to a date", R.drawable.ic_event, onClick = onDate),
            if (s.ai && !x.chat.locked) MenuItem("Ask about this chat", R.drawable.ic_assist) { a.graph.assistant.about(x.chat.id, x.shown); nav.home(); nav.tab = Spot.ASSISTANT } else null,
            if (x.chat.kind != ChatKind.SELF) MenuItem(if (muted) "Turn sound back on" else "Mute", if (muted) R.drawable.ic_notifications else R.drawable.ic_notifications_off) { if (muted) a.run { chats.change(x.chat.id) { it.copy(mutedUntil = 0) } } else mute = true } else null,
            MenuItem("Lists, notes and reminders", R.drawable.ic_alarm) { nav.go(Page.Together(x.chat.id)) },
            MenuItem("Scheduled messages", R.drawable.ic_later) { nav.go(Page.Waiting(x.chat.id)) },
            MenuItem("Photos, files and links", R.drawable.ic_photo_library) { nav.go(Page.Gallery(x.chat.id)) },
            MenuItem("Chat details", R.drawable.ic_info) { nav.go(Page.Info(x.chat.id)) },
        ))
    })
    if (mute) MuteSheet({ mute = false }) { t -> a.run { chats.change(x.chat.id) { it.copy(mutedUntil = t) } } }
}

@Composable
private fun Typers(chat: String, group: Boolean, name: (String) -> String, hand: Handover) = TypingBubble(writers(chat, name), group, hand)

@Composable
private fun PinnedStrip(chat: String, name: (String) -> String, onJump: (String) -> Unit) {
    val a = LocalActs.current
    val all by remember { a.dao.pinnedFlow(chat) }.collectAsStateWithLifecycle(emptyList())
    var i by remember { mutableIntStateOf(0) }
    if (all.isEmpty()) return
    val m = all[i % all.size]
    val kind by produceState(-1, m.guid) { value = a.engine.tx { files(m.guid).firstOrNull()?.kind } ?: -1 } // a voice message is not called a photo
    // A tag, fastened to the page with one stitch through its hole.
    val dye = Ui.dye; val c = Ui.c
    Row(Modifier.fillMaxWidth().background(c.surface).padding(horizontal = 12.dp, vertical = 4.dp).drawBehind { pinnedTag(dye.tint, if (c.dark) c.lineStrong.copy(alpha = 0.5f) else c.line, dye.solid) }.clip(Shape.s).clickable(onClickLabel = "Go to the message") { onJump(m.guid); i++ }.heightIn(min = 48.dp).padding(start = 40.dp, end = 12.dp, top = 5.dp, bottom = 5.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Say("Pinned · ${name(m.sender)}", Type.captionBold, color = c.text2); Say(preview(m, kind.takeIf { m.body.isBlank() } ?: -1), Type.bodySmall, lines = 1) }
        if (all.size > 1) Text("${i % all.size + 1} of ${all.size}", color = c.text2, style = Type.meta)
    }
    Line()
}

/** The tag of what is pinned: its left end is cut like a label's, and one stitch goes from the page into it. */
private fun DrawScope.pinnedTag(paper: Color, edge: Color, dye: Color) {
    val cut = 14.dp.toPx(); val r = 8.dp.toPx(); val w = size.width; val h = size.height
    val tag = Path().apply {
        moveTo(cut, 0f); lineTo(w - r, 0f); quadraticTo(w, 0f, w, r); lineTo(w, h - r); quadraticTo(w, h, w - r, h); lineTo(cut, h)
        lineTo(0f, h / 2 + cut * 0.8f); lineTo(0f, h / 2 - cut * 0.8f); close()
    }
    drawPath(tag, paper); drawPath(tag, edge, style = Stroke(1.dp.toPx()))
    val o = Offset(20.dp.toPx(), h / 2)
    drawCircle(edge, 5.dp.toPx(), o, style = Stroke(1.5.dp.toPx())) // the eyelet
    cord(Path().apply { moveTo(-6.dp.toPx(), h / 2 - 3.dp.toPx()); quadraticTo(6.dp.toPx(), h / 2 - 5.dp.toPx(), o.x, o.y) }, dye, 3.6.dp.toPx())
}

/** Why nothing can be written here, and what can be done about it. */
@Composable
private fun Closed(x: ChatItem) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val p = x.contact
    Column(Modifier.fillMaxWidth().background(Ui.c.surface).padding(16.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
        when {
            x.chat.left -> { Say("You are no longer in this group. You can still read it.", Type.bodySmall, color = Ui.c.text2); Button("Delete this chat", kind = Btn.TEXT) { nav.back(); a.run { chats.clear(x.chat.id, true) } } }
            x.chat.kind == ChatKind.GROUP && Everyone.quiet(x.chat.everyone) -> Say("Only admins write in this group. You can read, react and vote.", Type.bodySmall, color = Ui.c.text2)
            p?.bond == Bond.ASKING -> { Say("${p.shown} wants to connect with you.", Type.body); Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Button("Decline", kind = Btn.TONAL, small = true) { a.run { chats.answer(p.id, false) } }; Button("Accept", small = true) { a.run { chats.answer(p.id, true) } } } }
            p?.bond == Bond.ASKED -> Say("Waiting for ${p.shown} to accept. Then you can write and call.", Type.bodySmall, color = Ui.c.text2)
            p?.bond == Bond.BLOCKED -> { Say("You blocked ${p.shown}.", Type.bodySmall, color = Ui.c.text2); Button("Unblock", kind = Btn.TONAL, small = true) { a.run { chats.block(p.id, false) } } }
            p != null -> { Say("You are not connected with ${p.shown}.", Type.bodySmall, color = Ui.c.text2); Button("Ask to connect", small = true) { a.run { chats.ask(p.id, p.name, p.handle) } } }
        }
    }
}

/**
 * Up to three sentences in this person's own words, hung on the thread like tags: they are not woven in yet, so the thread through them is the dashed
 * one of what is to come. A touch puts the words into the field, a long one says "not this one". The row makes its own room above the field, so that it
 * never lies over a message, and it stays open while the next message is thought about: the page moves once and not at every message.
 */
@Composable
private fun Offers(chat: String, newest: Message?, w: Writing) {
    val a = LocalActs.current; val brain = a.graph.assistant
    var all by remember { mutableStateOf(emptyList<String>()) }
    var of by remember { mutableStateOf<String?>(null) } // the message at the end of the chat when they were thought of
    var some by remember { mutableStateOf(false) }
    var card by remember { mutableStateOf(false) }
    var no by remember { mutableStateOf<String?>(null) }
    var turn by remember { mutableIntStateOf(0) }
    val life = LocalLifecycleOwner.current
    val end = newest?.guid.orEmpty()
    LaunchedEffect(chat, end, newest?.edited, newest?.deleted, turn) {
        life.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) { // the time of the day goes on, and so does this person
                val now = runCatching { brain.offers(chat) }.getOrElse { if (it is kotlinx.coroutines.CancellationException) throw it; null }
                if (now != null && now.texts.isNotEmpty()) all = now.texts
                some = now != null && now.texts.isNotEmpty(); of = end
                if (now?.askPlace == true) card = true
                delay(4 * 60_000L)
            }
        }
    }
    val free = w.text.text.isEmpty() && w.edit == null && (w.reply == null || w.reply?.guid == end)
    // The field is empty for a moment after sending, before the message stands in the chat: the row does not come back for that.
    var quiet by remember { mutableStateOf(free) }
    LaunchedEffect(free) { if (free) delay(500); quiet = free }
    val on = free && quiet && some
    val still = Ui.still
    val at = rememberScrollState()
    LaunchedEffect(all) { at.scrollTo(0) }
    AnimatedVisibility(on, enter = if (still) EnterTransition.None else expandVertically(Motion.soft()) + fadeIn(), exit = if (still) ExitTransition.None else shrinkVertically(tween(140)) + fadeOut(tween(100))) {
        if (card) PlaceCard { card = false; turn++ } else Column(Modifier.fillMaxWidth()) {
            Say("Suggested on this phone", Type.caption, Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp), Ui.c.text3)
            val dye = Ui.dye.solid
            Row(Modifier.fillMaxWidth().drawBehind { thread(Offset(0f, size.height / 2), Offset(size.width, size.height / 2), dye, 2.dp.toPx(), effect = future()) }.horizontalScroll(at).padding(horizontal = 14.dp), Arrangement.spacedBy(14.dp)) {
                all.forEach { t -> Tag(t, on && of == end, { no = t }) { brain.took(chat, t); w.set(t); w.focus.requestFocus() } }
            }
        }
    }
    no?.let { t -> Ask("Not this one?", "“$t” is not suggested in this chat again.", "Do not suggest it", danger = false, onNo = { no = null }) { no = null; a.run { brain.refuse(chat, t) }; all = all - t; if (all.isEmpty()) some = false; turn++ } }
}

/** Asked once, where the row stands, and only when there are habits a place could help. Without a yes nothing about places is looked at. */
@Composable
private fun PlaceCard(onDone: () -> Unit) {
    val a = LocalActs.current; val brain = a.graph.assistant
    val ask = rememberPlaceYes(onDone)
    LaunchedEffect(Unit) { brain.placeAsked() }
    Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp).fillMaxWidth().clip(Shape.l).background(Ui.c.surface).border(1.2.dp, Ui.c.line, Shape.l).padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
        Say("Should your place count too?", Type.label, Modifier.padding(end = 8.dp))
        Say("Then what you write on arriving is suggested when you arrive. This phone keeps places without names, looks only while the app is open, and tells nobody.", Type.bodySmall, Modifier.padding(top = 2.dp, end = 8.dp), Ui.c.text2)
        FlowRow(Modifier.align(Alignment.End), Arrangement.spacedBy(4.dp)) {
            Button("No", kind = Btn.TEXT, small = true) { a.run { brain.places(false) }; onDone() }
            Button("Use my place", kind = Btn.PRIMARY, small = true, onClick = ask)
        }
    }
}

/** Says yes to places: asks Android first where that is needed. */
@Composable
internal fun rememberPlaceYes(onDone: () -> Unit = {}): () -> Unit {
    val a = LocalActs.current; val c = LocalContext.current; val brain = a.graph.assistant
    val fine = android.Manifest.permission.ACCESS_FINE_LOCATION
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        val yes = r[fine] == true; a.run { brain.places(yes) }
        if (!yes) a.say("Without the exact location from Android, only the time and the order of things count.")
        onDone()
    }
    return { if (androidx.core.content.ContextCompat.checkSelfPermission(c, fine) == android.content.pm.PackageManager.PERMISSION_GRANTED) { a.run { brain.places(true) }; onDone() } else ask.launch(arrayOf(fine, android.Manifest.permission.ACCESS_COARSE_LOCATION)) }
}

/** One sentence on a tag. [ready]: false while something newer is thought about, for these words belong to what was before. */
@Composable
private fun Tag(text: String, ready: Boolean, onNo: () -> Unit, onPick: () -> Unit) {
    val c = Ui.c; val dye = Ui.dye.solid
    Box(Modifier.heightIn(min = 48.dp).combinedClickable(enabled = ready, onClickLabel = "Put into the text field", role = Role.Button, onLongClickLabel = "Not this one", onLongClick = onNo, onClick = onPick), Alignment.Center) {
        Text(text, Modifier.drawBehind { label(c.surface, c.line, dye) }.padding(start = 26.dp, end = 14.dp, top = 8.dp, bottom = 8.dp), color = c.text, style = Type.label.forText(text), maxLines = 1, softWrap = false)
    }
}

/** A tag with its left end cut like a label's, and the hole the thread goes through. */
private fun DrawScope.label(paper: Color, edge: Color, dye: Color) {
    val cut = 9.dp.toPx(); val r = 7.dp.toPx(); val w = size.width; val h = size.height
    val tag = Path().apply { moveTo(cut, 0f); lineTo(w - r, 0f); quadraticTo(w, 0f, w, r); lineTo(w, h - r); quadraticTo(w, h, w - r, h); lineTo(cut, h); lineTo(0f, h / 2 + cut * 0.7f); lineTo(0f, h / 2 - cut * 0.7f); close() }
    drawPath(tag, paper); drawPath(tag, edge, style = Stroke(1.2.dp.toPx()))
    val o = Offset(14.dp.toPx(), h / 2)
    thread(Offset(-2.dp.toPx(), h / 2), o, dye, 2.dp.toPx())
    drawCircle(edge, 4.dp.toPx(), o, style = Stroke(1.5.dp.toPx())); drawCircle(dye, 1.8.dp.toPx(), o)
}

// ---- what can be done with messages

private val QUICK = listOf("👍", "❤️", "😂", "😮", "😢", "🙏")

/** What can be done with one message. Where the page moves, the message itself is lifted out of it ([HeldPage]); without movement, in a call and on a very low page it is a sheet. */
@Composable
private fun ActionSheet(x: MessageItem, chat: ChatItem, admin: Boolean, t: Thread, stage: Theatre?, saver: Saver<FileRow>, onClose: () -> Unit, onEdit: (Message) -> Unit, onPick: (MessageItem) -> Unit, onInsert: (String) -> Unit) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = LocalContext.current
    val tap = haptics()
    val m = x.message
    var part by remember { mutableStateOf("") }
    val s by a.engine.settings.collectAsStateWithLifecycle()
    val open = writable(chat)
    val mine = x.reactions.find { it.who == t.me }?.emoji
    val self = chat.chat.kind == ChatKind.SELF
    val ready = x.files.filter { it.state == FileState.READY && !it.once }
    val low = with(androidx.compose.ui.platform.LocalDensity.current) { 420.dp.toPx() }
    val held = remember { stage?.cloths?.get(m.guid)?.takeIf { f -> f.alive && !f.away && stage.seen(f) && (stage.page?.size?.height ?: 0) >= low }?.let { Held(stage, it, m.mine && !self) } }
    fun end() { if (held == null || part.isNotEmpty()) onClose() else held.close() }
    fun go(p: String) { part = p; held?.close() }
    fun act(block: suspend Acts.() -> Unit) { end(); a.run(block = block) }
    val alive = !m.deleted && m.kind != MessageKind.LOST
    val quick = if (open && !self && alive && m.kind != MessageKind.CALL) (listOfNotNull(mine?.takeIf { it !in QUICK }) + QUICK).take(6) else emptyList()
    val react = { e: String -> tap.play(Tap.PICK); act { chats.react(m, if (e == mine) null else e) } }
    val beads = listOfNotNull(
        Way("Reply", R.drawable.ic_reply) { end(); t.onReply(m) }.takeIf { alive && open && m.kind != MessageKind.CALL },
        Way("Copy", R.drawable.ic_content_copy) { copy(c, m.body); end(); if (android.os.Build.VERSION.SDK_INT < 33) a.say("Copied") }.takeIf { alive && m.body.isNotBlank() },
        Way("Forward", R.drawable.ic_forward) { end(); nav.go(Page.Forward(listOf(m.guid))) }.takeIf { alive && forwards(m) && x.files.none { it.once } },
        Way("Delete", R.drawable.ic_delete, true) { go("delete") },
    )
    val deeds = buildList {
        if (alive) {
            if (self && open && m.kind != MessageKind.CALL) { val done = x.done(t.me); add(Deed(if (done) "Not done yet" else "Done", if (done) null else "It stays, tied off", R.drawable.ic_check_circle) { act { chats.react(m, if (done) null else Notes.DONE) } }) }
            x.files.singleOrNull()?.takeIf { it.kind == FileKind.STICKER && it.state == FileState.READY }?.let { f -> add(Deed("Keep this sticker", null, R.drawable.ic_star) { end(); a.run { chats.keepSticker(f); say("You find it beside the emoji.") } }) }
            if (open && m.kind != MessageKind.CALL && (chat.chat.kind != ChatKind.GROUP || admin)) add(Deed(if (m.pinned > 0) "Unpin" else if (self) "Pin" else "Pin for everybody", null, R.drawable.ic_push_pin) { if (m.pinned > 0) act { chats.pin(m, false) } else go("pin") })
            if (open && m.mine && m.kind == MessageKind.TEXT && m.body.isNotEmpty() && a.chats.mayEdit(m)) add(Deed("Edit", if (self) "Earlier versions are kept" else "Possible for 24 hours. Earlier versions stay visible.", R.drawable.ic_edit) { end(); onEdit(m) })
            add(Deed(if (m.starred) "Remove the star" else "Star", null, R.drawable.ic_star) { act { chats.star(listOf(m), !m.starred) } })
            if (s.ai && m.body.isNotBlank()) add(Deed("Translate, explain or summarise", "On this phone", R.drawable.ic_translate) { go("ai") })
            add(Deed("Remind me", null, R.drawable.ic_alarm) { go("remind") })
            if (!self && forwards(m) && m.kind != MessageKind.POLL && x.files.none { it.once }) add(Deed("Note to self", "A copy among your own notes", R.drawable.ic_edit_note) { end(); a.run { if (chats.forward(listOf(m), listOf(t.me)).sent > 0) say("Kept in your notes", "Open") { nav.talk(t.me) } else say("It could not be kept.") } })
            if (ready.isNotEmpty()) {
                add(Deed(if (ready.size == 1) "Save to this phone" else "Save ${ready.size} files", null, R.drawable.ic_download) { saver.save(ready); end() })
                add(Deed("Share outside the app", "A readable copy leaves the encryption", R.drawable.ic_share) { end(); ShareProvider.send(c, ready.map { f -> Triple(f.name.ifEmpty { "file" }, f.mime, { a.engine.media.open(f) }) }) })
            }
        }
        if (m.mine && !self && m.kind != MessageKind.CALL) add(Deed("Details", if (x.files.any { it.kind == FileKind.VOICE }) "Who received, read and played it" else "Who has received and read it", R.drawable.ic_info) { end(); nav.go(Page.MessageInfo(m.guid)) })
        else if (m.edited > 0 && !m.deleted) add(Deed("Earlier versions", null, R.drawable.ic_history) { end(); nav.go(Page.MessageInfo(m.guid)) })
        add(Deed("Select", null, R.drawable.ic_check_circle) { end(); onPick(x) })
    }
    when (part) {
        "emoji" -> Sheet(onClose) { EmojiPad(Modifier.fillMaxWidth().heightIn(min = 320.dp, max = 420.dp)) { e -> tap.play(Tap.PICK); act { chats.react(m, e) } } }
        "remind" -> RemindSheet(m, chat.chat.id, onClose)
        "pin" -> PinSheet(m, onClose)
        "delete" -> DeleteAsk(listOf(x), self, open && (m.mine || chat.chat.kind == ChatKind.GROUP && admin), stage, onClose) { onClose() }
        "ai" -> app.relay.ui.AssistSheet(m, onClose) { w -> onClose(); onInsert(w) }
        else -> if (held == null) Sheet(onClose, own = true) {
            if (quick.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), Arrangement.SpaceBetween) {
                quick.forEach { e -> Box(Modifier.size(48.dp).clip(Shape.full).background(if (e == mine) Ui.c.surface2 else androidx.compose.ui.graphics.Color.Transparent).clickable(onClickLabel = "React with $e", role = Role.Button) { react(e) }, Alignment.Center) { Text(e, fontSize = 26.sp) } }
                IconBtn(R.drawable.ic_add, "More reactions") { go("emoji") }
            }
            Beads(beads, Modifier.padding(top = 8.dp, bottom = 8.dp), 52.dp)
            Column(Modifier.verticalScrollable()) { deeds.forEach { d -> Item(d.title, d.note, d.icon, onClick = d.go) } }
        }
    }
    if (held != null) HeldPage(held, quick, mine, react, { go("emoji") }, beads, deeds) { if (part.isEmpty()) onClose() }
}

@Composable internal fun Modifier.verticalScrollable() = heightIn(max = 520.dp).verticalScroll(rememberScrollState())

@Composable
private fun DeleteAsk(all: List<MessageItem>, self: Boolean, may: Boolean, stage: Theatre?, onNo: () -> Unit, onDone: () -> Unit) {
    val a = LocalActs.current
    val list = all.map { it.message }
    val everybody = may && !self && list.none { it.deleted || it.kind == MessageKind.CALL || it.kind == MessageKind.LOST }
    Sheet(onNo) {
        val thing = if (self) "note" else "message"
        Say(if (list.size == 1) "Delete this $thing?" else "Delete ${list.size} ${thing}s?", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        if (everybody) Item("Delete for everybody", "Their apps remove it too. Somebody may already have read or saved it.", R.drawable.ic_delete, danger = true) { onDone(); a.run { chats.delete(list, true) } }
        Item(if (self) "Delete" else "Delete for me", if (self) "On all your devices" else "On all your devices. The others keep it.", if (self) R.drawable.ic_delete else R.drawable.ic_visibility_off, danger = self) { onDone(); stage?.unravel(list.map { it.guid }); a.run { chats.delete(list, false); say(if (self) "Deleted" else "Deleted for you", "Undo") { a.run { chats.undoDelete(list) } } } }
        Item("Cancel", icon = R.drawable.ic_close, onClick = onNo)
    }
}

internal fun forwards(m: Message) = m.kind == MessageKind.TEXT || m.kind == MessageKind.PLACE || m.kind == MessageKind.CARD || m.kind == MessageKind.POLL

@Composable
private fun PickBar(stage: Theatre?, all: List<MessageItem>, self: Boolean, /** Whether what is said here still gets to anybody. */ reaches: Boolean, admin: Boolean, name: (String) -> String, onDone: () -> Unit) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = LocalContext.current
    var delete by remember { mutableStateOf(false) }
    val list = all.map { it.message }.sortedBy { it.at }
    val text = list.filter { it.body.isNotBlank() && !it.deleted }
    TopBar("${all.size}", onDone, line = true) {
        val star = list.any { !it.starred }
        IconBtn(R.drawable.ic_star, if (star) "Star" else "Remove the stars") { onDone(); a.run { chats.star(list, star) } }
        IconBtn(R.drawable.ic_content_copy, "Copy", enabled = text.isNotEmpty()) {
            // Read again: words changed since they were picked are copied as they are now. Several get who and when.
            val ids = text.map { it.guid }
            onDone()
            a.run {
                val now = engine.tx { ids.mapNotNull { message(it) }.filter { it.body.isNotBlank() && !it.deleted } }
                if (now.isNotEmpty()) copy(c, if (now.size == 1) now[0].body else now.joinToString("\n") { m -> "${if (m.mine) "You" else name(m.sender)}, ${dayAndTime(c, m.at)}: ${m.body}" })
            }
        }
        IconBtn(R.drawable.ic_forward, "Forward", enabled = list.all { forwards(it) && !it.deleted } && all.none { m -> m.files.any { it.once } }) { onDone(); nav.go(Page.Forward(list.map { it.guid })) }
        IconBtn(R.drawable.ic_delete, "Delete") { delete = true }
    }
    if (delete) DeleteAsk(all, self, reaches && (admin || list.all { it.mine }), stage, { delete = false }) { delete = false; onDone() }
}

@Composable
private fun RemindSheet(m: Message, chat: String, onClose: () -> Unit) {
    val a = LocalActs.current
    val c = LocalContext.current
    TimeSheet("Remind me", null, "Remind me", onClose) { t ->
        a.run { engine.tx { put(app.relay.core.Reminder(text = preview(m, -1).ifEmpty { "Message" }.take(200), at = t, chat = chat, message = m.guid)) }; app.relay.work.Timers.plan(c, engine); say("Reminder set for ${dayAndTimeIn(c, t)}.") }
    }
}

/** Decrypted copies of the files of a message. */
@Composable
fun rememberSaver(): Saver<FileRow> {
    val e = LocalActs.current.engine
    fun fileName(f: FileRow) = f.name.ifEmpty { (when (f.kind) { FileKind.IMAGE -> "photo"; FileKind.VIDEO -> "video"; FileKind.VOICE -> "voice"; else -> "file" }) + "-${f.id}." + (android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(f.mime.lowercase()) ?: "bin") }
    return rememberCopies<FileRow>({ it.id.toString() }, { id -> e.tx { file(id.toLong()) }?.takeIf { it.path != null } }, ::fileName, { it.mime }, { it.size }) { e.media.open(it) }
}

/** The app's own small sounds, only if the phone is not on silent. */
object Sounds {
    /** One octave and a third of the C major pentatonic scale, a note for each colour: a busy group is a chord, never a clash. */
    private val scale = floatArrayOf(0.5f, 0.561f, 0.63f, 0.749f, 0.841f, 1f, 1.122f, 1.26f)
    fun pluck(c: android.content.Context, dye: Int) = play(c, R.raw.pluck, scale[dye.coerceIn(0, 7)])
    fun sent(c: android.content.Context) = play(c, R.raw.sent)
    fun later(c: android.content.Context) = play(c, R.raw.later)
    private fun play(c: android.content.Context, res: Int, rate: Float = 1f) {
        if (c.getSystemService(android.media.AudioManager::class.java).ringerMode != android.media.AudioManager.RINGER_MODE_NORMAL) return
        android.media.MediaPlayer.create(c, res, android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT).setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build(), 0)?.apply {
            setOnCompletionListener { release() }
            if (rate != 1f) runCatching { playbackParams = playbackParams.setSpeed(rate).setPitch(rate) }
            start()
        }
    }
}

/** A strip with the voice message that is playing, on every page. */
@Composable
fun VoiceStrip() {
    val a = LocalActs.current
    val now by a.graph.voice.now.collectAsStateWithLifecycle()
    val open by a.engine.open.collectAsStateWithLifecycle()
    val n = now ?: return
    if (open == n.chat) return
    val nav = LocalNav.current
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)).padding(top = 64.dp), Alignment.TopCenter) {
        Row(Modifier.padding(horizontal = 12.dp).clip(Shape.full).background(Ui.c.surface2).clickable(onClickLabel = "Open the chat") { nav.talk(n.chat, n.file.message.ifEmpty { null }) }.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val left = if (n.file.millis > 0) 1f - n.at.toFloat() / n.file.millis else 1f
            Bobbin(left, n.playing, n.speed, androidx.compose.ui.graphics.Color.Transparent, Ui.c.text) { IconBtn(if (n.playing) R.drawable.ic_pause else R.drawable.ic_play_arrow, if (n.playing) "Pause" else "Play", tint = Ui.c.text) { a.graph.voice.toggle() } }
            Say(n.name, Type.label, Modifier.weight(1f, false), Ui.c.text, 1)
            Text("  ${length(n.at)}", color = Ui.c.text, style = Type.meta)
            if (n.more) IconBtn(R.drawable.ic_skip_next, "Next", tint = Ui.c.text, size = 20.dp) { a.graph.voice.skip() }
            IconBtn(R.drawable.ic_close, "Stop", tint = Ui.c.text, size = 20.dp) { a.graph.voice.stop() }
        }
    }
}
