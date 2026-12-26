package app.relay.record

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.MediaStore
import app.relay.R
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.ClosedChannelException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Where the sealed files lie. Tests use a folder of the computer. */
interface Shelf {
    class Spot(val uri: String, val name: String, val disk: Disk)
    fun make(name: String): Spot
    /** Throws when the file is no longer there. */
    fun open(uri: String, write: Boolean = false): Disk
    fun delete(uri: String): Boolean
    /** What is free where the recordings lie. */
    fun free(): Long
    /** The files of recordings there: address and name. [folder]: one the person has chosen, else what Android shows this app by itself. */
    fun list(folder: String = ""): List<Pair<String, String>>
    /** False: the files lie in the app's own folder and go when the app is removed. */
    val lasting: Boolean
}

const val SEALED = ".sealed"
/** The name of the file says when and nothing else. */
fun fileName(at: Long): String = SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.ROOT).format(Date(at)) + SEALED

/** A file that another part of Android opened for us. */
class FdDisk(private val fd: ParcelFileDescriptor) : Disk {
    private val from = FileInputStream(fd.fileDescriptor).channel
    private val to = FileOutputStream(fd.fileDescriptor).channel
    @Volatile override var isOpen = true; private set
    private fun <T> open(f: () -> T): T { if (!isOpen) throw ClosedChannelException(); return f() }
    @Synchronized override fun read(b: ByteBuffer, at: Long) = open { from.read(b, at) }
    @Synchronized override fun write(b: ByteBuffer, at: Long) = open { to.write(b, at) }
    @Synchronized override fun size() = open { from.size() }
    @Synchronized override fun truncate(n: Long) = open { to.truncate(n); Unit }
    override fun sync() = open { fd.fileDescriptor.sync() }
    @Synchronized override fun close() { if (isOpen) { isOpen = false; fd.close() } }
}

/** `Documents` of the phone, in a folder with the app's name: it stays when the app is removed. */
class PhoneShelf(private val app: Context) : Shelf {
    private val place get() = "${Environment.DIRECTORY_DOCUMENTS}/${app.getString(R.string.app_name)}/Recordings"
    private val shared get() = Build.VERSION.SDK_INT >= 29
    private val allowed get() = app.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    override val lasting get() = shared || allowed

    /** Android 8 and 9: a plain folder, with the permission in the shared one, else in the app's own. */
    @Suppress("DEPRECATION")
    private fun folder(): File = (if (allowed) File(Environment.getExternalStorageDirectory(), place) else app.getExternalFilesDir("Recordings") ?: File(app.filesDir, "recordings")).also { it.mkdirs() }

    override fun make(name: String): Shelf.Spot {
        if (!shared) { val f = File(folder(), name); val u = Uri.fromFile(f).toString(); return Shelf.Spot(u, name, FdDisk(ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE))) }
        val u = app.contentResolver.insert(MediaStore.Files.getContentUri("external"), ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name); put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream"); put(MediaStore.MediaColumns.RELATIVE_PATH, place)
        }) ?: throw IOException("no place")
        return Shelf.Spot(u.toString(), name, open(u.toString(), true))
    }

    override fun open(uri: String, write: Boolean): Disk {
        val u = Uri.parse(uri)
        if (u.scheme == "file") return FdDisk(ParcelFileDescriptor.open(File(u.path!!), if (write) ParcelFileDescriptor.MODE_READ_WRITE else ParcelFileDescriptor.MODE_READ_ONLY))
        return FdDisk(app.contentResolver.openFileDescriptor(u, if (write) "rw" else "r") ?: throw IOException("no file"))
    }

    override fun delete(uri: String): Boolean {
        val u = Uri.parse(uri)
        return runCatching { when { u.scheme == "file" -> File(u.path!!).delete(); DocumentsContract.isDocumentUri(app, u) -> DocumentsContract.deleteDocument(app.contentResolver, u); else -> app.contentResolver.delete(u, null, null) > 0 } }.getOrDefault(false)
    }

    @Suppress("DEPRECATION")
    override fun free(): Long = runCatching { android.os.StatFs((app.getExternalFilesDir(null) ?: Environment.getExternalStorageDirectory()).path).availableBytes }.getOrDefault(Long.MAX_VALUE)

    override fun list(folder: String): List<Pair<String, String>> {
        if (folder.isNotEmpty()) { val t = Uri.parse(folder); return inside(t, DocumentsContract.getTreeDocumentId(t), 3) }
        if (!shared) return folder().listFiles().orEmpty().filter { it.name.endsWith(SEALED) }.map { Uri.fromFile(it).toString() to it.name }
        val all = MediaStore.Files.getContentUri("external"); val out = ArrayList<Pair<String, String>>()
        app.contentResolver.query(all, arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME), "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?", arrayOf("%$SEALED"), null)?.use { while (it.moveToNext()) out += android.content.ContentUris.withAppendedId(all, it.getLong(0)).toString() to it.getString(1) }
        return out
    }

    private fun inside(tree: Uri, id: String, deep: Int): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>(); val folders = ArrayList<String>()
        app.contentResolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id), arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE), null, null, null)?.use {
            while (it.moveToNext()) { val name = it.getString(1).orEmpty(); if (it.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) folders += it.getString(0) else if (name.endsWith(SEALED)) out += DocumentsContract.buildDocumentUriUsingTree(tree, it.getString(0)).toString() to name }
        }
        if (deep > 1) folders.forEach { out += inside(tree, it, deep - 1) }
        return out
    }
}
