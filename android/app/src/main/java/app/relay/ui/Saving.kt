package app.relay.ui

import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.relay.R
import app.relay.work.ShareProvider
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The folder of this app among the person's downloads. It needs no permission from Android 10 on, and no window of Android at all. */
internal object Downloads {
    val there get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    /** A new empty file, pending until [whole] has written it; if the name is taken, Android puts a number behind it. */
    @RequiresApi(Build.VERSION_CODES.Q)
    fun make(c: Context, name: String, mime: String): Uri = c.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        put(MediaStore.MediaColumns.MIME_TYPE, kind(name, mime))
        put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/${c.getString(R.string.app_name)}")
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }) ?: throw IOException("no place")
}

private const val SOME_FILE = "application/octet-stream"

/** What a file is: the ending of its name says it where Android knows the ending; else it stays the type it came with. Never none, and never "any". */
private fun kind(name: String, came: String) = MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
    ?: ShareProvider.usual(came).takeIf { '/' in it && '*' !in it } ?: SOME_FILE

/** Android's window for one new file, which is told what the file is: its downloads go by that when the file is opened, and not by the name. */
private class NewFile(private val mime: () -> String) : ActivityResultContract<String, Uri?>() {
    override fun createIntent(context: Context, input: String): Intent = CreateDocument(kind(input, mime())).createIntent(context, input)
    override fun parseResult(resultCode: Int, intent: Intent?): Uri? = CreateDocument(SOME_FILE).parseResult(resultCode, intent)
}

/**
 * Writes one new file. Everything that is saved goes through here: a file that does not become whole is removed again, never left cut. One in the
 * downloads is pending until its last byte: other apps do not see it, and if the app is ended in the middle, Android clears it away by itself.
 */
internal suspend fun <T> whole(c: Context, u: Uri, write: suspend (OutputStream) -> T): T = try {
    withContext(Dispatchers.IO) {
        val x = (c.contentResolver.openOutputStream(u, "w") ?: throw IOException("no file")).use { write(it) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && u.authority == MediaStore.AUTHORITY && c.contentResolver.update(u, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) == 0) throw IOException("the file is gone")
        x
    }
} catch (x: Throwable) { withContext(NonCancellable + Dispatchers.IO) { unmake(c, u) }; throw x }

/** Removes a file that was begun, wherever that was. */
internal fun unmake(c: Context, u: Uri) {
    runCatching { when { u.scheme == "file" -> File(u.path!!).delete(); u.authority == MediaStore.AUTHORITY -> c.contentResolver.delete(u, null, null); else -> DocumentsContract.deleteDocument(c.contentResolver, u) } }
}

internal const val NO_PLACE = "This phone has no app to choose a place for files."

/**
 * Asks where a copy is to go. Another place than the downloads is shown by Android, because only Android can hand over a folder of another app. [what]: the
 * name of the file, or how many there are, on a tag; from its knot a thread leads to either place. The way that is taken becomes whole, the other comes loose.
 */
@Composable
internal fun WhereTo(onClose: () -> Unit, onOther: () -> Unit, what: String = "", onDownloads: () -> Unit) {
    val brand = stringResource(R.string.app_name)
    val scope = rememberCoroutineScope(); val still = Ui.still
    var way by remember { mutableIntStateOf(-1) }
    // It begins at once; the sheet stays for the moment in which the way is seen.
    fun take(i: Int, go: () -> Unit) { if (way >= 0) return; way = i; if (still) { onClose(); go() } else { go(); scope.launch { delay(240); onClose() } } }
    Sheet(onClose) {
        Say("Where should it be saved?", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp).semantics { heading() })
        if (what.isNotEmpty()) FileTag(what)
        Way(0, way, "In Downloads", "On this phone, in the folder $brand.", R.drawable.ic_download) { take(0, onDownloads) }
        Way(1, way, "Another place", "A folder or an app you choose. Android shows its own window for that.", R.drawable.ic_folder) { take(1, onOther) }
    }
}

/** The two threads run down this far from the edge, a little beside each other. */
private val TRUNK = 38.dp
private val ASIDE = 2.6.dp

/** What is saved, on a tag of paper. */
@Composable
private fun FileTag(what: String) {
    val c = Ui.c; val dye = Ui.dye.solid
    Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp).drawBehind {
        val cut = 10.dp.toPx(); val r = 9.dp.toPx(); val w = size.width; val h = size.height
        val p = Path().apply { moveTo(cut, 0f); lineTo(w - r, 0f); quadraticTo(w, 0f, w, r); lineTo(w, h - r); quadraticTo(w, h, w - r, h); lineTo(cut, h); lineTo(0f, h - cut); lineTo(0f, cut); close() }
        drawPath(p, c.surface2); drawPath(p, c.lineStrong, style = Stroke(1.2.dp.toPx()))
        val at = Offset((TRUNK - 20.dp).toPx(), h / 2)
        for (k in listOf(-1, 1)) drawPath(Path().apply { moveTo(at.x, at.y); quadraticTo(at.x + k * ASIDE.toPx(), at.y + 8.dp.toPx(), at.x + k * ASIDE.toPx(), h + 1.dp.toPx()) }, dye, style = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round))
        knot(at, dye, c.surface2, 5.5.dp.toPx(), ring = 1.5.dp.toPx())
    }.heightIn(min = 48.dp).padding(start = 36.dp, end = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) { Ended(what, Type.titleSmall) }
}

/** A name in at most two lines. Of one that is too long the middle is left out, so that its ending is always seen. */
@Composable
private fun Ended(name: String, style: TextStyle) = BoxWithConstraints {
    val by = rememberTextMeasurer(24); val here = LocalDensity.current; val letters = LocalLetters.current ?: here.fontScale; val wide = constraints.maxWidth - 2
    val shown = remember(name, wide, letters, here) {
        fun fits(t: String) = !by.measure(t, style.forText(t), maxLines = 2, constraints = Constraints(maxWidth = wide.coerceAtLeast(1)), density = Density(here.density, letters)).hasVisualOverflow
        if (fits(name)) name else {
            val end = name.takeLast(minOf(14, name.length / 2)); var low = 0; var high = name.length - end.length
            while (low < high) { val m = (low + high + 1) / 2; if (fits(name.take(m) + "…" + end)) low = m else high = m - 1 }
            name.take(low).trimEnd() + "…" + end
        }
    }
    Say(shown, style, Modifier.semantics { contentDescription = name }, Ui.c.text, 2)
}

/** One place to save at, at the end of its thread: [i] is its number, [taken] the way that was chosen, -1 before. */
@Composable
private fun Way(i: Int, taken: Int, title: String, note: String, icon: Int, onClick: () -> Unit) {
    val c = Ui.c; val dye = Ui.dye.solid
    val loose by animateFloatAsState(if (taken >= 0 && taken != i) 1f else 0f, if (Ui.still) snap() else tween(200), label = "loose")
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).drawBehind {
        val y = size.height / 2; val r = 18.dp.toPx(); val tip = 70.dp.toPx()
        fun trunk(k: Int) = TRUNK.toPx() + if (k == 0) ASIDE.toPx() else -ASIDE.toPx()
        fun look(k: Int) = Stroke((if (taken == k) 3.6f else 2.4f).dp.toPx(), cap = StrokeCap.Round, pathEffect = if (taken == k) null else future())
        val x = trunk(i)
        if (i == 0) drawPath(Path().apply { moveTo(trunk(1), 0f); lineTo(trunk(1), size.height) }, if (taken == 0) c.lineStrong else dye, style = look(1)) // the other one passes by
        val end = Offset(tip - 8.dp.toPx() * loose, y + 16.dp.toPx() * loose)
        drawPath(Path().apply { moveTo(x, 0f); lineTo(x, y - r); cubicTo(x, y - r * 0.3f, x + r * 0.4f, y + 12.dp.toPx() * loose, end.x, end.y) }, androidx.compose.ui.graphics.lerp(dye, c.lineStrong, loose), style = look(i))
        if (loose == 0f) knot(end, dye, c.surface, 5.dp.toPx(), taken != i, 2.dp.toPx())
    }.heightIn(min = 72.dp).padding(start = 84.dp, end = 20.dp, top = 10.dp, bottom = 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Glyph(icon, size = 24.dp, tint = c.text)
        Column(Modifier.weight(1f)) { Say(title, Type.titleSmall, color = c.text); Say(note, Type.bodySmall, color = c.text2) }
    }
}

/**
 * One new file at a place of the person's choice. [mime] is asked when it is made, for a name whose ending says nothing.
 * [onPlace] gets its address, and whether it lies in the downloads. [trip]: the lock does not
 * come between while Android's window is open; [away] and [back] frame that time. [asked]: the name of the file while the question stands.
 */
@Composable
internal fun rememberPlace(mime: () -> String = { SOME_FILE }, trip: Boolean = true, away: () -> Unit = {}, back: () -> Unit = {}, asked: MutableState<String?> = rememberSaveable { mutableStateOf(null) }, onPlace: (Uri, Boolean) -> Unit): (String) -> Unit {
    val a = LocalActs.current
    val c = LocalContext.current
    val other = rememberLauncherForActivityResult(NewFile(mime)) { u -> back(); if (trip) a.graph.lock.returned(u != null); if (u != null) onPlace(u, false) }
    fun elsewhere(name: String) {
        away(); if (trip) a.graph.lock.trip()
        try { other.launch(name) } catch (_: ActivityNotFoundException) { back(); if (trip) a.graph.lock.stayed(); a.say(NO_PLACE) }
    }
    asked.value?.let { name ->
        WhereTo({ asked.value = null }, { elsewhere(name) }, name) { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) a.run { onPlace(withContext(Dispatchers.IO) { Downloads.make(c, name, mime()) }, true) } }
    }
    return { if (Downloads.there) asked.value = it else elsewhere(it) }
}

/** Says that it is saved. From the downloads it can be opened at once: the file [u], or the place itself if there are several or no app opens this one. */
internal fun Acts.saved(c: Context, text: String, u: Uri? = null) = say(text, "Open", stays = false) {
    run {
        val look = u?.let { withContext(Dispatchers.IO) { Intent(Intent.ACTION_VIEW).setDataAndType(it, c.contentResolver.getType(it)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).takeIf { i -> Takers.of(c, i).isNotEmpty() } } }
        if (look != null) c.pass(look, "Open with")
        else try { c.startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: ActivityNotFoundException) { say("This phone has no app that shows the downloads.") }
    }
}

/** "Saved", and where it lies if it was not the person who chose the folder. */
internal fun placed(text: String, downloads: Boolean) = if (downloads) "$text in Downloads" else text

/** Writes each one, see [whole]. Returns how many are whole. */
internal suspend fun <T> saveAll(all: List<T>, create: suspend (T) -> Uri?, write: suspend (T, Uri) -> Unit): Int {
    var n = 0
    for (x in all) {
        val u = runCatching { create(x) }.getOrNull() ?: continue
        try { write(x, u); n++ } catch (e: Exception) { if (e is CancellationException) throw e }
    }
    return n
}

internal fun savedWords(n: Int, of: Int, downloads: Boolean = false) = when {
    n == of -> placed("Saved ${plural(n, "file")}", downloads)
    n == 0 -> "Nothing could be saved. The phone may be full, or the files are not on it."
    else -> "Saved $n of $of files. The others could not be written."
}

/** Saves readable copies where the person chooses. */
class Saver<T : Any>(private val go: (List<T>) -> Unit, private val asks: () -> Boolean) {
    /** The question where to stands on the page. */
    val asking get() = asks()
    fun save(all: List<T>) = go(all)
}

private const val LARGE = 100L shl 20

/**
 * One thing gets a file of its own at the chosen place, several go into a folder together. It belongs to a page that stays: the answer comes when a menu
 * is long gone. What is to be saved is remembered by its [key] and looked up again with [find]: the phone may be turned, or the app ended, meanwhile.
 */
@Composable
internal fun <T : Any> rememberCopies(key: (T) -> String, find: suspend (String) -> T?, name: (T) -> String, mime: (T) -> String, size: (T) -> Long, open: (T) -> InputStream): Saver<T> {
    val a = LocalActs.current
    val c = LocalContext.current
    var all by rememberSaveable { mutableStateOf(emptyArray<String>()) }
    val asked = rememberSaveable { mutableStateOf<String?>(null) }; var where by rememberSaveable { mutableStateOf(false) }
    var came by rememberSaveable { mutableStateOf("") } // the type of the one file, while the question stands
    /** How many became whole; what is not on this phone any more did not. */
    suspend fun put(keys: Array<String>, create: suspend (T) -> Uri?): Int {
        val list = keys.mapNotNull { find(it) }
        val slow = if (list.sumOf { size(it) } > LARGE) { a.say("Saving. A large file takes a while.", stays = true); a.note } else null
        try { return saveAll(list, { withContext(Dispatchers.IO) { create(it) } }) { x, u -> whole(c, u) { o -> open(x).use { it.copyTo(o, 1 shl 16) } } } } finally { if (slow != null && a.note === slow) a.clear() }
    }
    val one = rememberPlace({ came }, asked = asked) { u, down ->
        val keys = all
        a.run { if (put(keys) { u } == 0) { withContext(Dispatchers.IO) { unmake(c, u) }; say("It could not be saved.") } else if (down) saved(c, placed("Saved", true), u) else say("Saved") }
    }
    val many = rememberLauncherForActivityResult(OpenDocumentTree()) { t ->
        a.graph.lock.returned(t != null); val keys = all
        if (t != null) a.run {
            val folder = DocumentsContract.buildDocumentUriUsingTree(t, DocumentsContract.getTreeDocumentId(t))
            say(savedWords(put(keys) { DocumentsContract.createDocument(c.contentResolver, folder, kind(name(it), mime(it)), name(it)) }, keys.size))
        }
    }
    // Choosing where to is a trip out and back: neither the lock nor the closing of a hidden chat may come between.
    fun folder() { a.graph.lock.trip(); try { many.launch(null) } catch (_: ActivityNotFoundException) { a.graph.lock.stayed(); a.say(NO_PLACE) } }
    if (where) WhereTo({ where = false }, { folder() }, plural(all.size, "file")) {
        val keys = all
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) a.run { val n = put(keys) { Downloads.make(c, name(it), mime(it)) }; val words = savedWords(n, keys.size, true); if (n > 0) saved(c, words) else say(words) }
    }
    return remember { Saver({ all = Array(it.size) { i -> key(it[i]) }; if (it.size == 1) { came = mime(it[0]); one(name(it[0])) } else if (Downloads.there) where = true else folder() }, { asked.value != null || where }) }
}
