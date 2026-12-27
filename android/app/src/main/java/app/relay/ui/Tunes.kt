package app.relay.ui

import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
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
import app.relay.R
import app.relay.graph
import app.relay.work.Tone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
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

    /** Copies a file of the person to the sounds of the phone: only there can Android itself play it for a notification. */
    @RequiresApi(Build.VERSION_CODES.Q)
    fun keep(c: Context, from: Uri, ring: Boolean): Uri {
        val r = c.contentResolver
        val name = runCatching { r.query(from, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull() ?: "Sound"
        val v = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name); put(MediaStore.MediaColumns.MIME_TYPE, r.getType(from) ?: "audio/mpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, if (ring) Environment.DIRECTORY_RINGTONES else Environment.DIRECTORY_NOTIFICATIONS)
            put(MediaStore.Audio.AudioColumns.IS_RINGTONE, ring); put(MediaStore.Audio.AudioColumns.IS_NOTIFICATION, !ring); put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val to = r.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v) ?: throw IOException("no place")
        try {
            (r.openInputStream(from) ?: throw IOException("not readable")).use { i -> (r.openOutputStream(to) ?: throw IOException("not writable")).use { i.copyTo(it, 1 shl 16) } }
            r.update(to, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (x: Exception) { runCatching { r.delete(to, null, null) }; throw x }
        return to
    }
}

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
        if (u != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) a.run {
            val to = withContext(Dispatchers.IO) { Tunes.keep(c, u, ring) }.toString()
            if (hear(to)) own = to else withContext(Dispatchers.IO) { runCatching { c.contentResolver.delete(Uri.parse(to), null, null) } }
        }
    }
    // Android 8 and 9 let no app add a sound; there Android's own list is the only way to a file of one's own.
    @Suppress("DEPRECATION") val old = rememberLauncherForActivityResult(StartActivityForResult()) { r ->
        val u = r.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI); a.graph.lock.returned(u != null)
        if (u != null && hear(u.toString())) own = u.toString()
    }
    /** Out for a file and back: the lock does not come between. */
    fun away(go: () -> Unit) { listen.stop(); a.graph.lock.trip(); try { go() } catch (_: ActivityNotFoundException) { a.graph.lock.stayed(); a.say("This phone has no app to choose a file.") } }
    Sheet(onClose, own = true) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Say(if (ring) "Ringtones of this phone" else "Sounds of this phone", Type.title, Modifier.weight(1f).semantics { heading() })
            IconBtn(R.drawable.ic_close, "Close", onClick = onClose)
        }
        val here = all
        if (here == null) Skeleton(4) else LazyColumn(Modifier.weight(1f, false).selectableGroup(), list) {
            if (here.isEmpty()) item { Say("This phone has no list of sounds.", Type.body, Modifier.padding(horizontal = 20.dp, vertical = 24.dp), Ui.c.text2) }
            items(here, { it.uri }) { t ->
                val on = Tunes.same(at, t.uri); val plays = listen.tone == t.uri
                Item(t.title, null, modifier = Modifier.selectable(on, role = Role.RadioButton) { if (plays) listen.stop() else hear(t.uri) }.semantics { if (plays) stateDescription = "Playing" }, end = { if (plays) Humming(listen); Tied(on) })
            }
        }
        Line() // the list runs under it
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Item("A file of your own", "It is copied to the sounds of this phone.", R.drawable.ic_add) { away { file.launch(arrayOf("audio/*")) } }
        else Item("A file of your own", "Android shows its own list for that.", R.drawable.ic_add) { away { old.launch(Intent(RingtoneManager.ACTION_RINGTONE_PICKER).putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, if (ring) RingtoneManager.TYPE_RINGTONE else RingtoneManager.TYPE_NOTIFICATION).putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, false).putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)) } }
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
