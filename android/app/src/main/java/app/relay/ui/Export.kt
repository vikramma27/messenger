package app.relay.ui

import android.webkit.MimeTypeMap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.Engine
import app.relay.core.FileKind
import app.relay.core.FileRow
import app.relay.core.FileState
import app.relay.core.MessageKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * A chat as one zip file: "chat.txt" with every message in order, and beside it the photos, videos, voice messages and files that
 * are on this phone. A view-once photo or video never goes in. It is written only where the person chose with Android's own
 * "save as", and it is not locked: whoever has the file can read it.
 */
internal object Export {
    /** Returns how many files could not go in because they are not on this phone. */
    suspend fun write(e: Engine, chat: String, out: OutputStream): Int = withContext(Dispatchers.IO) {
        val zip = ZipOutputStream(out.buffered())
        val text = StringBuilder()
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT)
        val me = e.me.value?.id
        val names = HashMap<String, String>()
        var at = Long.MIN_VALUE; var id = -1L; var n = 0; var left = 0
        while (true) {
            val part = e.tx { onwards(chat, at, id, 200) }
            if (part.isEmpty()) break
            for (x in part) {
                val m = x.message
                at = m.at; id = m.id
                if (m.kind == MessageKind.NOTICE) continue
                val words = ArrayList<String>()
                if (m.deleted) words += "Message deleted"
                else {
                    val body = if (m.kind == MessageKind.TEXT) m.body else preview(m, -1)
                    if (body.isNotBlank()) words += body
                    for (f in x.files) when {
                        f.once -> words += "(a view-once ${what(f)}, not exported)"
                        f.state != FileState.READY || f.path == null -> { left++; words += "(${what(f)} not on this phone)" }
                        else -> {
                            // A file that cannot be read is named among those that are missing; it does not stop the others.
                            val from = runCatching { e.media.open(f) }.getOrNull()
                            if (from == null) { left++; words += "(${what(f)} could not be read)"; continue }
                            n++
                            val name = "media/%04d-%s".format(n, safe(f))
                            zip.putNextEntry(ZipEntry(name))
                            from.use { it.copyTo(zip, 1 shl 16) }
                            zip.closeEntry()
                            words += "<$name>"
                        }
                    }
                }
                val who = if (m.sender == me) "You" else names.getOrPut(m.sender) { e.tx { contact(m.sender) }?.shown ?: "Somebody" }
                text.append('[').append(time.format(Date(m.at))).append("] ").append(who).append(": ").append(words.joinToString(" ")).append('\n')
            }
        }
        zip.putNextEntry(ZipEntry("chat.txt"))
        zip.write(text.toString().encodeToByteArray())
        zip.closeEntry()
        zip.finish()
        zip.flush()
        left
    }

    private fun what(f: FileRow) = when (f.kind) { FileKind.IMAGE -> "photo"; FileKind.VIDEO -> "video"; FileKind.VOICE -> "voice message"; FileKind.AUDIO -> "audio"; FileKind.STICKER -> "sticker"; else -> "file" }

    private fun safe(f: FileRow): String {
        val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(f.mime.lowercase()) ?: f.name.substringAfterLast('.', "bin")
        val base = f.name.substringBeforeLast('.').ifBlank { what(f) }.replace(Regex("[^\\p{L}\\p{N} ._-]"), "_").take(60)
        return "$base.$ext"
    }
}

/** "Export the chat" on the page of a chat. A hidden chat asks who it is first. */
@Composable
internal fun ExportItem(chat: String) {
    val a = LocalActs.current
    val c = LocalContext.current
    val host = LocalHost.current
    val item by remember(chat) { a.dao.chatFlow(chat) }.collectAsStateWithLifecycle(null)
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { u ->
        a.graph.lock.returned(u != null)
        if (u != null) a.run {
            say("The chat is being exported.")
            val left = try { withContext(Dispatchers.IO) { c.contentResolver.openOutputStream(u)!!.use { Export.write(engine, chat, it) } } }
                catch (x: Exception) { withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { runCatching { android.provider.DocumentsContract.deleteDocument(c.contentResolver, u) } }; throw x } // half a zip helps nobody
            say(if (left == 0) "The chat was exported." else "The chat was exported. $left files were not on this phone and are not in it.")
        }
    }
    Item("Export the chat", "A zip file with the messages and files, saved where you choose. Anyone with the file can read it.", R.drawable.ic_download) {
        fun go() { a.graph.lock.trip(); save.launch((item?.title ?: "Chat").replace(Regex("[^\\p{L}\\p{N} ._-]"), "_").take(40) + " chat.zip") }
        when {
            item?.chat?.locked != true || host == null -> go()
            host.canLock() -> host.confirm("Export a hidden chat") { go() }
            else -> a.say("A hidden chat can be exported once the app has a lock.")
        }
    }
}
