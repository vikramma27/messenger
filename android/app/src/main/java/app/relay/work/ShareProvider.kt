package app.relay.work

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import app.relay.ui.pass
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/**
 * Lends one decrypted file to another app through a pipe. Nothing readable touches the storage, the
 * address is random, and it stops working when the app is closed.
 */
class ShareProvider : ContentProvider() {
    private class Loan(val name: String, val mime: String, val open: () -> InputStream)

    override fun onCreate() = true
    private fun loan(u: Uri) = u.pathSegments.firstOrNull()?.let(loans::get)

    /** The one file a camera app was asked to fill. Known by its name alone: Android may end this app while the camera is open. */
    private fun slot(u: Uri) = u.pathSegments.takeIf { it.size == 2 && it[0] == SLOT }?.let { app.relay.ui.Taken.at(context!!, it[1]) }

    /** The quieter copy of a notification sound, for the part of Android that plays it. Made again when it is missing. */
    private fun soft(u: Uri) = Softer.isCopy(u)

    override fun getType(uri: Uri) = if (soft(uri)) "audio/x-wav" else slot(uri)?.let { if (it.extension == "mp4") "video/mp4" else "image/jpeg" } ?: loan(uri)?.mime
    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, order: String?) = if (soft(uri)) (projection ?: arrayOf(OpenableColumns.DISPLAY_NAME)).let { all -> // Android's page for a channel asks for the title
        android.database.MatrixCursor(all).apply { addRow(all.map { if (it == "title" || it == OpenableColumns.DISPLAY_NAME) Softer.title(context!!, uri) else null }) }
    } else slot(uri)?.let { f ->
        android.database.MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply { addRow(arrayOf(f.name, f.length())) }
    } ?: loan(uri)?.let { l ->
        android.database.MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply { addRow(arrayOf(l.name, null)) }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        if (soft(uri)) { if (mode != "r") throw SecurityException("read only"); return ParcelFileDescriptor.open(Softer.file(context!!, uri), ParcelFileDescriptor.MODE_READ_ONLY) }
        slot(uri)?.let { return ParcelFileDescriptor.open(it, ParcelFileDescriptor.parseMode(mode)) }
        val l = loan(uri) ?: throw java.io.FileNotFoundException()
        if (mode != "r") throw SecurityException("read only")
        val (read, write) = ParcelFileDescriptor.createReliablePipe()
        thread(name = "lend") {
            // The other app may stop reading, the file may be gone, or the vault may lock meanwhile: never a crash, and the other
            // app learns that the file is not whole, instead of keeping a cut one.
            val out = java.io.FileOutputStream(write.fileDescriptor)
            try {
                l.open().use { it.copyTo(out, 1 shl 16) }
                out.flush(); write.close()
            } catch (x: Exception) {
                runCatching { write.closeWithError(if (x is IOException) "stopped" else "not readable") }
            }
        }
        return read
    }

    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0

    companion object {
        private val loans = ConcurrentHashMap<String, Loan>()
        private const val SLOT = "camera"

        /** A type as Android and all other apps write it: they compare it letter by letter. */
        fun usual(mime: String) = mime.lowercase()

        /** The address under which a camera app may write the file [name] of [app.relay.ui.Taken]. */
        fun slot(c: Context, name: String): Uri = Uri.parse("content://${c.packageName}.share/$SLOT/$name")

        fun lend(c: Context, name: String, mime: String, open: () -> InputStream): Uri {
            val id = java.util.UUID.randomUUID().toString()
            loans[id] = Loan(name.ifBlank { "file" }, usual(mime).ifBlank { "application/octet-stream" }, open)
            return Uri.Builder().scheme("content").authority("${c.packageName}.share").appendPath(id).appendPath(name.ifBlank { "file" }).build()
        }

        /** Like [lend], under a fixed [id]: the picture in a notification, lent again each time it is shown, keeps one place. */
        fun keep(c: Context, id: String, name: String, mime: String, open: () -> InputStream): Uri {
            loans[id] = Loan(name, mime, open)
            return Uri.Builder().scheme("content").authority("${c.packageName}.share").appendPath(id).appendPath(name).build()
        }

        /** [out]: see [app.relay.ui.Passing]. */
        fun view(c: Context, name: String, mime: String, out: (Boolean) -> Unit = {}, open: () -> InputStream) =
            c.pass(Intent(Intent.ACTION_VIEW).setDataAndType(lend(c, name, mime, open), usual(mime)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Open with", out)

        fun send(c: Context, files: List<Triple<String, String, () -> InputStream>>, text: String = "") {
            val uris = ArrayList(files.map { lend(c, it.first, it.second, it.third) })
            val i = if (uris.size > 1) Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris) else Intent(Intent.ACTION_SEND).apply { uris.firstOrNull()?.let { putExtra(Intent.EXTRA_STREAM, it) } }
            i.type = files.map { usual(it.second) }.distinct().singleOrNull() ?: if (files.isEmpty()) "text/plain" else "*/*"
            if (text.isNotEmpty()) i.putExtra(Intent.EXTRA_TEXT, text)
            if (uris.isNotEmpty()) i.clipData = android.content.ClipData.newUri(c.contentResolver, "file", uris[0]).apply { uris.drop(1).forEach { addItem(android.content.ClipData.Item(it)) } }
            c.pass(i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }
    }
}
