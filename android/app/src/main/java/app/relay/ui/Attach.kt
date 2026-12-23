package app.relay.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.graphics.createBitmap
import app.relay.core.Engine
import app.relay.core.FileKind
import app.relay.core.FileRow
import app.relay.core.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

/**
 * Turns what a person picks into encrypted attachments. Photos are drawn again, which makes them
 * smaller and leaves out the place, time and camera that phones write into them.
 */
object Attach {
    class Picked(val uri: Uri, val kind: Int, val mime: String, val name: String, val size: Long)

    fun look(c: Context, u: Uri): Picked {
        var name = ""
        var size = -1L
        if (u.scheme == "file") { name = u.lastPathSegment.orEmpty(); size = File(u.path!!).length() } // taken with this app's own camera
        else c.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { if (it.moveToFirst()) { name = it.getString(0).orEmpty(); if (!it.isNull(1)) size = it.getLong(1) } }
        val mime = c.contentResolver.getType(u) ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"
        val kind = when { mime.startsWith("image/") && mime != "image/svg+xml" -> FileKind.IMAGE; mime.startsWith("video/") -> FileKind.VIDEO; mime.startsWith("audio/") -> FileKind.AUDIO; else -> FileKind.FILE }
        return Picked(u, kind, mime, name.take(120), size)
    }

    suspend fun file(c: Context, e: Engine, p: Picked, asDocument: Boolean = false, once: Boolean = false, edits: Edits = Edits()): FileRow = when {
        asDocument || p.kind == FileKind.FILE -> raw(c, e, p, FileKind.FILE)
        p.kind == FileKind.IMAGE && p.mime == "image/gif" -> raw(c, e, p, FileKind.IMAGE)
        p.kind == FileKind.IMAGE -> try { image(e, bitmap(c, p.uri, side(e.settings.value)), e.settings.value, once, edits) } catch (x: IOException) { raw(c, e, p, FileKind.FILE) } // a format this phone cannot draw
        p.kind == FileKind.VIDEO -> video(c, e, p.uri, p.name, once)
        else -> raw(c, e, p, FileKind.AUDIO)
    }

    private fun side(s: Settings) = if (s.bestQuality) 4096 else 2048

    /** What the person drew, wrote and cut on a photo before sending it. */
    class Edits(val turns: Int = 0, val crop: androidx.compose.ui.geometry.Rect? = null, val draw: ((android.graphics.Canvas, Int, Int) -> Unit)? = null)

    /** The picture with every change drawn into it. */
    suspend fun flat(source: Bitmap, edits: Edits): Bitmap = withContext(Dispatchers.Default) {
        var b = source
        if (edits.turns % 4 != 0) b = Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(90f * edits.turns) }, true)
        edits.crop?.let { r -> val x = (r.left * b.width).toInt().coerceIn(0, b.width - 1); val y = (r.top * b.height).toInt().coerceIn(0, b.height - 1); b = Bitmap.createBitmap(b, x, y, (r.width * b.width).toInt().coerceIn(1, b.width - x), (r.height * b.height).toInt().coerceIn(1, b.height - y)) }
        val flat = createBitmap(b.width, b.height)
        android.graphics.Canvas(flat).apply { drawColor(android.graphics.Color.WHITE); drawBitmap(b, 0f, 0f, null); edits.draw?.invoke(this, b.width, b.height) }
        flat
    }

    suspend fun image(e: Engine, source: Bitmap, s: Settings, once: Boolean = false, edits: Edits = Edits()): FileRow = withContext(Dispatchers.Default) {
        val flat = flat(source, edits)
        e.media.prepare(FileKind.IMAGE, "image/jpeg", width = flat.width, height = flat.height, thumb = thumb(flat), once = once) { flat.compress(Bitmap.CompressFormat.JPEG, if (s.bestQuality) 92 else 82, it) }
    }

    /** A square picture for a person or a group. */
    suspend fun avatar(c: Context, e: Engine, u: Uri): FileRow = withContext(Dispatchers.Default) {
        val b = bitmap(c, u, 1024)
        val n = minOf(b.width, b.height)
        val square = Bitmap.createScaledBitmap(Bitmap.createBitmap(b, (b.width - n) / 2, (b.height - n) / 2, n, n), 512, 512, true)
        e.media.prepare(FileKind.IMAGE, "image/jpeg", width = 512, height = 512) { square.compress(Bitmap.CompressFormat.JPEG, 85, it) }
    }

    suspend fun bitmap(c: Context, u: Uri, side: Int): Bitmap = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= 28) ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, u)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val k = side.toFloat() / maxOf(info.size.width, info.size.height)
            if (k < 1) d.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1))
        } else {
            fun open() = c.contentResolver.openInputStream(u) ?: throw IOException("no file")
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            open().use { BitmapFactory.decodeStream(it, null, o) }
            o.inSampleSize = maxOf(1, Integer.highestOneBit(maxOf(1, maxOf(o.outWidth, o.outHeight) / side)))
            o.inJustDecodeBounds = false
            val b = open().use { BitmapFactory.decodeStream(it, null, o) } ?: throw IOException("not an image")
            val turn = open().use { when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) { 3, 4 -> 180; 5, 6 -> 90; 7, 8 -> 270; else -> 0 } }
            val k = minOf(1f, side.toFloat() / maxOf(b.width, b.height))
            Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postScale(k, k); postRotate(turn.toFloat()) }, true)
        }
    }

    /** Small enough to travel inside the message, so something shows before the file is there. */
    fun thumb(b: Bitmap, side: Int = 64): ByteArray {
        val k = side.toFloat() / maxOf(b.width, b.height)
        val small = Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true)
        return ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 60, it) }.toByteArray()
    }

    private suspend fun raw(c: Context, e: Engine, p: Picked, kind: Int): FileRow = withContext(Dispatchers.IO) {
        var w = 0; var h = 0; var small: ByteArray? = null; var millis = 0L
        if (kind == FileKind.IMAGE) runCatching { bitmap(c, p.uri, 640) }.getOrNull()?.let { w = it.width; h = it.height; small = thumb(it) }
        if (kind == FileKind.AUDIO) millis = runCatching { MediaMetadataRetriever().use { it.setDataSource(c, p.uri); it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() } }.getOrNull() ?: 0
        e.media.prepare(kind, p.mime, p.name, w, h, millis, thumb = small) { out -> (c.contentResolver.openInputStream(p.uri) ?: throw IOException("no file")).use { it.copyTo(out, 1 shl 16) } }
    }

    /** Videos are made smaller first: 720p, without the place where they were taken. */
    suspend fun video(c: Context, e: Engine, u: Uri, name: String, once: Boolean = false): FileRow {
        val small = Shrink.video(c, u, e.settings.value.bestQuality)
        try {
            return withContext(Dispatchers.IO) {
                var w = 0; var h = 0; var millis = 0L; var thumb: ByteArray? = null
                MediaMetadataRetriever().use { m ->
                    m.setDataSource(small.path)
                    millis = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
                    m.getFrameAtTime(0)?.let { w = it.width; h = it.height; thumb = thumb(it) }
                }
                e.media.prepare(FileKind.VIDEO, "video/mp4", name, w, h, millis, thumb = thumb, once = once) { out -> small.inputStream().use { it.copyTo(out, 1 shl 16) } }
            }
        } finally { small.delete() }
    }

    suspend fun voice(e: Engine, f: File, millis: Long, wave: String): FileRow = try {
        e.media.prepare(FileKind.VOICE, if (Build.VERSION.SDK_INT >= 29) "audio/ogg" else "audio/mp4", millis = millis, wave = wave) { out -> f.inputStream().use { it.copyTo(out) } }
    } finally { f.delete() }
}
