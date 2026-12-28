package app.relay.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import androidx.core.graphics.createBitmap
import app.relay.core.Bringing
import app.relay.core.BroughtPack
import app.relay.core.StickerFile
import app.relay.core.Stickers
import app.relay.core.Webp
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Stickers from elsewhere, always by the hand of the person: a sticker file, pictures, a folder they chose, or one from the keyboard. The rules for the files themselves are in core (StickerFile). */
object BringIn {
    /** So much is held in memory at once, whatever a folder holds. */
    private const val ALL = 40L shl 20
    private const val SIDE = 512

    /** The ending of a pack of stickers. */
    fun isPack(name: String) = name.lowercase().endsWith(".wastickers")

    /** Not more than [most] bytes, and one more when there are more. */
    private fun some(c: Context, u: Uri, most: Int): ByteArray = (c.contentResolver.openInputStream(u) ?: throw IOException("closed")).use { i ->
        val o = ByteArrayOutputStream(); val b = ByteArray(16 shl 10)
        while (o.size() <= most) { val k = i.read(b, 0, minOf(b.size, most + 1 - o.size())); if (k <= 0) break; o.write(b, 0, k) }
        o.toByteArray()
    }

    suspend fun file(c: Context, u: Uri): BroughtPack = withContext(Dispatchers.IO) {
        if (!StickerFile.isZip(some(c, u, 3))) throw StickerFile.Unreadable("broken")
        (c.contentResolver.openInputStream(u) ?: throw IOException("closed")).use { StickerFile.read(it) }
    }

    /** Pictures the person chose, one by one. A photo becomes a sticker as in the app: small, with round corners. */
    suspend fun pictures(c: Context, all: List<Uri>): BroughtPack = withContext(Dispatchers.IO) {
        val sort = StickerFile.Sorter()
        for (u in all) { ensureActive(); add(c, sort, u, runCatching { Attach.look(c, u).name }.getOrDefault("")) }
        sort.pack("", "")
    }

    /** A folder and what lies in it, at most three deep. Only names and kinds are asked for before a file is opened. */
    suspend fun folder(c: Context, tree: Uri): BroughtPack = withContext(Dispatchers.IO) {
        val sort = StickerFile.Sorter(); var seen = 0; var read = 0L; var taken = 0; var name = ""
        val want = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE)
        suspend fun go(id: String, deep: Int) {
            val below = ArrayList<String>()
            c.contentResolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id), want, null, null, null)?.use { q ->
                while (q.moveToNext() && seen < 4000 && taken < 2 * StickerFile.MOST && read < ALL) {
                    ensureActive(); seen++
                    val doc = q.getString(0) ?: continue; val title = q.getString(1).orEmpty(); val mime = q.getString(2).orEmpty()
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) { if (deep < 3 && !title.startsWith(".")) below += doc; continue }
                    if (mime != "image/webp" && !title.lowercase().endsWith(".webp") && mime != "image/png" && !title.lowercase().endsWith(".was")) continue // photos in a folder are no stickers
                    taken++; read += add(c, sort, DocumentsContract.buildDocumentUriUsingTree(tree, doc), title)
                }
            }
            for (d in below) go(d, deep + 1)
        }
        val root = DocumentsContract.getTreeDocumentId(tree)
        runCatching { c.contentResolver.query(DocumentsContract.buildDocumentUriUsingTree(tree, root), arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) name = it.getString(0).orEmpty() } }
        go(root, 0)
        sort.pack(name, "")
    }

    /** Says how many bytes were read. What is too heavy for a sticker, or no WebP, is a picture and becomes a small one. */
    private fun add(c: Context, sort: StickerFile.Sorter, u: Uri, name: String): Long {
        val b = try { some(c, u, Webp.BYTES) } catch (_: IOException) { sort.add("$name.webp", ByteArray(0)); return 0 } catch (_: SecurityException) { sort.add("$name.webp", ByteArray(0)); return 0 }
        if (Webp.isOne(b) && b.size <= Webp.BYTES && runCatching { Webp.look(b) }.isSuccess || name.lowercase().endsWith(".was")) { sort.add(name, b); return b.size.toLong() }
        val small = runCatching { small({ c.contentResolver.openInputStream(u) ?: throw IOException("closed") }) }.getOrNull()
        sort.add("$name.webp", small ?: ByteArray(0)); return b.size.toLong()
    }

    /** A still picture as a sticker of ours: at most [SIDE] dots, see-through where it was, with round corners where it was not. */
    private fun small(open: () -> java.io.InputStream): ByteArray? {
        val b = decode(open, SIDE) ?: return null
        val k = minOf(1f, SIDE / maxOf(b.width, b.height).toFloat()); val w = (b.width * k).toInt().coerceAtLeast(1); val h = (b.height * k).toInt().coerceAtLeast(1)
        val out = createBitmap(w, h); Canvas(out).drawBitmap(b, null, RectF(0f, 0f, w.toFloat(), h.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return webp(if (clear(out)) out else Cut.rounded(out))
    }

    /** Whether something of it can be seen through. */
    private fun clear(b: Bitmap): Boolean { val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height); return px.count { it ushr 24 < 128 } > px.size / 100 }

    private fun webp(b: Bitmap): ByteArray = ByteArrayOutputStream().also { o ->
        @Suppress("DEPRECATION") b.compress(if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP, 88, o)
    }.toByteArray()

    /** As it goes to the shelf, or null when Android cannot show it. */
    suspend fun ready(x: Bringing): Stickers.Ready? = withContext(Dispatchers.IO) {
        val b = if (x.look != null) x.bytes else runCatching { small { x.bytes.inputStream() } }.getOrNull() ?: return@withContext null
        val l = runCatching { Webp.look(b) }.getOrNull() ?: return@withContext null
        if (runCatching { decode({ b.inputStream() }, 32) }.getOrNull() == null) null else Stickers.Ready(b, "image/webp", l.width, l.height, x.emoji)
    }

    /**
     * What a keyboard hands over as a sticker: small, and moving or see-through. Everything else it gives (a GIF, a screenshot) is a picture as before.
     */
    suspend fun fromKeys(c: Context, u: Uri): Stickers.Ready? = withContext(Dispatchers.IO) {
        runCatching {
            val b = some(c, u, Webp.BYTES); if (b.size > Webp.BYTES) return@runCatching null
            if (Webp.isOne(b)) { val l = Webp.look(b); val bare = Webp.bare(b); return@runCatching if (maxOf(l.width, l.height) <= 800 && (l.moves || clear(decode({ bare.inputStream() }, 128)!!))) Stickers.Ready(bare, "image/webp", l.width, l.height, emptyList()) else null }
            val (w, h) = bounds { b.inputStream() } ?: return@runCatching null
            if (maxOf(w, h) > 800 || b[0] != 0x89.toByte()) return@runCatching null
            val out = decode({ b.inputStream() }, SIDE)!!; if (!clear(out)) null else small { b.inputStream() }?.let { s -> Webp.look(s).let { Stickers.Ready(s, "image/webp", it.width, it.height, emptyList()) } }
        }.getOrNull()
    }
}
