package app.relay.ui

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.Attic
import app.relay.core.FileKind
import app.relay.core.FileRow
import app.relay.core.Keep
import app.relay.core.Settings
import app.relay.core.Space
import app.relay.core.SpaceFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.IOException

/** One sort of files in the picture of the room: its name, the place of its colour among the dyes, and what belongs to it. */
private class Sort(val name: String, val dye: Int, val kinds: Set<Int>)
private val SORTS = listOf(
    Sort("Photos", 0, setOf(FileKind.IMAGE, FileKind.STICKER)), Sort("Videos", 4, setOf(FileKind.VIDEO)),
    Sort("Files and music", 6, setOf(FileKind.FILE, FileKind.AUDIO)), Sort("Voice messages", 2, setOf(FileKind.VOICE)),
)
private const val RECORDINGS = 1
private const val FACES = 3

/** What takes room on this phone and in the person's own cloud, what may leave this phone, and how it does so by itself. */
@Composable
internal fun RoomPart(s: Settings, set: ((Settings) -> Settings) -> Unit) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = LocalContext.current
    val kinds by remember { a.dao.kindsFlow() }.collectAsStateWithLifecycle(emptyList())
    val faces by remember { a.engine.faces.roomFlow() }.collectAsStateWithLifecycle(0 to 0L)
    val taped by produceState(0L) { value = a.graph.recorded() }
    val cloud by remember { a.engine.attic.cloud() }.collectAsStateWithLifecycle(null)
    val pace by produceState<Long?>(null, kinds, s.atticKeep) { value = a.engine.space.pace() }
    val files = kinds.sumOf { it.bytes }
    val room = remember(files) { phoneFree(c) }
    var look by remember { mutableStateOf<StoreLook?>(null) }
    var now by remember { mutableStateOf(false) }
    var what by remember { mutableStateOf(false) }
    val there = cloud?.takeIf { s.attic }
    val inside = Modifier.padding(horizontal = 16.dp)

    if (there != null && Space.nearly(there.used, there.all) && (there.full || !s.atticBeside)) Box(inside) { NoticeCard(if (there.full) "Your ${cloudName(s.atticPlace)} is full, and your Google Drive nearly. New photos and files are on this phone only." else "Your ${cloudName(s.atticPlace)} is nearly full. Once it is, new photos and files are on this phone only.", "What to do") { what = true } }
    if (there != null && there.lost > 0) Box(inside) { NoticeCard("${plural(there.lost, "file")} that had left this phone ${if (there.lost == 1) "was" else "were"} deleted in your ${cloudName(s.atticPlace)}. A tap in the chat asks the other phones for it.", "Look there") { nav.go(Page.Backup) } }

    val dyes = Ui.c.dyes
    val sorts = SORTS.mapNotNull { x -> val own = kinds.filter { it.kind in x.kinds }; if (own.isEmpty()) null else Triple(x.name, dyes[x.dye].solid, own.sumOf { it.count } to own.sumOf { it.bytes }) } +
        (if (taped > 0) listOf(Triple("Recorded calls", dyes[RECORDINGS].solid, 0 to taped)) else emptyList<Triple<String, Color, Pair<Int, Long>>>()) +
        (if (faces.first > 0) listOf(Triple("Old profile pictures", dyes[FACES].solid, faces)) else emptyList())
    Card {
        Ribbon(sorts.map { it.second to it.third.second })
        Item("Photos, videos and files", "${size(c, files)}, encrypted on this phone", R.drawable.ic_image) { nav.go(Page.Gallery(null)) }
        if (sorts.isNotEmpty()) Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
            for ((name, color, n) in sorts) Row(Modifier.fillMaxWidth().heightIn(min = 34.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                Box(Modifier.size(24.dp), Alignment.Center) { val ground = Ui.c.surface; Canvas(Modifier.size(12.dp)) { knot(center, color, ground, size.minDimension / 2, ring = 0f) } }
                FlowRow(Modifier.weight(1f), Arrangement.SpaceBetween) { // with large letters the size stands below the name
                    Say(if (n.first > 0) "$name · ${n.first}" else name, Type.body, Modifier.padding(end = 12.dp))
                    Say(size(c, n.second), Type.body, color = Ui.c.text2)
                }
            }
        }
        Line()
        Item("Free on this phone", if (room == null) "The phone does not say" else size(c, room), R.drawable.ic_storage)
    }

    Section("Make room")
    val chosen = s.attic || s.atticPlace.isNotEmpty(); val lies = if (chosen) cloudName(s.atticPlace) else "cloud"; val short = if (chosen) cloudShort(s.atticPlace) else "cloud"
    run {
        val can = s.attic && s.atticMedia
        val on = can && s.clearAfter > 0
        Card {
            Toggle("Old videos and files leave this phone", if (can) "On their own, once they lie whole in your $lies. A tap brings one back." else "For this, your photos and files have to be in your $lies first.", on, can, R.drawable.ic_backup) { x ->
                set { it.copy(clearAfter = if (x) DAYS[0].first else 0) }
                if (x) tidy(a)
            }
            if (on) {
                val at = DAYS.indexOfFirst { it.first == s.clearAfter }.coerceAtLeast(0)
                val pick = { i: Int -> set { it.copy(clearAfter = DAYS[i].first) }; tidy(a) }
                // Side by side very large letters would leave only the numbers, and nobody could tell of what.
                if ((LocalLetters.current ?: LocalDensity.current.fontScale) > 1.5f) DAYS.forEachIndexed { i, d -> Choice(d.second, on = i == at) { pick(i) } }
                else Segment(DAYS.map { it.second }, at, Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp)) { pick(it) }
                Line()
                Toggle("Photos, too", "They stay as small pictures in the chat until you tap them.", s.clearPhotos, icon = R.drawable.ic_image) { x -> set { it.copy(clearPhotos = x) }; if (x) tidy(a) }
            }
            Line()
            if (can) Item("Free up now", "Shows what lies whole in your $short and can leave this phone", R.drawable.ic_delete, enabled = files > 0) { now = true }
            else Item("Keep a copy in your $lies", "Encrypted, in a folder of your own", R.drawable.ic_add) { nav.go(Page.Backup) }
        }
        Say("Right before a file leaves, your $short is asked for it: it has to be there, whole and unchanged. Starred messages and voice messages stay here.", Type.bodySmall, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
    }
    Card {
        Item("By chat", "Which chats take the most room", R.drawable.ic_chat_bubble, enabled = files > 0) { look = StoreLook.Chats }; Line()
        Item("Large files", "5 MB or more", R.drawable.ic_description, enabled = files > 0) { look = StoreLook.Files("Large files", null, BIG, 0) }; Line()
        Item("Forwarded often", "Sent on five times or more", R.drawable.ic_forward, enabled = files > 0) { look = StoreLook.Files("Forwarded often", null, 0, OFTEN) }
    }

    if (there != null) {
        Section("Your ${cloudName(s.atticPlace)}")
        Card {
            if (there.all != null && there.all!! > 0) Ribbon(listOf(Ui.dye.solid to there.bytes.coerceAtMost(there.used), Ui.c.text3 to (there.used - there.bytes).coerceAtLeast(0)), (there.all!! - there.used).coerceAtLeast(0))
            Item(if (there.files == 0) "Only the chats lie there" else "${plural(there.files, "photo or file", "photos and files")} of this app", "${size(c, there.bytes)}, encrypted", R.drawable.ic_backup); Line()
            Item(there.all?.let { "${size(c, (it - there.used).coerceAtLeast(0))} free of ${size(c, it)}" } ?: if (s.atticPlace.isEmpty()) "Google names no limit" else "How much is free is not said there", there.all?.let { lasts(it - there.used, pace) }, R.drawable.ic_storage); Line()
            if (there.over > 0) { Item("${plural(there.over, "photo or file", "photos and files")} in your Google Drive", "${size(c, there.overBytes)}, since your ${cloudName(s.atticPlace)} had no room", R.drawable.ic_backup); Line() }
            Item("What goes there", if (!s.atticMedia) "Only the chats" else if (s.atticKeep == Keep.MINE) "Photos and files you sent, and your notes" else "All photos and files", R.drawable.ic_upload, enabled = s.atticMedia) { what = true }
        }
    }

    look?.let { l -> StorageSheet(s, l, { look = it }) { look = null } }
    if (now) FreeNow { now = false }
    if (what) Sheet({ what = false }) {
        Say("What goes into your ${cloudShort(s.atticPlace)}", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        fun keep(k: Int) { what = false; if (s.atticKeep != k) { set { it.copy(atticKeep = k) }; copyNow(a) } }
        Choice("All photos and files", "Everything comes back on a new phone.", s.atticKeep == Keep.ALL) { keep(Keep.ALL) }
        Choice("Only what I sent", "And your notes. What others sent you leaves ${if (s.atticPlace.isEmpty()) "the Drive" else "it"} and stays on this phone. If you lose this phone, only the other phones of the chats have it.", s.atticKeep == Keep.MINE) { keep(Keep.MINE) }
        Say(if (s.atticPlace.isEmpty()) "What is no longer on this phone stays in the Drive in any case. More room at Google: empty the bin of your Drive, it counts as well." else "What is no longer on this phone stays there in any case. For more room, empty the bin there, if it has one: it may count as well.", Type.bodySmall, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), Ui.c.text2)
    }
}

private val DAYS = listOf(30 to "30 days", 90 to "90 days", 180 to "180 days")

/** How long the room lasts when it goes on as in the last months. */
internal fun lasts(room: Long, pace: Long?): String {
    if (pace == null) return "It is too early to say how long that lasts."
    val days = if (pace <= 0) Long.MAX_VALUE else room.coerceAtLeast(0) / pace
    return when {
        days > 3650 -> "At your pace that lasts for more than ten years."
        days >= 730 -> "At your pace that lasts for about ${days / 365} years."
        days >= 60 -> "At your pace that lasts for about ${days / 30} months."
        days >= 2 -> "At your pace that lasts for about $days days."
        else -> "At your pace it is full in a day or two."
    }
}

/** Why nothing can leave this phone now. */
internal fun noCopy(why: String, place: String = ""): String = when (why) {
    Attic.BUSY -> "A copy is being made right now. Try again when it is done."
    Attic.MOVED -> "Another phone of yours keeps the copy now. Nothing leaves this one."
    Attic.CODE -> "Your copy needs a new code first. You find it under Backup and recovery."
    Attic.OLD -> "The copy in your ${cloudName(place)} is not complete yet. Let it finish first."
    else -> "There is no copy in your ${cloudName(place)} yet."
}

/** What was just chosen begins at once, and goes on when the page is closed. Quiet when nothing had to go; what goes wrong is tried again with the next copy. */
private fun tidy(a: Acts) {
    a.graph.scope.launch { val r = a.graph.attics.clear(a.engine); if (r.files > 0) a.graph.words.emit("${plural(r.files, "file")} left this phone: ${size(a.graph.app, r.bytes)} freed") }
}
private fun copyNow(a: Acts) { a.graph.scope.launch { try { a.graph.attics.now(a.engine) } catch (x: CancellationException) { throw x } catch (_: Exception) { /* the page of the copy says what is wrong */ } } }

/**
 * Colours side by side on one thread, each as long as its share; dashed for what is [free]. The rows below say it in words. [endless]: far more is
 * free than the thread is long. It runs on to the edge of the page and fades there, so nobody takes it for a length.
 */
@Composable
private fun Ribbon(parts: List<Pair<Color, Long>>, free: Long = 0, endless: Boolean = false) {
    val c = Ui.c
    Canvas(Modifier.fillMaxWidth().padding(horizontal = 24.dp).height(40.dp).clearAndSetSemantics {}) {
        val y = size.height * 0.6f; val w = 7.dp.toPx(); val own = parts.filter { it.second > 0 }
        val all = (own.sumOf { it.second } + free).coerceAtLeast(1).toFloat()
        if (own.isEmpty()) { thread(Offset(0f, y), Offset(size.width, y), c.lineStrong, 2.dp.toPx(), effect = future()); return@Canvas }
        val gap = w * 1.6f // the round ends of two threads touch and do not cover each other
        val least = w * 1.2f; val wide = size.width - gap * (own.size - 1) - if (free > 0) gap else 0f
        var x = w / 2
        own.forEachIndexed { i, (color, n) ->
            val last = i == own.lastIndex && free == 0L
            val to = if (last) size.width - w / 2 else (x + maxOf(least, wide * n / all)).coerceAtMost(size.width - w / 2)
            thread(Offset(x, y), Offset(maxOf(x, to), y), color, w); x = to + gap
        }
        if (endless) { val edge = size.width + 24.dp.toPx(); drawLine(Brush.horizontalGradient(listOf(c.lineStrong, c.lineStrong.copy(alpha = 0f)), edge - 56.dp.toPx(), edge), Offset(x, y), Offset(edge, y), 2.dp.toPx(), StrokeCap.Round, future()) }
        else if (free > 0 && x < size.width) thread(Offset(x, y), Offset(size.width, y), c.lineStrong, 2.dp.toPx(), effect = future())
    }
}

/** The room of this phone on one thread: what stays of this app's files, what goes now, [go] bytes of it, and what is free. */
@Composable
private fun PhoneRibbon(go: Long) {
    val a = LocalActs.current; val c = LocalContext.current
    val kinds by remember { a.dao.kindsFlow() }.collectAsStateWithLifecycle(null)
    val files = kinds?.sumOf { it.bytes } ?: return Spacer(Modifier.height(74.dp)) // for a moment; what stands below keeps its place
    val free = remember(files) { phoneFree(c) } ?: 0L
    val goes by androidx.compose.animation.core.animateFloatAsState(go.toFloat(), if (Ui.still) androidx.compose.animation.core.snap() else androidx.compose.animation.core.tween(300), label = "goes")
    val ink = Ui.c.ink; val rest = Ui.c.text3; val soft = Ui.c.lineStrong; val bg = Ui.c.surface; val stay = (files - go).coerceAtLeast(0)
    // On most phones far more is free than these files need: then its thread has no end here, and its number is said. Where little is left, it is as long as its share.
    Ribbon(listOf(rest to (files - goes.toLong()).coerceAtLeast(0), ink to goes.toLong()), minOf(free, files).coerceAtLeast(1), endless = free > files)
    FlowRow(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp).semantics(mergeDescendants = true) { }, Arrangement.spacedBy(18.dp)) {
        @Composable fun one(words: String, mark: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit) = Row(Modifier.heightIn(min = 26.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Canvas(Modifier.size(12.dp)) { mark() }; Say(words, Type.bodySmall) }
        one("Stays ${size(c, stay)}") { knot(center, rest, bg, 5.dp.toPx(), ring = 0f) }
        one(if (go > 0) "Goes ${size(c, go)}" else "Nothing goes") { knot(center, ink, bg, 5.dp.toPx(), open = go == 0L, ring = 1.8.dp.toPx()) }
        one("Free ${size(c, free)}") { thread(Offset(0f, center.y), Offset(size.width, center.y), soft, 2.dp.toPx(), effect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 4.dp.toPx()))) }
    }
}

/** What lies whole in the Drive and could go now; the person takes out of the list what stays. */
@Composable
private fun FreeNow(onClose: () -> Unit) = Sheet(onClose, own = true) {
    val a = LocalActs.current
    val c = LocalContext.current
    var photos by remember { mutableStateOf(false) }
    var all by remember { mutableStateOf<List<SpaceFile>?>(null) }
    var wrong by remember { mutableStateOf<String?>(null) }
    var stays by remember { mutableStateOf(emptySet<Long>()) }
    var busy by remember { mutableStateOf(false) }
    var again by remember { mutableStateOf(0) }
    val set by a.engine.settings.collectAsStateWithLifecycle(); val place = set.atticPlace
    fun said(x: Exception) = if (x is Attic.NoCopy) noCopy(x.why, place) else explain(x)
    LaunchedEffect(photos, again) {
        all = null; wrong = null
        try { all = a.engine.space.ready(a.graph.attics.shelf, photos) } catch (x: CancellationException) { throw x } catch (x: Exception) { wrong = said(x) }
    }
    val names = titles()
    val list = all
    val go = list.orEmpty().filter { it.file.id !in stays }
    val why = wrong
    val most = list.orEmpty().maxOfOrNull { it.file.size } ?: 1L; val roomy = !lowScreen() && LocalDensity.current.fontScale <= 1.25f
    @Composable fun line() { if (why == null && !list.isNullOrEmpty()) PhoneRibbon(go.sumOf { it.file.size }) }
    if (roomy) { Say("Free up now", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp)); line() }
    LazyColumn(Modifier.weight(1f, false)) { // the words go up with the list: with very large letters they would leave no room for the button
        item("head") { Column {
            if (!roomy) { Say("Free up now", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp)); line() }
            Say("These lie whole in your ${cloudName(place)}. The messages stay, and a tap brings a file back. Hidden chats are left out.", Type.bodySmall, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
            Toggle("Photos, too", null, photos, enabled = !busy) { photos = it }
            if (why != null) Column(Modifier.padding(20.dp), Arrangement.spacedBy(12.dp)) { Say(why, Type.body, color = Ui.c.text2); Button("Try again", kind = Btn.TONAL) { again++ } }
            else if (list == null) Skeleton(4)
            else if (list.isEmpty()) Say("Nothing here can go: what is on this phone is not in your ${cloudShort(place)} yet, or it is still on its way.", Type.body, Modifier.padding(20.dp), Ui.c.text2)
        } }
        if (why == null) items(list.orEmpty(), { it.file.id }) { x ->
            val on = x.file.id !in stays
            Column { Item(x.file.name.ifBlank { kindWord(x.file.kind) }, listOfNotNull(size(c, x.file.size), day(x.at), names[x.chat]).joinToString(" · "), modifier = Modifier.semantics { selected = on }, enabled = !busy,
                end = { Glyph(if (on) R.drawable.ic_check_circle else R.drawable.ic_remove, tint = if (on) Ui.c.ink else Ui.c.text3, label = if (on) "Goes" else "Stays") }) { stays = if (on) stays + x.file.id else stays - x.file.id }
                Dyed(x.chat) { Measured(x.file.size / most.toFloat(), Modifier.padding(start = 20.dp, end = 20.dp, bottom = 4.dp), ink = if (on) Ui.dye.solid else Ui.c.text3, tied = on) } }
        }
    }
    if (why == null) Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
        Button(if (go.isEmpty()) "Nothing chosen" else "Take ${plural(go.size, "file")} off: ${size(c, go.sumOf { it.file.size })}", Modifier.fillMaxWidth(), enabled = go.isNotEmpty(), busy = busy) {
            busy = true
            a.run {
                try {
                    val r = engine.space.clear(graph.attics.shelf, go.map { it.file.id })
                    onClose(); say(listOfNotNull("${size(c, r.bytes)} freed", if (r.kept.isEmpty()) null else "${plural(r.kept.size, "file")} stayed, because the copy could not be confirmed").joinToString(". "))
                } catch (x: IOException) { wrong = said(x) } finally { busy = false }
            }
        }
    }
}

/** What the storage sheet shows. */
private sealed interface StoreLook {
    data object Chats : StoreLook
    data class Files(val title: String, val chat: String?, val least: Long, val forwards: Int) : StoreLook
}

private const val BIG = 5L * 1024 * 1024
private const val OFTEN = 5
private const val ONLY_HERE = "Nobody else has these files yet, so they stay on this phone."

/** Room left for the app's files, as Android counts it; null when it cannot tell. */
internal fun phoneFree(c: android.content.Context): Long? = runCatching { android.os.StatFs(c.filesDir.path).availableBytes }.getOrNull()

/** Chats by the room they take, or files to choose and take off this phone. */
@Composable
private fun StorageSheet(s: Settings, l: StoreLook, go: (StoreLook) -> Unit, onClose: () -> Unit) = Sheet(onClose, own = true) {
    val a = LocalActs.current
    val c = LocalContext.current
    when (l) {
        StoreLook.Chats -> {
            val all by remember { a.dao.sizesFlow(false) }.collectAsStateWithLifecycle(null)
            val names = titles()
            Say("By chat", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            Say("Hidden chats are left out.", Type.caption, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
            val list = all
            if (list == null) Skeleton(4) else if (list.isEmpty()) Say("No files on this phone.", Type.body, Modifier.padding(20.dp), Ui.c.text2)
            else LazyColumn(Modifier.weight(1f, false)) {
                items(list, { it.chat }) { x -> Column { Item(names[x.chat] ?: "Chat", "${size(c, x.bytes)} · ${plural(x.count, "file")}", end = { Glyph(R.drawable.ic_chevron_right, tint = Ui.c.text3) }) { go(StoreLook.Files(names[x.chat] ?: "Chat", x.chat, 0, 0)) }
                    Dyed(x.chat) { Measured(x.bytes / list.maxOf { it.bytes }.coerceAtLeast(1).toFloat(), Modifier.padding(start = 20.dp, end = 20.dp, bottom = 4.dp)) } } }
            }
        }
        is StoreLook.Files -> {
            val all by remember(l) { a.dao.heavyFlow(l.chat, l.least, l.forwards) }.collectAsStateWithLifecycle(null)
            var picked by remember(l) { mutableStateOf(emptySet<Long>()) }
            var ask by remember { mutableStateOf(false) }
            var only by remember { mutableStateOf<List<FileRow>>(emptyList()) }
            val list = all
            val chosen = list.orEmpty().filter { it.file.id in picked }
            Say(l.title, Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            if (l.chat == null) Say("Hidden chats are left out.", Type.caption, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
            val most = list.orEmpty().maxOfOrNull { it.file.size } ?: 1L
            if (!list.isNullOrEmpty() && !lowScreen() && LocalDensity.current.fontScale <= 1.25f) PhoneRibbon(chosen.sumOf { it.file.size })
            if (list == null) Skeleton(4) else if (list.isEmpty()) Say("Nothing here.", Type.body, Modifier.padding(20.dp), Ui.c.text2)
            else LazyColumn(Modifier.weight(1f, false)) {
                items(list, { it.file.id }) { x ->
                    val on = x.file.id in picked
                    Column { Item(x.file.name.ifBlank { kindWord(x.file.kind) }, "${size(c, x.file.size)} · ${day(x.at)}", modifier = Modifier.semantics { selected = on }, end = { if (on) Glyph(R.drawable.ic_check_circle, tint = Ui.c.ink, label = "Chosen") }) {
                        picked = if (on) picked - x.file.id else picked + x.file.id
                    }
                        Dyed(x.chat) { Measured(x.file.size / most.toFloat(), Modifier.padding(start = 20.dp, end = 20.dp, bottom = 4.dp), ink = if (on) Ui.c.ink else Ui.dye.solid) } }
                }
            }
            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                Button(if (chosen.isEmpty()) "Choose files" else "Take ${plural(chosen.size, "file")} off this phone", Modifier.fillMaxWidth(), enabled = chosen.isNotEmpty()) { ask = true }
            }
            val free = "${size(c, chosen.sumOf { it.file.size })} becomes free. The messages stay."
            if (ask) Ask("Take ${plural(chosen.size, "file")} off this phone?", if (s.attic) "$free What lies whole in your ${cloudName(s.atticPlace)} comes back with a tap." else "$free ${ELSEWHERE.replaceFirstChar(Char::uppercase)}", "Take off", onNo = { ask = false }) {
                ask = false
                val files = chosen.map { it.file }
                picked = emptySet()
                a.run {
                    if (!s.attic) { val gone = engine.media.free(files); say(if (gone == 0L) ONLY_HERE else "${size(c, gone)} freed"); return@run }
                    // First only what lies in the Drive for certain. The rest needs a second word of the person: nothing would bring it back for sure.
                    val r = try { engine.space.clear(graph.attics.shelf, files.map { it.id }) } catch (_: IOException) { Space.Freed(0, 0, files.map { it.id }) }
                    if (r.files > 0) say("${size(c, r.bytes)} freed")
                    only = files.filter { it.id in r.kept }
                }
            }
            if (only.isNotEmpty()) Ask("${plural(only.size, "file")} could not be confirmed in your ${cloudShort(s.atticPlace)}", "$ELSEWHERE Take ${if (only.size == 1) "it" else "them"} off all the same?", "Take off all the same", no = "Keep", onNo = { only = emptyList() }) {
                val files = only; only = emptyList()
                a.run { val gone = engine.media.free(files); say(if (gone == 0L) ONLY_HERE else "${size(c, gone)} freed") }
            }
        }
    }
}
private const val ELSEWHERE = "Only another phone of the chat can give a file back, while it still has it."

private fun kindWord(k: Int) = when (k) { FileKind.IMAGE -> "Photo"; FileKind.VIDEO -> "Video"; FileKind.VOICE -> "Voice message"; FileKind.AUDIO -> "Sound"; FileKind.STICKER -> "Sticker"; else -> "File" }
