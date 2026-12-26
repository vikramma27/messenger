package app.relay.work

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.relay.R
import app.relay.core.Engine
import app.relay.core.FileItem
import app.relay.core.FileKind
import app.relay.core.Settings
import app.relay.ui.Access
import app.relay.ui.LocalActs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Photos and videos that arrive are also laid into the phone's own gallery, where the person wants that: for all chats, or as chosen for one.
 * Only what arrives after it was switched on; never what may be seen once, never what is to disappear, and of a hidden chat only when it was
 * switched on for that chat itself. In the phone's gallery they can be read by other apps, and the page that switches it on says so.
 */
object Copies {
    private const val DAYS = 30 * Engine.DAY
    private fun prefs(c: Context) = c.getSharedPreferences("copies", Context.MODE_PRIVATE)

    /** Since when the chat's pictures are laid there; 0: they are not. */
    fun since(s: Settings, chat: String, hidden: Boolean): Long = s.saveChats[chat] ?: if (hidden) 0 else s.saveMedia

    fun start(c: Context, e: Engine, scope: CoroutineScope) = scope.launch(Dispatchers.IO) {
        val tried = HashSet<Long>() // what could not be written is not tried again before the app starts anew: the phone may be full
        // What a backup or another device brings back was laid there long ago, if at all: only what is newer than the app on this phone counts.
        val here = prefs(c).run { getLong("here", 0).takeIf { it > 0 } ?: e.now().also { edit().putLong("here", it).apply() } }
        e.settings.map { s -> (s.saveChats.values + s.saveMedia).filter { it > 0 }.minOrNull() ?: 0L }.distinctUntilChanged().collectLatest { first ->
            if (first > 0) e.dao.arrivedFlow(maxOf(first, here, e.now() - DAYS)).conflate().collect { all ->
                val ids = all.mapTo(HashSet()) { it.file.id.toString() }
                for (x in all) {
                    val done = prefs(c).getStringSet("done", emptySet()).orEmpty()
                    if (x.file.id in tried || x.file.id.toString() in done) continue
                    val from = since(e.settings.value, x.chat, e.tx { chat(x.chat) }?.locked != false)
                    if (from == 0L || x.at < from) continue
                    try { lay(c, e, x); prefs(c).edit().putStringSet("done", done.filterTo(HashSet()) { it in ids } + x.file.id.toString()).apply() } catch (stop: CancellationException) { throw stop } catch (_: Exception) { tried += x.file.id }
                }
            }
        }
    }

    /** Puts a readable copy into the phone's pictures or films. Cut ones never stay. */
    internal fun lay(c: Context, e: Engine, x: FileItem) {
        val film = x.file.kind == FileKind.VIDEO; val type = x.file.mime.lowercase(Locale.ROOT)
        val name = SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.ROOT).format(Date(x.at)) + " ${x.file.id}." + (MimeTypeMap.getSingleton().getExtensionFromMimeType(type) ?: type.substringAfter('/').takeIf { it.length in 3..4 } ?: if (film) "mp4" else "jpg")
        val folder = if (film) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES; val own = c.getString(R.string.app_name)
        if (Build.VERSION.SDK_INT >= 29) {
            val to = if (film) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) else MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val u = c.contentResolver.insert(to, ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name); put(MediaStore.MediaColumns.MIME_TYPE, type); put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/$own"); put(MediaStore.MediaColumns.DATE_TAKEN, x.at); put(MediaStore.MediaColumns.IS_PENDING, 1)
            }) ?: throw IOException("the phone takes no picture")
            try {
                (c.contentResolver.openOutputStream(u, "w") ?: throw IOException("the phone takes no picture")).use { o -> e.media.open(x.file).use { it.copyTo(o, 1 shl 16) } }
                c.contentResolver.update(u, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            } catch (t: Throwable) { runCatching { c.contentResolver.delete(u, null, null) }; throw t }
        } else {
            @Suppress("DEPRECATION") val f = File(File(Environment.getExternalStoragePublicDirectory(folder), own).apply { mkdirs() }, name)
            try { f.outputStream().use { o -> e.media.open(x.file).use { it.copyTo(o, 1 shl 16) } } } catch (t: Throwable) { f.delete(); throw t }
            MediaScannerConnection.scanFile(c, arrayOf(f.path), arrayOf(type), null)
        }
    }
}

/** Asks what Android 8 and 9 want before anything may be written there; newer ones ask nothing. Then [go]. */
@Composable
internal fun rememberMayCopy(go: () -> Unit): () -> Unit {
    val c = LocalContext.current; val acts = LocalActs.current; val then by rememberUpdatedState(go)
    var asked by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> asked = false; if (ok) then() else acts.say("Android does not allow it. You can change that in the app's settings.", "Open settings") { Access(c).openDetails() } }
    return { if (Build.VERSION.SDK_INT >= 29 || Access(c).has(Manifest.permission.WRITE_EXTERNAL_STORAGE)) then() else if (!asked) { asked = true; ask.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) } }
}
