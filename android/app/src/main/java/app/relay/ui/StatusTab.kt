package app.relay.ui

import android.net.Uri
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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.Engine
import app.relay.core.FileKind
import app.relay.core.FileRow
import app.relay.core.FileState
import app.relay.core.Kv
import app.relay.core.StoryGroup
import app.relay.core.onlyFor
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp

// ---- what the status place shows, as plain data: the tab fills it from the phone, the look tests by hand

/** One person's status on the place: the newest part decides the card. */
class StatusCard(
    val id: String, val name: String, val picture: String?, val parts: Int, val fresh: Int, val latest: Long, val muted: Boolean,
    val text: String = "", val style: Int = 0, val file: FileRow? = null, /** When each part was put up. */ val ats: List<Long> = listOf(latest),
    /** So many of the parts are for this person alone. */ val only: Int = 0,
) {
    val video get() = file?.kind == FileKind.VIDEO
}

/** One of this person's own parts. */
class MyPart(val guid: String, val text: String, val style: Int, val file: FileRow?, val seen: Int, val reactions: Int, val failed: Boolean, val at: Long = 0, /** The one person it is for. */ val only: String? = null)

/** A status being made on this phone. */
class Making(val mark: String, val share: Float, val left: Int)

/** Somebody's face: who it is, the name said for them, their picture. */
class PersonFace(val id: String, val name: String, val picture: String?)

class StatusBoardState(
    val mine: List<MyPart>, val making: List<Making>, val people: List<StatusCard>?, val audience: String, /** Parts of a status that did not go out because Android ended the app. */ val unposted: Int = 0,
    /** This person, and their ring while their status is up: how long it stays, who saw it. */ val me: PersonFace? = null, val ring: MyRing? = null,
    val now: Long = ring?.now ?: System.currentTimeMillis(),
)

class StatusActs(
    val open: (String) -> Unit = {}, val openMine: () -> Unit = {}, val seenBy: () -> Unit = {}, val camera: () -> Unit = {}, val words: () -> Unit = {}, val gallery: () -> Unit = {},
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
    @kotlinx.serialization.Serializable private class Left(val mark: String, val uris: List<String>, /** The one person they are for. */ val only: String? = null)
    private fun file(c: android.content.Context) = java.io.File(c.noBackupFilesDir, "unposted.json")
    private val lock = Any()
    private fun read(c: android.content.Context): List<Left> = runCatching { app.relay.core.json.decodeFromString<List<Left>>(file(c).readText()) }.getOrDefault(emptyList())
    private fun write(c: android.content.Context, all: List<Left>) { if (all.isEmpty()) file(c).delete() else file(c).writeText(app.relay.core.json.encodeToString(all)) }
    /** Made while this app runs: those are not left over, they are still being made. */
    private val running = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    fun mark() = java.util.UUID.randomUUID().toString().also { running += it }
    fun keep(c: android.content.Context, mark: String, left: List<Uri>, only: String? = null) = synchronized(lock) { write(c, read(c).filter { it.mark != mark } + Left(mark, left.map(Uri::toString), only)) }
    fun drop(c: android.content.Context, mark: String) = synchronized(lock) { running -= mark; write(c, read(c).filter { it.mark != mark }) }
    /** The parts that did not go out: only what is left over from an earlier start of the app. */
    fun count(c: android.content.Context): Int = synchronized(lock) { read(c).filter { it.mark !in running }.sumOf { it.uris.size } }
    /** Takes out what is offered again now, and for whom it was. What is for one person never gets into one basket with the rest: the others stay for the next time. */
    fun take(c: android.content.Context): Pair<List<Uri>, String?> = synchronized(lock) {
        val all = read(c); val old = all.filter { it.mark !in running }; val only = old.firstOrNull()?.only; val now = old.filter { it.only == only }
        write(c, all - now.toSet()); now.flatMap { it.uris }.distinct().map(Uri::parse) to only
    }
    fun forget(c: android.content.Context) = synchronized(lock) { write(c, read(c).filter { it.mark in running }) }
}

/** Photos and videos chosen on the status place, handed to the page that makes the status. */
object StatusDraft { @Volatile var picked: List<Uri> = emptyList(); /** The one person it is for, where that was chosen before. */ @Volatile var only: String? = null }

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
                val all = storiesOf(x.contact.id, now); val last = all.lastOrNull()
                StatusCard(x.contact.id, x.contact.shown, x.contact.avatar, x.count, x.fresh, x.latest, x.contact.hideStory, last?.text.orEmpty(), last?.style ?: 0, last?.let { files(it.guid).firstOrNull() }, all.map { it.at }.ifEmpty { listOf(x.latest) }, all.count { onlyFor(it.guid) != null })
            }
        }
    }
    val mine by produceState(emptyList<MyPart>(), groups, refused, me?.id) {
        val id = me?.id ?: return@produceState
        value = a.engine.tx {
            storiesOf(id, now).map { s ->
                val seen = viewers(s.guid)
                MyPart(s.guid, s.text, s.style, files(s.guid).firstOrNull(), seen.size, seen.count { v -> latest(v.who, 300).any { m -> !m.message.mine && !m.message.deleted && Stories.isReaction(m.message, s.guid) } }, "story:${s.guid}" in refused, s.at, onlyFor(s.guid)?.let { contact(it)?.shown ?: "one person" })
            }
        }
    }
    val pick = rememberGallery(10, films = true, onCamera = { nav.go(Page.NewStatus(true)) }) { StatusDraft.picked = it; nav.go(Page.NewStatus(false)) }
    val c = androidx.compose.ui.platform.LocalContext.current
    var unposted by remember { mutableStateOf(0) }
    LaunchedEffect(posting) { unposted = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Unposted.count(c) } }
    val ring = rememberMyRing()
    val state = StatusBoardState(mine, posting.map { (k, v) -> Making(k, v.share, v.left) }, people, StatusWho.words(choice, friends.size), unposted, me?.let { PersonFace(it.id, it.name, it.picture) }, ring, now)
    StatusBoard(state, StatusActs(
        open = { nav.go(Page.Status(it)) }, openMine = { me?.id?.let { nav.go(Page.Status(it)) } }, seenBy = { me?.id?.let { nav.go(Page.Status(it, seen = true)) } }, camera = { nav.go(Page.NewStatus(true)) }, words = { nav.go(Page.NewStatus(false)) },
        gallery = { pick.open() },
        mute = { id, on -> a.run { chats.changeContact(id) { it.copy(hideStory = on) }; say(if (on) "Their status is muted." else "Their status shows again.") } },
        chat = { nav.go(Page.Talk(it)) }, page = { nav.go(Page.Info(it)) }, // back from there is the status place again
        retry = { a.engine.media.retry("story:$it") }, stop = { a.engine.media.stopPosting(it) },
        audience = { who = choice },
        again = { val (l, one) = Unposted.take(c); unposted = Unposted.count(c); StatusDraft.picked = l; StatusDraft.only = one; nav.go(Page.NewStatus(false)) },
        forget = { Unposted.forget(c); unposted = 0 },
    )) { f -> Picture(f, Modifier.fillMaxSize(), ContentScale.Crop, 360, Color.Transparent) }
    who?.let { start -> AudienceSheet(start, friends.map { it.id to it.shown }, { who = null }) { c -> a.run { engine.tx { StatusWho.write(this, c) }; who = null } } }
}

/** "Who sees my status": everybody, everybody except some, or only some. */
@Composable
private fun AudienceSheet(start: StatusWho.Choice, friends: List<Pair<String, String>>, onClose: () -> Unit, onDone: (StatusWho.Choice) -> Unit) {
    var mode by rememberSaveable { mutableStateOf(start.mode) }
    var ids by rememberSaveable { mutableStateOf(start.ids.toList()) }
    Sheet(onClose, own = true) {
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
    val under: @Composable (@Composable () -> Unit) -> Unit = { page ->
        if (head != null) Column(Modifier.fillMaxSize()) { head(lifted); Box(Modifier.weight(1f)) { page() } }
        else HomeStage(Spot.STATUS, actions = { IconBtn(R.drawable.ic_group, "Who sees my status") { on.audience() } }) { page() }
    }
    under {
        LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(top = if (head == null) HEM_ROOM else 0.dp, bottom = 120.dp)) {
            item("mine") { Mine(s, on, picture) }
            if (s.unposted > 0) item("unposted") { Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalAlignment = Alignment.End) {
                NoticeCard(if (s.unposted == 1) "A part of your status did not go out: the app was closed while it was being made." else "${s.unposted} parts of your status did not go out: the app was closed while they were being made.", "Choose again", on.again)
                Button("Let it go", kind = Btn.TEXT, small = true, onClick = on.forget)
            } }
            if (people == null) return@LazyColumn
            if (new.isNotEmpty()) item("new") { Section("New") }
            items(new, { "n" + it.id }) { c -> Woven(c, s.now, on, picture, Modifier.animateItem()) }
            if (seen.isNotEmpty()) item("seen") { Section("Seen") }
            items(seen, { "s" + it.id }) { c -> Woven(c, s.now, on, picture, Modifier.animateItem()) }
            if (muted.isNotEmpty()) item("muted") {
                Item("Muted", if (folded) "${muted.size} " + if (muted.size == 1) "person" else "people" else null, if (folded) R.drawable.ic_chevron_right else R.drawable.ic_keyboard_arrow_down, Modifier.semantics { heading() }) { folded = !folded }
            }
            if (!folded) items(muted, { "m" + it.id }) { c -> Woven(c, s.now, on, picture, Modifier.animateItem()) }
            if (new.isEmpty() && seen.isEmpty() && muted.isEmpty()) item("none") {
                Column(Modifier.fillMaxWidth().padding(vertical = 20.dp), Arrangement.spacedBy(6.dp)) {
                    BareSign(Bare.RING, Modifier.fillMaxWidth().height(170.dp), (s.me?.let { dyeOf(it.id) } ?: Ui.dye).solid)
                    Say("Nothing from your contacts yet", Type.title, Modifier.padding(horizontal = 24.dp))
                    Say("What they put up shows here for a day, on a card in their colour.", Type.body, Modifier.padding(horizontal = 24.dp), Ui.c.text2)
                }
            }
        }
    }
}

/**
 * The day of a status, for that is how long it lives: the left end is now, and in 24 hours everything on the thread wanders to its right end
 * and is gone. A knot for every part, put up so long ago ([ages], in shares of a day); dashed what has passed since the last one, whole what it
 * still has. Nothing up: all of it is dashed, with an open loop at its beginning.
 */
private fun DrawScope.dayThread(from: Float, to: Float, y: Float, ages: List<Float>, ink: Color, soft: Color, ground: Color, w: Float, pluck: Pluck? = null) {
    val long = to - from; val swing = 5.dp.toPx()
    fun sway(x: Float) = if (pluck == null) 0f else swing * pluck.at((x - from) / long)
    if (ages.isEmpty()) {
        val u = 1.dp.toPx()
        thread(Offset(from + 32 * u, y), Offset(to, y), soft, 2 * u, effect = future())
        cord(Path().apply { moveTo(from + u, y + 6 * u); cubicTo(from + 11 * u, y + 7 * u, from + 22 * u, y - 3 * u, from + 15 * u, y - 9 * u); cubicTo(from + 9 * u, y - 13 * u, from + 2 * u, y - 6 * u, from + 9 * u, y - 1.5f * u); cubicTo(from + 14 * u, y + 2 * u, from + 21 * u, y, from + 27 * u, y) }, ink, 3 * u)
        return
    }
    val at = ages.map { from + long * it.coerceIn(0f, 1f) }; val newest = at.min(); val r = 1.5f * w + 0.5.dp.toPx()
    // One thread, so that it swings as one: seen dashed on this side of the newest knot and whole on the other.
    clipRect(from - w, y - 2 * swing, newest, y + 2 * swing) { thread(Offset(from, y), Offset(to, y), soft, 0.65f * w, pluck, swing, effect = future()) }
    clipRect(newest, y - 2 * swing, to + w, y + 2 * swing) { thread(Offset(from, y), Offset(to, y), ink, w, pluck, swing) }
    at.forEach { x -> knot(Offset(x.coerceIn(from + r, to - r), y + sway(x)), ink, ground, r, ring = 1.5.dp.toPx()) }
}

private fun ages(ats: List<Long>, now: Long) = ats.map { ((now - it).toFloat() / MyRing.DAY).coerceIn(0f, 1f) }

/** What a card lies on: paper by day, the ground of its colour at night. */
@Composable
private fun under(dye: Dye) = if (Ui.c.dark) lerp(dye.ground, dye.tint, 0.5f) else Ui.c.surface

/**
 * This person's own status as one piece: their face in its ring, what is up and for how long, the parts on a strip of fixed height,
 * who saw it with their faces, and one band of three ways to add. The piece keeps its size whether a status is up or not.
 */
@Composable
private fun Mine(s: StatusBoardState, on: StatusActs, picture: @Composable (FileRow) -> Unit) {
    val c = Ui.c
    val r = s.ring
    val up = s.mine.isNotEmpty()
    val dye = s.me?.let { dyeOf(it.id) } ?: Ui.dye
    val seen = r?.viewers.orEmpty()
    val felt = s.mine.sumOf { it.reactions }
    val known = remember { mutableStateOf<Set<String>?>(null) }
    Column(Modifier.testTag("my-status").fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(Shape.l).background(under(dye)).border(1.dp, c.line, Shape.l).padding(14.dp), Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(60.dp), Alignment.Center) {
                val face = Modifier.size(52.dp).myRing(r, dye.solid, 4.dp, sign = false).clip(Shape.full)
                    .then(if (up) Modifier.clickable(onClickLabel = "Show my status") { on.openMine() } else Modifier)
                    .semantics { contentDescription = r?.takeIf { it.up }?.let(::myRingWords) ?: "You, no status up" }
                Box(face) { s.me?.let { Avatar(it.id, it.name, it.picture, 52.dp) } }
            }
            Column(Modifier.weight(1f)) {
                Say("My status", Type.titleSmall, Modifier.semantics { heading() })
                val about = when {
                    s.making.isNotEmpty() -> s.making.first().let { m -> if (m.left > 1) "Sending, ${m.left} parts left" else "Sending, ${(m.share * 100).toInt()}%" }
                    up && r != null && r.up -> "${plural(s.mine.size, "part")} · ${leftWords(r.ends, r.now)}"
                    up -> plural(s.mine.size, "part")
                    else -> "Nothing up now"
                }
                Say(about, Type.bodySmall, color = c.text2, lines = 2)
                Say(s.audience, Type.caption, color = c.text3, modifier = Modifier.clip(Shape.s).clickable(onClickLabel = "Change who sees my status") { on.audience() }.padding(vertical = 5.dp), lines = 2)
            }
        }
        // The strip and the line under it take the same room with a status and without one: nothing jumps when the first part comes or the last goes.
        Column(Modifier.fillMaxWidth().heightIn(min = 124.dp), Arrangement.spacedBy(8.dp)) {
            if (up || s.making.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().height(80.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                    val before = known.value
                    androidx.compose.runtime.SideEffect { known.value = s.mine.map { it.guid }.toSet() }
                    s.mine.forEachIndexed { i, p -> androidx.compose.runtime.key(p.guid) {
                        val new = remember { before != null && p.guid !in before } // posted while the place is open: it is woven in
                        Box(Modifier.arrive(true, new).size(56.dp, 80.dp).clip(Shape.s).background(if (p.file == null) paperOf(p.style) else c.surface2).clickable(onClickLabel = if (p.failed) "Send again" else "Show my status") { if (p.failed) on.retry(p.guid) else on.openMine() }
                            .semantics(mergeDescendants = true) { contentDescription = "Part ${i + 1} of ${s.mine.size}, seen by ${p.seen}" + (if (p.reactions > 0) ", ${plural(p.reactions, "reaction")}" else "") + (if (p.only != null) ", only for ${p.only}" else "") + if (p.failed) ", not sent" else "" }, Alignment.Center) {
                            when { p.file?.path != null -> picture(p.file); p.file != null -> Thumb(p.file, !p.failed); else -> Few(p.text, Type.caption, 48.dp, 5) }
                            if (p.file?.kind == FileKind.VIDEO) Length(p.file.millis, Modifier.align(Alignment.BottomStart))
                            if (p.only != null) Box(Modifier.align(Alignment.TopEnd).padding(4.dp).clip(Shape.full).background(Color.Black.copy(alpha = 0.6f)).padding(2.dp)) { Glyph(R.drawable.ic_person, tint = Color.White, size = 14.dp) }
                            if (p.failed) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)), Alignment.Center) { Glyph(R.drawable.ic_error, tint = Color.White, size = 22.dp) }
                        }
                    } }
                    s.making.forEach { m -> Spool(m, dye.solid) { on.stop(m.mark) } }
                }
                when {
                    s.mine.any { it.failed } -> Row(Modifier.heightIn(min = 36.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                        Glyph(R.drawable.ic_error, tint = c.danger, size = 18.dp)
                        Say("A part did not reach the others. Tap it to send it again.", Type.caption, color = c.danger)
                    }
                    else -> SeenBy(seen, felt, under(dye), on.seenBy)
                }
            } else {
                // The strip as it will be: the first part has its place already.
                Row(Modifier.fillMaxWidth().heightIn(min = 80.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Box(Modifier.size(56.dp, 80.dp).clip(Shape.s).clickable(onClickLabel = "Add words to my status") { on.words() }.dashed(dye.solid, 10.dp).semantics { contentDescription = "Add the first part" }, Alignment.Center) { Glyph(R.drawable.ic_add, tint = dye.solid, size = 22.dp) }
                    Box(Modifier.size(28.dp, 80.dp).dashed(c.line, 10.dp))
                    Say("Add a photo, a video or some words. They go after 24 hours.", Type.bodySmall, Modifier.weight(1f).padding(start = 6.dp), c.text2)
                }
                Say("Who saw it shows here, with their faces.", Type.caption, Modifier.padding(top = 4.dp), c.text3)
            }
        }
        Band(listOf(Triple("Camera", R.drawable.ic_photo_camera, on.camera), Triple("Gallery", R.drawable.ic_photo_library, on.gallery), Triple("Words", R.drawable.ic_edit, on.words)))
        // The day of this status. The same room with a status and without one.
        val ats = s.mine.map { it.at }.filter { it > 0 }.ifEmpty { if (up) listOfNotNull(r?.latest) else emptyList() }
        Column(Modifier.testTag("my-day").fillMaxWidth()) {
            val ages = ages(ats, s.now); val ground = under(dye); val soft = if (up) c.lineStrong else dye.solid
            Canvas(Modifier.fillMaxWidth().height(24.dp).clearAndSetSemantics { }) { dayThread(2.dp.toPx(), size.width - 2.dp.toPx(), size.height / 2 + 1.dp.toPx(), ages, dye.solid, soft, ground, 3.dp.toPx()) }
            Box(Modifier.fillMaxWidth(), if (ats.isEmpty()) Alignment.CenterStart else Alignment.CenterEnd) {
                Whole(if (ats.isEmpty()) "The first one is tied here" else "The last one goes at ${clock(LocalContext.current, ats.max() + MyRing.DAY)}", Type.caption, color = c.text2)
            }
        }
    }
}

/** "Seen by 4" with the latest faces, one touch to the list of who saw it. */
@Composable
private fun SeenBy(seen: List<app.relay.core.Contact>, felt: Int, /** What the row lies on. */ ground: Color, onClick: () -> Unit) {
    val c = Ui.c
    val names = seen.take(2).joinToString(" and ") { it.shown } + if (seen.size > 2) " and ${seen.size - 2} more" else ""
    Row(Modifier.fillMaxWidth().heightIn(min = 36.dp).clip(Shape.full).then(if (seen.isEmpty()) Modifier else Modifier.clickable(onClickLabel = "Who saw it", onClick = onClick))
        .semantics(mergeDescendants = true) { contentDescription = if (seen.isEmpty()) "Nobody has seen it yet" else "Seen by ${seen.size}: $names" + if (felt > 0) ", ${plural(felt, "reaction")}" else "" },
        Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        if (seen.isNotEmpty()) Box(Modifier.height(28.dp).width((28 + 18 * (minOf(seen.size, 4) - 1)).dp)) {
            seen.take(4).forEachIndexed { i, p -> Box(Modifier.padding(start = (18 * i).dp).size(28.dp).clip(Shape.full).background(ground).padding(2.dp)) { Avatar(p.id, p.shown, p.avatar, 24.dp) } }
        }
        androidx.compose.foundation.layout.FlowRow(Modifier.weight(1f), Arrangement.spacedBy(10.dp), itemVerticalAlignment = Alignment.CenterVertically) { // with large letters the reactions stand below, whole
            Say(if (seen.isEmpty()) "Nobody has seen it yet" else "Seen by ${seen.size}", Type.label, color = if (seen.isEmpty()) c.text3 else c.text, lines = 1)
            if (felt > 0) Say(plural(felt, "reaction"), Type.caption, color = c.text2, lines = 1)
        }
        if (seen.isNotEmpty()) { Glyph(R.drawable.ic_chevron_right, tint = c.text3, size = 20.dp) }
    }
}

/** A part being sent: a frame on the strip with its thread running across as far as it got. */
@Composable
private fun Spool(m: Making, dye: Color, onStop: () -> Unit) {
    val c = Ui.c
    Box(Modifier.size(56.dp, 80.dp).clip(Shape.s).background(c.surface2).drawBehind {
        val y = size.height - 12.dp.toPx(); val x0 = 8.dp.toPx(); val x1 = size.width - 8.dp.toPx()
        drawLine(c.lineStrong, Offset(x0, y), Offset(x1, y), 1.2.dp.toPx(), StrokeCap.Round)
        val to = x0 + (x1 - x0) * m.share.coerceIn(0f, 1f)
        drawLine(dye, Offset(x0, y), Offset(to, y), 2.6.dp.toPx(), StrokeCap.Round); drawCircle(dye, 3.2.dp.toPx(), Offset(to, y))
    }.semantics(mergeDescendants = true) { contentDescription = "Being sent, ${(m.share * 100).toInt()}%" }) {
        IconBtn(R.drawable.ic_close, "Stop sending", Modifier.align(Alignment.TopCenter), size = 20.dp) { onStop() }
    }
}

/** Three ways to add, as one band: never wraps, whatever the width and the size of the text. */
@Composable
private fun Band(ways: List<Triple<String, Int, () -> Unit>>) {
    val c = Ui.c
    val tap = haptics()
    val px = with(androidx.compose.ui.platform.LocalDensity.current) { minOf(14.sp.toPx(), 18.dp.toPx()).toSp() }
    Row(Modifier.fillMaxWidth().height(64.dp).clip(Shape.m).background(c.surface2)) {
        ways.forEachIndexed { i, (label, icon, go) ->
            if (i > 0) Box(Modifier.width(1.dp).fillMaxHeight().padding(vertical = 14.dp).background(c.line))
            Column(Modifier.weight(1f).fillMaxHeight().clickable(role = androidx.compose.ui.semantics.Role.Button) { tap.play(Tap.PICK); go() }.semantics(mergeDescendants = true) { contentDescription = label },
                Arrangement.Center, Alignment.CenterHorizontally) {
                Glyph(icon, tint = c.text, size = 22.dp)
                androidx.compose.material3.Text(label, Modifier.padding(top = 4.dp).clearAndSetSemantics { }, color = c.text, style = Type.labelSmall.copy(fontSize = px, lineHeight = px * 1.3f), maxLines = 1)
            }
        }
    }
}

/** The small picture that travels with every photo and video, while the file itself is not here. Without one a [sign] says what it is, unless another sign lies there already. */
@Composable
private fun Thumb(f: FileRow, sign: Boolean) {
    val b: ImageBitmap? = remember(f.id) { tiny(f.thumb) }
    if (b != null) Image(b, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else if (sign) Glyph(if (f.kind == FileKind.VIDEO) R.drawable.ic_videocam else R.drawable.ic_image, tint = Ui.c.text3)
}

/** The words of a status on its small paper, 80 dp high. No word is broken in two: the letters get smaller until the longest one has room, and until all of it has, but no smaller than 9 dp. */
@Composable
private fun Few(text: String, style: androidx.compose.ui.text.TextStyle, wide: Dp, lines: Int) {
    val measure = androidx.compose.ui.text.rememberTextMeasurer()
    val room = with(androidx.compose.ui.platform.LocalDensity.current) { wide.toPx() }
    val words = text.take(80).trim(); val whole = style.forText(words)
    // Measured again at each size: the gaps between letters and the rounding of small letters do not shrink evenly.
    fun sized(k: Float) = if (k == 1f) whole else whole.copy(fontSize = whole.fontSize * k, lineHeight = whole.lineHeight * k, letterSpacing = androidx.compose.ui.unit.TextUnit.Unspecified)
    val fit = remember(words, whole, room) { val each = words.split(Regex("\\s+")); var k = 1f; while (k > 0.4f && each.any { measure.measure(it, sized(k), softWrap = false).size.width > room }) k -= 0.05f; k }
    val here = androidx.compose.ui.platform.LocalDensity.current
    val all = remember(words, fit, here) {
        val page = androidx.compose.ui.unit.Constraints(maxWidth = room.toInt(), maxHeight = with(here) { 72.dp.roundToPx() }); val least = with(here) { 9.dp.toPx() / whole.fontSize.toPx() }
        generateSequence(fit) { it - 0.05f }.takeWhile { it == fit || it >= least }.firstOrNull { k -> measure.measure(words, sized(k), TextOverflow.Ellipsis, maxLines = lines, constraints = page).let { it.lineCount == 0 || !it.isLineEllipsized(it.lineCount - 1) } } ?: fit // too long at any size: it stays as large as it is, and its end is cut
    }
    Say(words, sized(all), Modifier.padding(4.dp).width(wide), Color.White, lines = lines, align = androidx.compose.ui.text.style.TextAlign.Center)
}

@Composable
private fun Length(millis: Long, modifier: Modifier) {
    if (millis <= 0) return
    Whole(length(millis), Type.meta, modifier.padding(4.dp).clip(Shape.xs).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 4.dp, vertical = 1.dp), Color.White)
}

@Composable
private fun paperOf(style: Int) = Day.dyes[style.coerceIn(0, Day.dyes.lastIndex)].cloth

/**
 * One person on a card woven in their colour. Touched, its thread swings once and the card leans with it, then everything rests.
 * The newest part shows on the right in a room of fixed size, so nothing moves while it loads.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Woven(card: StatusCard, now: Long, on: StatusActs, picture: @Composable (FileRow) -> Unit, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val dye = dyeOf(card.id)
    val still = Ui.still
    val pluck = rememberPluck()
    val press = remember { MutableInteractionSource() }
    var menu by remember { mutableStateOf(false) }
    var known by remember { androidx.compose.runtime.mutableLongStateOf(card.latest) }
    LaunchedEffect(card.latest) { if (card.latest > known && !still) pluck.go(); known = card.latest } // a new part: the card's thread swings once
    LaunchedEffect(press, still) { if (!still) press.interactions.collect { if (it is PressInteraction.Press) launch { pluck.go() } } }
    val fresh = card.fresh > 0 && !card.muted
    val ages = ages(card.ats, now); val ground = under(dye); val lines = Ui.c.lineStrong
    val ink = if (fresh) dye.onCloth else Ui.c.text
    val soft = if (fresh) dye.onCloth.copy(alpha = 0.8f) else Ui.c.text2
    val about = buildString {
        append(moment(ctx, card.latest)); if (card.parts > 1) append(" · ${card.parts} parts")
        if (card.only > 0) append(if (card.only == card.parts) " · only for you" else " · ${card.only} only for you")
        if (card.video && card.file!!.millis > 0) append(" · video ${length(card.file.millis)}")
    }
    Box(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 104.dp).shared(Travel.status(card.id), Shape.l, bounds = true) // the card becomes the page of their status
                .graphicsLayer { rotationZ = if (pluck.still) 0f else 0.8f * pluck.at(0.5f, 1f); transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f) }
                .clip(Shape.l).then(if (fresh) Modifier.cloth(dye.cloth) else Modifier.background(ground).border(1.dp, Ui.c.line, Shape.l))
                .drawBehind { dayThread(16.dp.toPx(), size.width - 16.dp.toPx(), size.height - 12.dp.toPx(), ages, if (fresh) dye.onCloth else dye.solid, if (fresh) dye.onCloth.copy(alpha = 0.6f) else lines, if (fresh) dye.cloth else ground, 2.4.dp.toPx(), pluck) }
                .combinedClickable(press, androidx.compose.material3.ripple(), onClickLabel = "Show the status", onLongClickLabel = "More", onLongClick = { menu = true }) { on.open(card.id) }
                .semantics(mergeDescendants = true) {
                    contentDescription = "${card.name}, " + (if (card.fresh > 0) "${card.fresh} new, " else "") + about + if (card.muted) ", muted" else ""
                    customActions = listOf(
                        CustomAccessibilityAction(if (card.muted) "Show their status again" else "Mute their status") { on.mute(card.id, !card.muted); true },
                        CustomAccessibilityAction("Open the chat") { on.chat(card.id); true },
                        CustomAccessibilityAction("Their page") { on.page(card.id); true },
                    )
                }
                .padding(start = 14.dp, end = 10.dp, top = 12.dp, bottom = 22.dp),
            Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
        ) {
            Box(Modifier.size(60.dp).statusRing(card.parts, if (card.muted) 0 else card.fresh, if (fresh) dye.onCloth else dye.solid, card.latest, 5.dp, plain = if (fresh) dye.onCloth.copy(alpha = 0.45f) else Ui.c.lineStrong)
                .semantics { contentDescription = ringWords(card.parts, if (card.muted) 0 else card.fresh) }, Alignment.Center) { Avatar(card.id, card.name, card.picture, 50.dp, Modifier.shared(Travel.face("status/" + card.id), Shape.full)) }
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                Say(card.name, Type.titleSmall, color = ink, lines = 2)
                Say(about, Type.bodySmall, color = soft, lines = 2)
                if (card.text.isNotBlank()) androidx.compose.material3.Text(card.text.replace('\n', ' '), color = soft, style = Type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.width(60.dp).height(80.dp).clip(Shape.s).background(if (card.file == null) paperOf(card.style) else Color.Black.copy(alpha = 0.15f)), Alignment.Center) {
                val f = card.file
                when { f?.state == FileState.READY && f.kind == FileKind.IMAGE -> picture(f); f != null -> Thumb(f, !card.video); else -> Few(card.text, Type.meta, 50.dp, 5) }
                if (card.video) { Glyph(R.drawable.ic_play_arrow, tint = Color.White, size = 22.dp); Length(f!!.millis, Modifier.align(Alignment.BottomStart)) }
            }
        }
        MenuCloth(menu, { menu = false }) {
            MenuRow(if (card.muted) "Show their status again" else "Mute their status") { menu = false; on.mute(card.id, !card.muted) }
            MenuRow("Open the chat") { menu = false; on.chat(card.id) }
            MenuRow("Their page") { menu = false; on.page(card.id) }
        }
    }
}
