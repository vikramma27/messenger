package app.relay.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.Recording
import app.relay.core.RecordingState
import app.relay.record.Mp4
import app.relay.record.roomWords
import app.relay.work.ShareProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.nio.channels.Channels

/** With the whole year: "December 26" would be a day. */
private fun month(at: Long) = java.text.SimpleDateFormat("LLLL yyyy", java.util.Locale.getDefault()).format(java.util.Date(at))

/** What a recording is called: the person's own name for it, else who it was. */
internal val Recording.shown get() = name.ifEmpty { title }
/** Every ordinary file outside is called after its time only, as the sealed one is. */
internal fun Recording.outside() = "Call " + file.removeSuffix(app.relay.record.SEALED) + if (video) ".mp4" else ".m4a"
internal val Recording.mime get() = if (video) "video/mp4" else "audio/mp4"
/** The recording as an ordinary file, unsealed while it is read; nothing readable is left on this phone by it. */
internal fun Acts.plain(r: Recording): InputStream = Channels.newInputStream(Mp4(graph.tape.open(r) ?: throw java.io.IOException("shut")))
internal const val PLAIN = "An ordinary file is not locked: everybody who has it, or this phone, can open it."

/** Saves recordings as ordinary files where the person chooses. */
@Composable
internal fun rememberReelSaver(): (List<Recording>) -> Unit {
    val a = LocalActs.current; val c = LocalContext.current
    var all by remember { mutableStateOf(emptyList<Recording>()) }
    suspend fun save(to: List<Pair<Recording, Uri?>>) {
        var n = 0
        for ((r, u) in to) if (u != null) withContext(Dispatchers.IO) { try { (c.contentResolver.openOutputStream(u, "w") ?: throw java.io.IOException()).use { o -> a.plain(r).use { it.copyTo(o, 1 shl 16) } }; n++ } catch (x: Exception) { runCatching { DocumentsContract.deleteDocument(c.contentResolver, u) }; if (x is kotlinx.coroutines.CancellationException) throw x } }
        a.say(savedWords(n, to.size))
    }
    val one = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { u -> a.graph.lock.returned(u != null); if (u != null) all.firstOrNull()?.let { r -> a.run { save(listOf(r to u)) } } }
    val many = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { t ->
        a.graph.lock.returned(t != null); val list = all
        if (t != null) a.run { val folder = DocumentsContract.buildDocumentUriUsingTree(t, DocumentsContract.getTreeDocumentId(t)); save(list.map { r -> r to withContext(Dispatchers.IO) { runCatching { DocumentsContract.createDocument(c.contentResolver, folder, r.mime, r.outside()) }.getOrNull() } }) }
    }
    fun away(go: () -> Unit) { a.graph.lock.trip(); try { go() } catch (_: android.content.ActivityNotFoundException) { a.graph.lock.stayed(); a.say("This phone has no app to choose a place for files.") } }
    return { list -> all = list; if (list.size == 1) away { one.launch(list[0].outside()) } else if (list.isNotEmpty()) away { many.launch(null) } }
}

internal fun Acts.share(c: Context, list: List<Recording>) = ShareProvider.send(c, list.map { r -> Triple(r.outside(), r.mime, { plain(r) }) })

/** Brings recordings of an earlier installation back: the folder is chosen once, and where the recovery key is not here, it is typed. */
@Composable
internal fun rememberFinder(): () -> Unit {
    val a = LocalActs.current; val c = LocalContext.current; val name = androidx.compose.ui.res.stringResource(R.string.app_name)
    var ask by rememberSaveable { mutableStateOf("") }; var typed by remember { mutableStateOf("") }; var bad by remember { mutableStateOf(false) }
    suspend fun look(folder: String, key: String?) {
        val f = a.graph.tape.find(folder, key)
        if (f.shut > 0 && f.new == 0) { ask = folder; bad = key != null } else ask = ""
        if (f.new > 0) a.say(plural(f.new, "recording") + " found" + if (f.shut > 0) ". ${f.shut} more cannot be opened with this recovery key." else "") else if (f.shut == 0) a.say("There are no more recordings in this folder.")
    }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { u ->
        a.graph.lock.returned(u != null)
        if (u != null) a.run { runCatching { c.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }; engine.save { it.copy(recordFolder = u.toString()) }; look(u.toString(), null) }
    }
    if (ask.isNotEmpty()) Sheet({ ask = "" }) {
        Column(Modifier.padding(horizontal = 20.dp).imePadding(), Arrangement.spacedBy(14.dp)) {
            Say("The recovery key of these recordings", Type.title, Modifier.semantics { heading() })
            Say("They were made with another installation. Type the recovery key you wrote down there: 30 letters and digits.", color = Ui.c.text2)
            Field(typed, { typed = it; bad = false }, "Recovery key", bad = bad, note = if (bad) "This key does not open them." else null, single = false, lines = 3, keyboard = KeyboardOptions(KeyboardCapitalization.Characters, autoCorrectEnabled = false))
            Button("Open them", enabled = a.engine.account.tidy(typed) != null) { val f = ask; a.run { look(f, a.engine.account.tidy(typed)) } }
        }
    }
    val start = remember { Uri.parse("content://com.android.externalstorage.documents/document/" + Uri.encode("primary:Documents/$name")) }
    return { a.run { if (graph.tape.find("").new > 0) say("Recordings found") else { graph.lock.trip(); try { folder.launch(start) } catch (_: android.content.ActivityNotFoundException) { graph.lock.stayed(); say("This phone has no app to choose a folder.") } } } }
}

/** The recorded calls, each wound on its bobbin; [chat]: only those of one person or group. */
@Composable
fun ReelsPage(chat: String?) {
    val a = LocalActs.current; val nav = LocalNav.current; val c = LocalContext.current
    val all by remember(chat) { a.dao.recordingsFlow(chat) }.collectAsStateWithLifecycle(null)
    val running by a.graph.tape.now.collectAsStateWithLifecycle()
    val keyed by produceState(true) { value = a.engine.account.recoveryKey() != null }
    val who by produceState("", chat) { if (chat != null) value = a.engine.tx { chat(chat)?.title?.ifEmpty { null } ?: contact(chat)?.shown }.orEmpty() }
    var people by rememberSaveable { mutableStateOf(false) }; var starred by rememberSaveable { mutableStateOf(false) }
    var words by rememberSaveable { mutableStateOf<String?>(null) }
    var picked by remember { mutableStateOf(emptySet<String>()) }; var kill by remember { mutableStateOf(false) }; var out by remember { mutableStateOf<(() -> Unit)?>(null) }
    val save = rememberReelSaver(); val find = rememberFinder()
    val done = all?.filter { it.state != RecordingState.RUNNING }
    val list = done?.filter { r -> (!starred || r.star) && words.orEmpty().trim().let { q -> q.isEmpty() || listOf(r.shown, r.title, r.note).any { it.contains(q, true) } } }
    val chosen = done.orEmpty().filter { it.id in picked }
    BackHandler(picked.isNotEmpty()) { picked = emptySet() }
    BackHandler(words != null && picked.isEmpty()) { words = null }
    val still = Ui.still; val drawn = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(list != null) { if (list != null && drawn.value < 1f) drawn.animateTo(1f, tween(700, 0, LinearEasing)) }
    val free by produceState(-1L, all?.size) { value = withContext(Dispatchers.IO) { a.graph.tape.free() } }
    val sum = done.orEmpty().let { x -> if (x.isEmpty()) null else "${plural(x.size, "recording")}, ${size(c, x.sumOf { it.bytes })}" }
    PlaceStage(if (picked.isEmpty()) "Recordings" else "${picked.size} chosen", if (chat != null) dyeOf(chat) else Ui.c.dyes[2], if (chat != null) Figure.Mark(chat) else Figure.Icon(R.drawable.ic_record), onBack = { if (picked.isNotEmpty()) picked = emptySet() else nav.back() }, note = listOfNotNull(who.ifEmpty { null }, sum).joinToString(" \u00b7 "), woven = true, actions = {
        if (picked.isNotEmpty()) {
            IconBtn(R.drawable.ic_delete, "Delete", tint = Ui.c.text) { kill = true }
            val on = !chosen.all { it.star }
            Menu(listOf(MenuItem(if (on) "Star" else "Take the star away", R.drawable.ic_star) { val ids = picked; picked = emptySet(); a.run { ids.forEach { id -> graph.tape.change(id) { it.copy(star = on) } } } }, MenuItem("Share", R.drawable.ic_share) { val x = chosen; out = { a.share(c, x) } }, MenuItem("Save as ordinary ${if (picked.size == 1) "file" else "files"}", R.drawable.ic_save) { val x = chosen; out = { save(x) } }), tint = Ui.c.text)
        } else {
            if (!done.isNullOrEmpty()) IconBtn(R.drawable.ic_search, "Search recordings", tint = Ui.c.text) { words = if (words == null) "" else null }
            Menu(listOf(MenuItem("Choices for recording", R.drawable.ic_settings) { nav.go(Page.Settings("recording")) }, MenuItem("Find older recordings", R.drawable.ic_folder) { find() }), tint = Ui.c.text)
        }
    }) {
        LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(top = HEM_ROOM, bottom = 40.dp)) {
            if (words != null) item("find") { Field(words.orEmpty(), { words = it }, "", Modifier.padding(horizontal = 16.dp, vertical = 4.dp), hint = "A name or a note") }
            if (!done.isNullOrEmpty()) {
                if (!keyed) item("key") { Nudge(R.drawable.ic_key, "Only this installation can open them", "Without a recovery key they are lost when the app is removed. Make one under Backup.") { nav.go(Page.Backup) } }
                item("chips") { Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), Arrangement.spacedBy(8.dp)) { Chip("By month", !people) { people = false }; if (chat == null) Chip("By person", people) { people = true }; Chip("With a star", starred) { starred = !starred } } }
            }
            when {
                done == null || list == null -> item("wait") { Skeleton(4) }
                done.isEmpty() -> item("none") { Empty(if (running != null) "Recording now" else "No recordings yet", "A call you record is kept here, wound up on its own bobbin. Only this phone has it.", Modifier.heightIn(max = placeHigh(560.dp)), action = "Choose what to record", second = "Find older recordings", onSecond = { find() }, scene = Bare.SPOOL) { nav.go(Page.Settings("recording")) } }
                list.isEmpty() -> item("nothing") { Empty(if (starred && words.isNullOrBlank()) "No stars yet" else "Nothing found", if (starred && words.isNullOrBlank()) "A recording with a star stays, whatever is cleared after 30 or 90 days." else "Names and notes were searched.", Modifier.heightIn(max = placeHigh(460.dp)), scene = Bare.LENS) }
                else -> {
                    val groups = if (people && chat == null) list.groupBy { it.title }.toSortedMap(String.CASE_INSENSITIVE_ORDER).toList() else list.groupBy { month(it.startedAt) }.toList()
                    var before = 0
                    groups.forEach { (head, rows) ->
                        item("head/$head") { Section(head) }
                        val base = before; before += rows.size
                        itemsIndexed(rows, { _, r -> r.id }) { i, r ->
                            ReelLine(r, r.id in picked, { (drawn.value * 1.7f - minOf(base + i, 7) * 0.1f).coerceIn(0f, 1f) }, { picked = if (r.id in picked) picked - r.id else picked + r.id }) {
                                if (picked.isNotEmpty()) picked = if (r.id in picked) picked - r.id else picked + r.id else nav.go(Page.Recorded(r.id))
                            }
                        }
                    }
                    if (chat == null && free >= 0) item("room") { Say(roomWords(free, done, a.engine.now()), Type.bodySmall, Modifier.padding(horizontal = 20.dp, vertical = 16.dp), Ui.c.text2) }
                }
            }
        }
    }
    if (kill) Ask("Delete ${if (chosen.size == 1) "this recording" else "${chosen.size} recordings"}?", "The files are deleted from this phone. There is no other copy.", "Delete", onNo = { kill = false }) { kill = false; val x = chosen; picked = emptySet(); a.run { x.forEach { graph.tape.delete(it) } } }
    out?.let { go -> Ask("Leave the encryption?", PLAIN, "Go on", danger = false, onNo = { out = null }) { out = null; picked = emptySet(); go() } }
}

@Composable
private fun ReelLine(r: Recording, picked: Boolean, come: () -> Float, onLong: () -> Unit, onOpen: () -> Unit) = Column(
    Modifier.fillMaxWidth().background(if (picked) Ui.c.surface2 else Color.Transparent).combinedClickable(onClickLabel = "Open", onLongClickLabel = "Choose", onLongClick = onLong, onClick = onOpen).semantics { selected = picked }.padding(horizontal = 20.dp, vertical = 12.dp), Arrangement.spacedBy(8.dp),
) {
    val c = LocalContext.current; val big = LocalDensity.current.fontScale > 1.3f
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Row(Modifier.weight(1f), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Say(r.shown, Type.titleSmall, Modifier.weight(1f, false), Ui.c.text, if (big) 2 else 1)
            if (r.star) Glyph(R.drawable.ic_star_fill, size = 16.dp, tint = Ui.c.warn, label = "Starred")
        }
        if (!big) Say(moment(c, r.startedAt), Type.caption, color = Ui.c.text2, lines = 1)
    }
    val gone = r.state == RecordingState.GONE
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        BobbinPicture(r.wave, if (gone) Ui.c.text3 else dyeOf(r.chat).solid, spanOf(r.millis), Modifier.width(maxWidth * (0.34f + 0.66f * spanOf(r.millis))).height(44.dp), come)
    }
    val words = listOfNotNull(if (gone) "The file is gone" else null, if (big) moment(c, r.startedAt) else null, length(r.millis), if (r.video) "Video" else null, size(c, r.bytes), r.title.takeIf { r.name.isNotEmpty() }).joinToString(" \u00b7 ")
    Say(words, Type.bodySmall, color = if (gone) Ui.c.danger else Ui.c.text2, lines = 2)
    if (r.note.isNotEmpty()) Say(r.note, Type.bodySmall, color = Ui.c.text2, lines = 2)
}
