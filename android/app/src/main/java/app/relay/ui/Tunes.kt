package app.relay.ui

import android.Manifest.permission.WRITE_EXTERNAL_STORAGE
import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.relay.R
import app.relay.core.Trouble
import app.relay.graph
import app.relay.work.ShareProvider
import app.relay.work.Tone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.security.MessageDigest
import java.text.Collator
import kotlin.math.PI
import kotlin.math.sin

/** A sound of this phone: its name and its address. */
internal data class Tune(val title: String, val uri: String)

/** The sounds Android keeps for calls and notifications. */
internal object Tunes {
    /** Where the list comes from; a stand-in in the tests, where no phone has sounds. */
    @Volatile var source: (Context, Boolean) -> List<Tune> = ::read

    fun read(c: Context, ring: Boolean): List<Tune> {
        val m = RingtoneManager(c).apply { setType(if (ring) RingtoneManager.TYPE_RINGTONE else RingtoneManager.TYPE_NOTIFICATION) }
        return (m.cursor ?: return emptyList()).use { x ->
            (0 until x.count).mapNotNull { i -> val u = m.getRingtoneUri(i); if (u == null || !x.moveToPosition(i)) null else Tune(x.getString(RingtoneManager.TITLE_COLUMN_INDEX).orEmpty().ifBlank { "Without a name" }, u.toString()) }
        }
    }

    /** The list as it is shown: by name, each once, and what is in use now even if Android does not list it. */
    fun all(c: Context, ring: Boolean, now: String): List<Tune> {
        val order = Collator.getInstance()
        val all = runCatching { source(c, ring) }.getOrDefault(emptyList()).distinctBy { it.uri }.sortedWith { a, b -> order.compare(a.title, b.title) }
        return if (now.startsWith("content:") && all.none { same(it.uri, now) }) listOf(Tune(Tone.title(c, now, ring), now)) + all else all
    }

    /** Android's own window adds words of its own behind the address. */
    fun same(a: String, b: String) = a.substringBefore('?') == b.substringBefore('?')

    /** A copy among the sounds of the phone, and how it is taken away again. */
    class Kept(val uri: Uri, val undo: () -> Unit)

    /** Copies a file of the person to the sounds of the phone: only there can Android itself play it for a notification. */
    fun keep(c: Context, from: Uri, ring: Boolean): Kept {
        val name = runCatching { c.contentResolver.query(from, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull() ?: "Sound"
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) handed(c, from, name, ring).let { u -> Kept(u) { c.contentResolver.delete(u, null, null) } } else laid(c, from, name, ring)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun handed(c: Context, from: Uri, name: String, ring: Boolean): Uri {
        val r = c.contentResolver
        val v = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name); put(MediaStore.MediaColumns.MIME_TYPE, r.getType(from) ?: "audio/mpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, if (ring) Environment.DIRECTORY_RINGTONES else Environment.DIRECTORY_NOTIFICATIONS)
            put(MediaStore.Audio.AudioColumns.IS_RINGTONE, ring); put(MediaStore.Audio.AudioColumns.IS_NOTIFICATION, !ring); put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val to = r.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v) ?: throw IOException("no place")
        try {
            (r.openInputStream(from) ?: throw IOException("not readable")).use { i -> (r.openOutputStream(to) ?: throw IOException("not writable")).use { i.copyTo(it, 1 shl 16) } }
            r.update(to, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (x: Exception) { runCatching { r.delete(to, null, null) }; throw torn(x) }
        return to
    }
    /** What breaks while a sound is copied is a trouble of the file or of this phone: no network has a part in it. */
    private fun torn(x: Exception) = if (x is IOException && Trouble.of(x) == Trouble.NETWORK) FileNotFoundException(x.message) else x

    /**
     * Android 8 and 9, with the right to files: a file in the folder of the sounds, and a line in Android's list. It gets its name only when it is
     * whole; what an ended app left behind is written over the next time. A sound that lies there already is taken as it is.
     */
    @Suppress("DEPRECATION")
    private fun laid(c: Context, from: Uri, name: String, ring: Boolean): Kept {
        val r = c.contentResolver; val type = ShareProvider.usual(r.getType(from) ?: "audio/mpeg"); val list = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val folder = Environment.getExternalStoragePublicDirectory(if (ring) Environment.DIRECTORY_RINGTONES else Environment.DIRECTORY_NOTIFICATIONS)
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException(NO_PLACE)
        val half = File(folder, ".half-a-sound"); var fresh: File? = null
        try {
            try { (r.openInputStream(from) ?: throw IOException("not readable")).use { i -> half.outputStream().use { o -> i.copyTo(o, 1 shl 16); o.fd.sync() } } }
            catch (x: IOException) { throw torn(x) }
            val what by lazy { mark(half) }
            val there = folder.listFiles().orEmpty().find { it.isFile && it != half && it.length() == half.length() && mark(it).contentEquals(what) }
            val file = there ?: free(folder, called(name, type)).also { if (!half.renameTo(it)) throw IOException(NO_PLACE); fresh = it }
            val known = r.query(list, arrayOf(MediaStore.MediaColumns._ID), "${MediaStore.MediaColumns.DATA} = ?", arrayOf(file.path), null)?.use { if (it.moveToFirst()) ContentUris.withAppendedId(list, it.getLong(0)) else null }
            val uri = known ?: r.insert(list, ContentValues().apply {
                put(MediaStore.MediaColumns.DATA, file.path); put(MediaStore.MediaColumns.TITLE, file.nameWithoutExtension); put(MediaStore.MediaColumns.MIME_TYPE, type); put(MediaStore.MediaColumns.SIZE, file.length())
                put(MediaStore.Audio.AudioColumns.IS_RINGTONE, ring); put(MediaStore.Audio.AudioColumns.IS_NOTIFICATION, !ring); put(MediaStore.Audio.AudioColumns.IS_ALARM, false); put(MediaStore.Audio.AudioColumns.IS_MUSIC, false)
            }) ?: throw IOException(NO_PLACE)
            return Kept(uri) { if (there == null) { r.delete(uri, null, null); file.delete() } } // Android takes away only the line of a sound, not its file
        } catch (x: Exception) { fresh?.delete(); throw x } finally { half.delete() }
    }
    private const val NO_PLACE = "EROFS: no place among the sounds" // told as a trouble of this phone, not of the network

    /** A name this phone can keep. By the ending alone Android 8 tells what a file is, so it is one that stands for a sound. */
    fun called(name: String, type: String): String {
        val all = MimeTypeMap.getSingleton(); val plain = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trimStart('.').ifBlank { "Sound" }
        val own = plain.substringAfterLast('.', "").takeIf { all.getMimeTypeFromExtension(it.lowercase()).orEmpty().let { t -> t.startsWith("audio/") || t == "application/ogg" } }
        val short = (if (own == null) plain else plain.dropLast(own.length + 1)).take(60).trimEnd().let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it }.ifBlank { "Sound" }
        return "$short.${own ?: all.getExtensionFromMimeType(type) ?: "mp3"}"
    }
    private fun free(folder: File, name: String) = generateSequence(0) { it + 1 }.map { n -> File(folder, if (n == 0) name else "${name.substringBeforeLast('.')} ($n).${name.substringAfterLast('.')}") }.first { !it.exists() }
    private fun mark(f: File): ByteArray = MessageDigest.getInstance("SHA-256").also { d -> f.inputStream().use { i -> val b = ByteArray(1 shl 16); while (true) { val n = i.read(b); if (n < 0) break; d.update(b, 0, n) } } }.digest()
}

/** What was answered to the question for access to files: Android can be asked again, or only the settings help. */
private enum class No { NOT_YET, ONCE, FOR_GOOD }

/** The sounds of this phone: a touch plays one, the button takes it. Closed without the button, everything stays as it was. */
@Composable
internal fun TuneSheet(now: String, ring: Boolean, listen: Listen, onClose: () -> Unit, onUse: (String) -> Unit) {
    val a = LocalActs.current
    val c = LocalContext.current
    var all by remember { mutableStateOf<List<Tune>?>(null) }
    var own by rememberSaveable { mutableStateOf("") } // a file that was just copied to the sounds
    var at by rememberSaveable { mutableStateOf(now.takeIf { it.startsWith("content:") }.orEmpty()) }
    val list = rememberLazyListState()
    LaunchedEffect(ring, own) {
        val x = withContext(Dispatchers.IO) { Tunes.all(c, ring, own.ifEmpty { now }) }
        all = x; x.indexOfFirst { Tunes.same(it.uri, at) }.let { if (it > 2) list.scrollToItem(it - 2) else if (own.isNotEmpty()) list.scrollToItem(0) }
    }
    DisposableEffect(listen) { onDispose { listen.stop() } }
    fun hear(uri: String): Boolean = listen.play(uri, ring).also { if (it) at = uri else a.say("This sound cannot be read. Pick another one.") }
    val file = rememberLauncherForActivityResult(OpenDocument()) { u ->
        a.graph.lock.returned(u != null)
        if (u != null) a.run {
            val to = withContext(Dispatchers.IO) { Tunes.keep(c, u, ring) }
            if (hear(to.uri.toString())) own = to.uri.toString() else withContext(Dispatchers.IO) { runCatching(to.undo) }
        }
    }
    /** Out for a file and back: the lock does not come between. */
    fun choose() { listen.stop(); a.graph.lock.trip(); try { file.launch(arrayOf("audio/*")) } catch (_: ActivityNotFoundException) { a.graph.lock.stayed(); a.say("This phone has no app to choose a file.") } }
    // Android 8 and 9 let an app lay a file among the sounds, and read it there, only with this right. It is asked for here, at the touch, and nowhere before.
    val access = remember(c) { Access(c) }; val activity = LocalActivity.current
    var may by remember { mutableStateOf(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q || access.has(WRITE_EXTERNAL_STORAGE)) }
    var no by rememberSaveable { mutableStateOf(No.NOT_YET) }
    var asking by remember { mutableStateOf(false) }
    val question = rememberLauncherForActivityResult(RequestPermission()) { ok -> asking = false; may = ok; no = if (ok) No.NOT_YET else if (activity?.shouldShowRequestPermissionRationale(WRITE_EXTERNAL_STORAGE) == true) No.ONCE else No.FOR_GOOD; if (ok) choose() }
    val refused = !may && no != No.NOT_YET
    LaunchedEffect(refused) { if (refused) list.scrollToItem(0) }
    /** One question at a time: to a second one Android answers no at once, and the answer to the first is lost. */
    fun ask() { if (!asking) { asking = true; question.launch(WRITE_EXTERNAL_STORAGE) } }
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) LifecycleResumeEffect(access) { may = access.has(WRITE_EXTERNAL_STORAGE); onPauseOrDispose { } } // it may have been given in the settings
    Sheet(onClose, own = true) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Say(if (ring) "Ringtones of this phone" else "Sounds of this phone", Type.title, Modifier.weight(1f).semantics { heading() })
            IconBtn(R.drawable.ic_close, "Close", onClick = onClose)
        }
        val here = all
        if (here == null) Skeleton(4) else LazyColumn(Modifier.weight(1f, false).selectableGroup(), list) {
            // In the list and not under it: with large letters on a small phone the sounds would have no room beside it.
            if (refused) item { Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                if (no == No.ONCE) NoticeCard("To use a file of your own, allow access to files when Android asks.", "Ask again") { ask() }
                else NoticeCard("To use a file of your own, switch on Storage under Permissions in the app's settings.", "Open settings") { access.openDetails() }
            } }
            if (here.isEmpty()) item { Say("This phone has no list of sounds.", Type.body, Modifier.padding(horizontal = 20.dp, vertical = 24.dp), Ui.c.text2) }
            items(here, { it.uri }) { t ->
                val on = Tunes.same(at, t.uri); val plays = listen.tone == t.uri
                Item(t.title, null, modifier = Modifier.selectable(on, role = Role.RadioButton) { if (plays) listen.stop() else hear(t.uri) }.semantics { if (plays) stateDescription = "Playing" }, end = { if (plays) Humming(listen); Tied(on) })
            }
        }
        Line() // the list runs under it
        if (!refused) Item("A file of your own", if (may) "It is copied to the sounds of this phone." else "It is copied to the sounds of this phone. Android asks for access to files first.", R.drawable.ic_add) { if (may) choose() else ask() }
        val name = here?.find { Tunes.same(it.uri, at) }?.title
        Button(if (name == null) "Use this sound" else if (Tunes.same(at, now)) "$name is in use" else "Use $name", Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp), enabled = name != null && !Tunes.same(at, now)) { onUse(at); onClose() }
    }
}

/** A short thread that swings while its sound plays. */
@Composable
private fun Humming(listen: Listen) {
    val ink = Ui.c.ink; val still = Ui.still; val path = remember { Path() }
    Canvas(Modifier.size(44.dp, 24.dp)) {
        val y = size.height / 2; val t = if (still) 0.1f else listen.t.coerceAtLeast(0f); val high = 7.dp.toPx() * sin(2 * PI.toFloat() * 3.2f * t + 0.6f)
        path.reset(); path.moveTo(0f, y)
        for (i in 1..24) { val u = i / 24f; path.lineTo(size.width * u, y + high * sin(PI.toFloat() * u) * sin(3 * PI.toFloat() * u)) }
        drawPath(path, ink, style = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round))
    }
}
