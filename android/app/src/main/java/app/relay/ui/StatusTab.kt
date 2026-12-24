package app.relay.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.Engine
import app.relay.core.FileKind
import app.relay.core.FileRow
import app.relay.core.Kv
import app.relay.core.StoryGroup
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

// ---- what the status place shows, as plain data: the tab fills it from the phone, the look tests by hand

/** One person's status on the place: the newest part decides the card. */
class StatusCard(
    val id: String, val name: String, val picture: String?, val parts: Int, val fresh: Int, val latest: Long, val muted: Boolean,
    val text: String = "", val style: Int = 0, val file: FileRow? = null,
) {
    val video get() = file?.kind == FileKind.VIDEO
}

/** One of this person's own parts. */
class MyPart(val guid: String, val text: String, val style: Int, val file: FileRow?, val seen: Int, val reactions: Int, val failed: Boolean)

/** A status being made on this phone. */
class Making(val mark: String, val share: Float, val left: Int)

class StatusBoardState(val mine: List<MyPart>, val making: List<Making>, val people: List<StatusCard>?, val audience: String, /** Parts of a status that did not go out because Android ended the app. */ val unposted: Int = 0)

class StatusActs(
    val open: (String) -> Unit = {}, val openMine: () -> Unit = {}, val camera: () -> Unit = {}, val words: () -> Unit = {}, val gallery: () -> Unit = {},
    val mute: (String, Boolean) -> Unit = { _, _ -> }, val chat: (String) -> Unit = {}, val page: (String) -> Unit = {}, val retry: (String) -> Unit = {},
    val stop: (String) -> Unit = {}, val audience: () -> Unit = {}, val again: () -> Unit = {}, val forget: () -> Unit = {},
)

// ---- who sees this person's status: kept on the phone, used by every new status

object StatusWho {
    const val ALL = 0; const val EXCEPT = 1; const val ONLY = 2
    class Choice(val mode: Int = ALL, val ids: Set<String> = emptySet())
    private const val KEY = "status/who"
    fun read(t: app.relay.core.Tx): Choice {
        val s = t.kv(KEY)?.decodeToString() ?: return Choice()
        val mode = s.substringBefore('|').toIntOrNull() ?: ALL
        return Choice(mode, s.substringAfter('|', "").split(',').filter { it.isNotBlank() }.toSet())
    }
    fun write(t: app.relay.core.Tx, c: Choice) = t.put(Kv(KEY, "${c.mode}|${c.ids.joinToString(",")}".encodeToByteArray()))
    /** Who does not see it, out of [friends]. */
    fun hidden(c: Choice, friends: List<String>): Set<String> = when (c.mode) { EXCEPT -> c.ids intersect friends.toSet(); ONLY -> friends.toSet() - c.ids; else -> emptySet() }
    fun words(c: Choice, friends: Int): String = when (c.mode) { EXCEPT -> "All contacts except ${c.ids.size}"; ONLY -> "Only ${c.ids.size} of $friends"; else -> "All contacts" }
}

/**
 * A status in parts is made in the background. Until all parts are posted, what they are made from is written down here, so that
 * after Android ended the app the status place offers the rest again instead of losing it without a word.
 */
object Unposted {
    @kotlinx.serialization.Serializable private class Left(val mark: String, val uris: List<String>)
    private fun file(c: android.content.Context) = java.io.File(c.noBackupFilesDir, "unposted.json")
    private val lock = Any()
    private fun read(c: android.content.Context): List<Left> = runCatching { app.relay.core.json.decodeFromString<List<Left>>(file(c).readText()) }.getOrDefault(emptyList())
    private fun write(c: android.content.Context, all: List<Left>) { if (all.isEmpty()) file(c).delete() else file(c).writeText(app.relay.core.json.encodeToString(all)) }
    /** Made while this app runs: those are not left over, they are still being made. */
    private val running = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    fun mark() = java.util.UUID.randomUUID().toString().also { running += it }
    fun keep(c: android.content.Context, mark: String, left: List<Uri>) = synchronized(lock) { write(c, read(c).filter { it.mark != mark } + Left(mark, left.map(Uri::toString))) }
    fun drop(c: android.content.Context, mark: String) = synchronized(lock) { running -= mark; write(c, read(c).filter { it.mark != mark }) }
    /** The parts that did not go out, and what they were made from: only what is left over from an earlier start of the app. */
    fun left(c: android.content.Context): List<Uri> = synchronized(lock) { read(c).filter { it.mark !in running }.flatMap { it.uris }.distinct().map(Uri::parse) }
    fun count(c: android.content.Context): Int = synchronized(lock) { read(c).filter { it.mark !in running }.sumOf { it.uris.size } }
    fun forget(c: android.content.Context) = synchronized(lock) { write(c, read(c).filter { it.mark in running }) }
}

/** Photos and videos chosen on the status place, handed to the page that makes the status. */
object StatusDraft { @Volatile var picked: List<Uri> = emptyList() }

// ---- rings around pictures elsewhere: in the chat list and on a person's page

private val rings = java.util.WeakHashMap<Engine, StateFlow<Map<String, StoryGroup>>>()

@OptIn(ExperimentalCoroutinesApi::class)
@Composable
fun rememberRings(): Map<String, StoryGroup> {
    val a = LocalActs.current
    val f = remember(a.engine) {
        synchronized(rings) {
            rings.getOrPut(a.engine) {
                flow { while (true) { emit(Unit); delay(60_000) } } // a status that ended goes without anybody touching the phone
                    .flatMapLatest { a.dao.storyGroupsFlow(a.engine.now()) }.map { l -> l.associateBy { it.contact.id } }
                    .stateIn(a.graph.scope, SharingStarted.WhileSubscribed(5_000), emptyMap())
            }
        }
    }
    return f.collectAsStateWithLifecycle().value
}

/** A ring around a picture while the person has a status: one part for each, grey when seen. A tap on it opens the status. */
@Composable
fun StatusRing(id: String, size: Dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val g = rememberRings()[id]
    val nav = LocalNav.current
    if (g == null) return Box(modifier) { content() }
    Box(modifier.ring(g.count, g.fresh, dyeOf(id).solid, outside = true).clip(androidx.compose.foundation.shape.CircleShape)
        .clickable(onClickLabel = "Show the status") { nav.go(Page.Status(id)) }.semantics { contentDescription = if (g.fresh > 0) "New status" else "Status" }) { content() }
}

/** One arc for each part; the seen ones grey. Drawn around what it is on, so nothing moves when a status comes or goes. */
@Composable
private fun Modifier.ring(count: Int, fresh: Int, color: Color, outside: Boolean = false): Modifier = composedRing(count, fresh, color, outside)

@Composable
private fun Modifier.composedRing(count: Int, fresh: Int, color: Color, outside: Boolean): Modifier {
    val grey = Ui.c.lineStrong
    return drawBehind {
        if (count <= 0) return@drawBehind
        val w = 2.4.dp.toPx(); val r = size.minDimension / 2 + if (outside) 3.dp.toPx() else -w / 2
        val gap = if (count > 1) minOf(14f, 120f / count) else 0f; val part = 360f / count
        for (i in 0 until count) drawArc(if (i >= count - fresh) color else grey, -90f + i * part + gap / 2, part - gap, false, Offset(center.x - r, center.y - r), Size(r * 2, r * 2), style = Stroke(w, cap = StrokeCap.Round))
    }
}

// ---- the place

/** Everybody's status and this person's own: new, seen and muted, each person on a card woven in their colour. */
@Composable
fun StatusTab() {
    val a = LocalActs.current
    val nav = LocalNav.current
    val now = rememberNow(60_000)
    val me by a.engine.me.collectAsStateWithLifecycle()
    val groups by produceState<List<StoryGroup>?>(null, now / 60_000) { a.dao.storyGroupsAllFlow(now).collect { value = it } }
    val refused by a.engine.media.refused.collectAsStateWithLifecycle()
    val posting by a.engine.media.posting.collectAsStateWithLifecycle()
    val friends by remember { a.dao.friendsFlow() }.collectAsStateWithLifecycle(emptyList())
    var who by remember { mutableStateOf<StatusWho.Choice?>(null) }
    val choice by produceState(StatusWho.Choice(), who) { value = a.engine.tx { StatusWho.read(this) } }
    // Cards: the newest part of each person, with its file where the file is already here.
    val people by produceState<List<StatusCard>?>(null, groups) {
        val g = groups ?: return@produceState
        value = a.engine.tx {
            g.filter { it.contact.id != me?.id }.map { x ->
                val last = storiesOf(x.contact.id, now).lastOrNull()
                StatusCard(x.contact.id, x.contact.shown, x.contact.avatar, x.count, x.fresh, x.latest, x.contact.hideStory, last?.text.orEmpty(), last?.style ?: 0, last?.let { files(it.guid).firstOrNull() })
            }
        }
    }
    val mine by produceState(emptyList<MyPart>(), groups, refused, me?.id) {
        val id = me?.id ?: return@produceState
        value = a.engine.tx {
            storiesOf(id, now).map { s ->
                val seen = viewers(s.guid)
                MyPart(s.guid, s.text, s.style, files(s.guid).firstOrNull(), seen.size, seen.count { v -> latest(v.who, 300).any { m -> !m.message.mine && !m.message.deleted && Stories.isReaction(m.message, s.guid) } }, "story:${s.guid}" in refused)
            }
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { if (it.isNotEmpty()) { StatusDraft.picked = it; nav.go(Page.NewStatus(false)) } }
    val c = androidx.compose.ui.platform.LocalContext.current
    var unposted by remember { mutableStateOf(0) }
    LaunchedEffect(posting) { unposted = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Unposted.count(c) } }
    val state = StatusBoardState(mine, posting.map { (k, v) -> Making(k, v.share, v.left) }, people, StatusWho.words(choice, friends.size), unposted)
    StatusBoard(state, StatusActs(
        open = { nav.go(Page.Status(it)) }, openMine = { me?.id?.let { nav.go(Page.Status(it)) } }, camera = { nav.go(Page.NewStatus(true)) }, words = { nav.go(Page.NewStatus(false)) },
        gallery = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
        mute = { id, on -> a.run { chats.changeContact(id) { it.copy(hideStory = on) }; say(if (on) "Their status is muted." else "Their status shows again.") } },
        chat = { nav.talk(it) }, page = { nav.go(Page.Info(it)) }, retry = { a.engine.media.retry("story:$it") }, stop = { a.engine.media.stopPosting(it) },
        audience = { who = choice },
        again = { val l = Unposted.left(c); Unposted.forget(c); unposted = 0; StatusDraft.picked = l; nav.go(Page.NewStatus(false)) },
        forget = { Unposted.forget(c); unposted = 0 },
    )) { f -> Picture(f, Modifier.fillMaxSize(), ContentScale.Crop, 360, Color.Transparent) }
    who?.let { start -> AudienceSheet(start, friends.map { it.id to it.shown }, { who = null }) { c -> a.run { engine.tx { StatusWho.write(this, c) }; who = null } } }
}

/** "Who sees my status": everybody, everybody except some, or only some. */
@Composable
private fun AudienceSheet(start: StatusWho.Choice, friends: List<Pair<String, String>>, onClose: () -> Unit, onDone: (StatusWho.Choice) -> Unit) {
    var mode by rememberSaveable { mutableStateOf(start.mode) }
    var ids by rememberSaveable { mutableStateOf(start.ids.toList()) }
    Sheet(onClose) {
        Say("Who sees my status", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp).semantics { heading() })
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
            Chip("All contacts", mode == StatusWho.ALL) { mode = StatusWho.ALL }
            Chip("All except…", mode == StatusWho.EXCEPT) { mode = StatusWho.EXCEPT }
            Chip("Only…", mode == StatusWho.ONLY) { mode = StatusWho.ONLY }
        }
        Say(when (mode) { StatusWho.EXCEPT -> "The people chosen do not see it."; StatusWho.ONLY -> "Only the people chosen see it."; else -> "Everybody you are connected with sees it." }, Type.bodySmall, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), Ui.c.text2)
        if (mode != StatusWho.ALL) LazyColumn(Modifier.weight(1f, false)) { items(friends, { it.first }) { (id, name) -> Toggle(name, null, id in ids) { on -> ids = if (on) ids + id else ids - id } } }
        if (mode != StatusWho.ALL && friends.isEmpty()) Say("There is nobody yet.", Type.body, Modifier.padding(24.dp), Ui.c.text2)
        Button("Done", Modifier.fillMaxWidth().padding(16.dp)) { onDone(StatusWho.Choice(mode, ids.toSet())) }
    }
}

/** The place drawn from [s]: what the tab shows and what the look tests draw by hand. [picture] draws a file that is on the phone. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StatusBoard(s: StatusBoardState, on: StatusActs, head: (@Composable (Boolean) -> Unit)? = null, picture: @Composable (FileRow) -> Unit = {}) {
    val list = rememberLazyListState()
    val lifted by remember { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 0 } }
    var folded by rememberSaveable { mutableStateOf(true) }
    val people = s.people
    val muted = people.orEmpty().filter { it.muted }
    val (new, seen) = people.orEmpty().filter { !it.muted }.partition { it.fresh > 0 }
    Column(Modifier.fillMaxSize()) {
        if (head != null) head(lifted) else HomeBar("Status", lifted) { IconBtn(R.drawable.ic_group, "Who sees my status") { on.audience() } }
        LazyColumn(Modifier.weight(1f), list, PaddingValues(bottom = 120.dp)) {
            item("mine") { Mine(s, on, picture) }
            if (s.unposted > 0) item("unposted") { Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalAlignment = Alignment.End) {
                NoticeCard(if (s.unposted == 1) "A part of your status did not go out: the app was closed while it was being made." else "${s.unposted} parts of your status did not go out: the app was closed while they were being made.", "Choose again", on.again)
                Button("Let it go", kind = Btn.TEXT, small = true, onClick = on.forget)
            } }
            if (people == null) return@LazyColumn
            if (new.isNotEmpty()) item("new") { Section("New") }
            items(new, { "n" + it.id }) { c -> Woven(c, on, picture, Modifier.animateItem()) }
            if (seen.isNotEmpty()) item("seen") { Section("Seen") }
            items(seen, { "s" + it.id }) { c -> Woven(c, on, picture, Modifier.animateItem()) }
            if (muted.isNotEmpty()) item("muted") {
                Item("Muted", if (folded) "${muted.size} " + if (muted.size == 1) "person" else "people" else null, if (folded) R.drawable.ic_chevron_right else R.drawable.ic_keyboard_arrow_down, Modifier.semantics { heading() }) { folded = !folded }
            }
            if (!folded) items(muted, { "m" + it.id }) { c -> Woven(c, on, picture, Modifier.animateItem()) }
            if (new.isEmpty() && seen.isEmpty() && muted.isEmpty()) item("none") {
                Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 40.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
                    KnotSign(Ui.c.lineStrong, Modifier.size(56.dp))
                    Say("Nothing from your contacts yet", Type.titleSmall, align = androidx.compose.ui.text.style.TextAlign.Center)
                    Say("What they put up shows here for a day, on a card in their colour.", Type.bodySmall, color = Ui.c.text2, align = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        }
    }
}

/** This person's own status: the parts, how many saw each and reacted, what is still being sent, and one touch to add. */
@Composable
private fun Mine(s: StatusBoardState, on: StatusActs, picture: @Composable (FileRow) -> Unit) {
    val c = Ui.c
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(Shape.l).background(c.surface).border(1.dp, c.line, Shape.l).padding(14.dp), Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Say("My status", Type.titleSmall, Modifier.semantics { heading() })
                val seen = s.mine.sumOf { it.seen }; val felt = s.mine.sumOf { it.reactions }
                Say(if (s.mine.isEmpty()) "Add a photo, a video or some words. They go after 24 hours." else "${plural(s.mine.size, "part")} · seen ${seen}×" + if (felt > 0) " · ${plural(felt, "reaction")}" else "", Type.bodySmall, color = c.text2)
                Say(s.audience, Type.caption, color = c.text3, modifier = Modifier.clickable(onClickLabel = "Change who sees my status") { on.audience() })
            }
        }
        if (s.mine.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            s.mine.forEachIndexed { i, p ->
                Box(Modifier.size(56.dp, 80.dp).clip(Shape.s).background(if (p.file == null) paperOf(p.style) else c.surface2).clickable(onClickLabel = "Show my status") { on.openMine() }
                    .semantics { contentDescription = "Part ${i + 1} of ${s.mine.size}, seen by ${p.seen}" + (if (p.reactions > 0) ", ${plural(p.reactions, "reaction")}" else "") + if (p.failed) ", not sent" else "" }, Alignment.Center) {
                    when { p.file?.path != null -> picture(p.file); p.file != null -> Thumb(p.file); else -> Say(p.text.take(40), Type.caption, Modifier.padding(4.dp), Color.White, lines = 4) }
                    if (p.file?.kind == FileKind.VIDEO) Length(p.file.millis, Modifier.align(Alignment.BottomStart))
                    if (p.failed) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)).clickable(onClickLabel = "Send again") { on.retry(p.guid) }, Alignment.Center) { Glyph(R.drawable.ic_error, tint = Color.White, size = 22.dp) }
                }
            }
        }
        s.making.forEach { m ->
            Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                androidx.compose.material3.LinearProgressIndicator({ m.share }, Modifier.weight(1f), color = c.ink, trackColor = c.line)
                Say(if (m.left > 1) "Sending, ${m.left} parts left" else "Sending, ${(m.share * 100).toInt()}%", Type.caption, color = c.text2)
                IconBtn(R.drawable.ic_close, "Stop sending") { on.stop(m.mark) }
            }
        }
        if (s.mine.any { it.failed }) Say("A part did not reach the others. Tap it to send it again.", Type.caption, color = c.danger)
        FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            Chip("Camera", false, R.drawable.ic_photo_camera) { on.camera() }
            Chip("Gallery", false, R.drawable.ic_photo_library) { on.gallery() }
            Chip("Words", false, R.drawable.ic_edit) { on.words() }
            if (s.mine.isNotEmpty()) Chip("Viewers", false, R.drawable.ic_visibility) { on.openMine() }
        }
    }
}

/** The small picture that travels with every photo and video, while the file itself is not here. */
@Composable
private fun Thumb(f: FileRow) {
    val b: ImageBitmap? = remember(f.id) { f.thumb?.let { runCatching { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }.getOrNull() } }
    if (b != null) Image(b, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Glyph(if (f.kind == FileKind.VIDEO) R.drawable.ic_videocam else R.drawable.ic_image, tint = Ui.c.text3)
}

@Composable
private fun Length(millis: Long, modifier: Modifier) {
    if (millis <= 0) return
    Say(length(millis), Type.meta, modifier.padding(4.dp).clip(Shape.xs).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 4.dp, vertical = 1.dp), Color.White)
}

@Composable
private fun paperOf(style: Int) = Day.dyes[style.coerceIn(0, Day.dyes.lastIndex)].cloth

/**
 * One person on a card woven in their colour. Touched, its thread swings once and the card leans with it, then everything rests.
 * The newest part shows on the right in a room of fixed size, so nothing moves while it loads.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Woven(card: StatusCard, on: StatusActs, picture: @Composable (FileRow) -> Unit, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val dye = dyeOf(card.id)
    val still = Ui.still
    val pluck = rememberPluck()
    val press = remember { MutableInteractionSource() }
    var menu by remember { mutableStateOf(false) }
    LaunchedEffect(press, still) { if (!still) press.interactions.collect { if (it is PressInteraction.Press) launch { pluck.go() } } }
    val fresh = card.fresh > 0 && !card.muted
    val ink = if (fresh) dye.onCloth else Ui.c.text
    val soft = if (fresh) dye.onCloth.copy(alpha = 0.8f) else Ui.c.text2
    val about = buildString {
        append(moment(ctx, card.latest)); if (card.parts > 1) append(" · ${card.parts} parts")
        if (card.video && card.file!!.millis > 0) append(" · video ${length(card.file.millis)}")
    }
    Box(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 104.dp).shared(Travel.status(card.id), Shape.l, bounds = true) // the card becomes the page of their status
                .graphicsLayer { rotationZ = if (pluck.still) 0f else 0.8f * pluck.at(0.5f, 1f); transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f) }
                .clip(Shape.l).then(if (fresh) Modifier.cloth(dye.cloth) else Modifier.background(Ui.c.surface).border(1.dp, Ui.c.line, Shape.l))
                .drawBehind { thread(Offset(16.dp.toPx(), size.height - 10.dp.toPx()), Offset(size.width - 16.dp.toPx(), size.height - 10.dp.toPx()), if (fresh) dye.onCloth.copy(alpha = 0.35f) else dye.solid.copy(alpha = 0.5f), 1.5.dp.toPx(), pluck, 5.dp.toPx()) }
                .combinedClickable(press, androidx.compose.material3.ripple(), onClickLabel = "Show the status", onLongClickLabel = "More", onLongClick = { menu = true }) { on.open(card.id) }
                .semantics(mergeDescendants = true) {
                    contentDescription = "${card.name}, " + (if (card.fresh > 0) "${card.fresh} new, " else "") + about + if (card.muted) ", muted" else ""
                    customActions = listOf(
                        CustomAccessibilityAction(if (card.muted) "Show their status again" else "Mute their status") { on.mute(card.id, !card.muted); true },
                        CustomAccessibilityAction("Open the chat") { on.chat(card.id); true },
                        CustomAccessibilityAction("Their page") { on.page(card.id); true },
                    )
                }
                .padding(start = 14.dp, end = 10.dp, top = 12.dp, bottom = 18.dp),
            Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
        ) {
            Box(Modifier.size(60.dp).ring(card.parts, if (card.muted) 0 else card.fresh, if (fresh) dye.onCloth else dye.solid), Alignment.Center) { Avatar(card.id, card.name, card.picture, 50.dp, Modifier.shared(Travel.face("status/" + card.id), Shape.full)) }
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                Say(card.name, Type.titleSmall, color = ink, lines = 2)
                Say(about, Type.bodySmall, color = soft, lines = 2)
                if (card.text.isNotBlank()) androidx.compose.material3.Text(card.text.replace('\n', ' '), color = soft, style = Type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.width(60.dp).height(80.dp).clip(Shape.s).background(if (card.file == null) paperOf(card.style) else Color.Black.copy(alpha = 0.15f)), Alignment.Center) {
                val f = card.file
                when { f?.path != null && f.kind == FileKind.IMAGE -> picture(f); f != null -> Thumb(f); else -> Say(card.text.take(30), Type.meta, Modifier.padding(4.dp), Color.White, lines = 4) }
                if (card.video) { Glyph(R.drawable.ic_play_arrow, tint = Color.White, size = 22.dp); Length(f!!.millis, Modifier.align(Alignment.BottomStart)) }
            }
        }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem({ androidx.compose.material3.Text(if (card.muted) "Show their status again" else "Mute their status") }, { menu = false; on.mute(card.id, !card.muted) })
            DropdownMenuItem({ androidx.compose.material3.Text("Open the chat") }, { menu = false; on.chat(card.id) })
            DropdownMenuItem({ androidx.compose.material3.Text("Their page") }, { menu = false; on.page(card.id) })
        }
    }
}
