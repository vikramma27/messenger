package app.relay.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.system.ErrnoException
import android.system.OsConstants
import android.webkit.MimeTypeMap
import app.relay.core.Engine
import app.relay.core.FileKind
import app.relay.core.FileRow
import app.relay.core.Settings
import app.relay.core.Straight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

/**
 * Turns what a person picks into encrypted attachments. Photos are drawn again, which makes them
 * smaller and leaves out the place, time and camera that phones write into them.
 */
object Attach {
    class Picked(val uri: Uri, val kind: Int, val mime: String, val name: String, val size: Long)

    /** The largest file in a chat: above what the service takes it goes straight from phone to phone. */
    const val LIMIT = Straight.LARGEST
    /** The service takes files up to this size (its own limit, `MAX_BLOB_MB`): the most for a status and for what is seen once. */
    const val BY_SERVICE = Straight.MOST_BY_SERVICE

    /** Trouble on this phone, in the words a person sees. Not a network problem. */
    class Unsendable(val words: String, cause: Throwable? = null) : IOException(words, cause)

    const val FULL = "This phone is full. Free some space, then try again."
    const val UNREADABLE = "This file cannot be read any more. It may have been moved or deleted."
    const val BAD_VIDEO = "This video cannot be read on this phone, so it cannot be sent."
    const val NO_ONCE = "This picture can only go as a file, so it cannot be set to view once."

    /** What to tell the person about a failure while preparing a file; null when it is not about the file. */
    fun words(x: Throwable): String? {
        var t: Throwable? = x
        while (t != null) {
            if (t is Unsendable) return t.words
            if (t is ErrnoException && t.errno == OsConstants.ENOSPC || t.message?.contains("ENOSPC") == true || t.message?.contains("No space left", true) == true) return FULL
            if (t is FileNotFoundException || t is SecurityException) return UNREADABLE
            t = t.cause
        }
        return null
    }

    /** Said before anything goes: the size and the limit, in one sentence. */
    fun tooLarge(c: Context, bytes: Long, video: Boolean = false, most: Long = LIMIT): String? =
        if (bytes <= most) null else if (video) "This video would be about ${size(c, bytes)}. Up to ${size(c, most)} can go: make it shorter." else "This file is ${size(c, bytes)}. Files up to ${size(c, most)} can go."

    /** Some room is kept free, so that the phone itself keeps working. */
    fun room(c: Context, need: Long) { if (need >= 0 && c.filesDir.usableSpace < need + minOf(need, 100L shl 20) + (32L shl 20)) throw Unsendable(FULL) }

    fun look(c: Context, u: Uri): Picked {
        var name = ""
        var size = -1L
        if (u.scheme == "file") { name = u.lastPathSegment.orEmpty(); size = File(u.path!!).length() } // taken for this app, see [Taken]
        else c.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { if (it.moveToFirst()) { name = it.getString(0).orEmpty(); if (!it.isNull(1)) size = it.getLong(1) } }
        val mime = (if (u.scheme == "file") null else c.contentResolver.getType(u)) ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"
        val kind = when { mime.startsWith("image/") && mime != "image/svg+xml" -> FileKind.IMAGE; mime.startsWith("video/") -> FileKind.VIDEO; mime.startsWith("audio/") -> FileKind.AUDIO; else -> FileKind.FILE }
        return Picked(u, kind, mime, name.take(120), size)
    }

    /**
     * Whether the file itself tells where it was taken, as cameras write it into photos and videos. Photos and videos that the
     * app makes anew lose it; a file sent as it is keeps it, and the person is told so first.
     */
    fun placed(c: Context, p: Picked): Boolean = runCatching {
        when (p.kind) {
            FileKind.IMAGE -> c.contentResolver.openInputStream(p.uri)?.use { ExifInterface(it).getLatLong(FloatArray(2)) } == true
            FileKind.VIDEO, FileKind.AUDIO -> MediaMetadataRetriever().use { it.setDataSource(c, p.uri); !it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION).isNullOrBlank() }
            else -> false
        }
    }.getOrDefault(false)
    fun placedWords(many: Boolean) = if (many) "Some of these go exactly as they are, with the place where they were taken." else "It goes exactly as it is, with the place where it was taken."

    /** True for pictures that are sent as they are, frames and all. */
    fun moving(p: Picked) = p.kind == FileKind.IMAGE && p.mime == "image/gif"

    suspend fun file(
        c: Context, e: Engine, p: Picked, asDocument: Boolean = false, once: Boolean = false, edits: Edits = Edits(),
        cut: Shrink.Cut = Shrink.Cut(), most: Long = if (once) BY_SERVICE else LIMIT, share: (Float) -> Unit = {},
    ): FileRow = when {
        asDocument || p.kind == FileKind.FILE -> raw(c, e, p, FileKind.FILE, most = most)
        moving(p) -> raw(c, e, p, FileKind.IMAGE, once, most)
        p.kind == FileKind.IMAGE -> {
            val b = try { bitmap(c, p.uri, side(e.settings.value)) } catch (x: IOException) { if (words(x) != null) throw x else null } // a format this phone cannot draw
            if (b != null) image(e, b, e.settings.value, once, edits, c)
            else if (once) throw Unsendable(NO_ONCE)
            else raw(c, e, p, FileKind.FILE, most = most)
        }
        p.kind == FileKind.VIDEO -> video(c, e, p.uri, p.name, once, cut, most, share)
        else -> raw(c, e, p, FileKind.AUDIO, most = most)
    }.also { share(1f) }

    private fun side(s: Settings) = if (s.bestQuality) 4096 else 2048

    /** What the person drew, wrote, blurred, turned and cut on a photo. It stays in layers until it is sent. */
    class Edits(val look: PhotoEdit = PhotoEdit())

    /** The picture with every change drawn into it. */
    suspend fun flat(source: Bitmap, edits: Edits): Bitmap = withContext(Dispatchers.Default) { Layers.render(source, edits.look) }

    /** On white, if parts of it are nothing: JPEG knows no "nothing" and makes it black. */
    fun paper(b: Bitmap): Bitmap = if (!b.hasAlpha()) b else Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888).also { android.graphics.Canvas(it).apply { drawColor(android.graphics.Color.WHITE); drawBitmap(b, 0f, 0f, null) }; it.setHasAlpha(false) }

    suspend fun image(e: Engine, source: Bitmap, s: Settings, once: Boolean = false, edits: Edits = Edits(), c: Context? = null): FileRow = withContext(Dispatchers.Default) {
        val flat = paper(flat(source, edits))
        c?.let { room(it, flat.width.toLong() * flat.height / 2) }
        e.media.prepare(FileKind.IMAGE, "image/jpeg", width = flat.width, height = flat.height, thumb = thumb(flat), once = once) { flat.compress(Bitmap.CompressFormat.JPEG, if (s.bestQuality) 92 else 82, it) }
    }

    /** A square picture for a person or a group. */
    suspend fun avatar(c: Context, e: Engine, u: Uri): FileRow = withContext(Dispatchers.Default) {
        val b = bitmap(c, u, 1024)
        val n = minOf(b.width, b.height)
        val square = Bitmap.createScaledBitmap(Bitmap.createBitmap(b, (b.width - n) / 2, (b.height - n) / 2, n, n), 512, 512, true)
        e.media.prepare(FileKind.IMAGE, "image/jpeg", width = 512, height = 512) { square.compress(Bitmap.CompressFormat.JPEG, 85, it) }
    }

    /** Decoded at most [side] on its longer side: a big photo never lands in memory at full size. */
    suspend fun bitmap(c: Context, u: Uri, side: Int): Bitmap = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= 28) ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, u)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val k = side.toFloat() / maxOf(info.size.width, info.size.height)
            if (k < 1) d.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1))
        } else {
            fun open() = c.contentResolver.openInputStream(u) ?: throw FileNotFoundException("no file")
            val b = decode(::open, side, CLOSE, longer = true) ?: throw IOException("not an image")
            val turn = open().use { when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) { 3, 4 -> 180; 5, 6 -> 90; 7, 8 -> 270; else -> 0 } }
            val k = minOf(1f, side.toFloat() / maxOf(b.width, b.height))
            Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postScale(k, k); postRotate(turn.toFloat()) }, true)
        }
    }

    /** A frame of a video, at most [side] on its longer side. */
    suspend fun frame(c: Context, u: Uri, side: Int, at: Long = 0): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            MediaMetadataRetriever().use { m ->
                m.setDataSource(c, u)
                if (Build.VERSION.SDK_INT >= 27) m.getScaledFrameAtTime(at * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, side, side)
                else m.getFrameAtTime(at * 1000)?.let { b -> val k = minOf(1f, side.toFloat() / maxOf(b.width, b.height)); if (k < 1) Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true) else b }
            }
        }.getOrNull()
    }

    /** Small enough to travel inside the message, so something shows before the file is there. */
    fun thumb(b: Bitmap, side: Int = 64): ByteArray {
        val k = side.toFloat() / maxOf(b.width, b.height)
        val small = Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true)
        return ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 60, it) }.toByteArray()
    }

    private suspend fun raw(c: Context, e: Engine, p: Picked, kind: Int, once: Boolean = false, most: Long): FileRow = withContext(Dispatchers.IO) {
        tooLarge(c, p.size, most = most)?.let { throw Unsendable(it) }
        room(c, p.size)
        var w = 0; var h = 0; var small: ByteArray? = null; var millis = 0L
        if (kind == FileKind.IMAGE) runCatching { bitmap(c, p.uri, 640) }.getOrNull()?.let { w = it.width; h = it.height; small = thumb(it) }
        if (kind == FileKind.AUDIO) millis = runCatching { MediaMetadataRetriever().use { it.setDataSource(c, p.uri); it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() } }.getOrNull() ?: 0
        val stream = try { c.contentResolver.openInputStream(p.uri) } catch (x: Exception) { throw Unsendable(words(x) ?: UNREADABLE, x) } ?: throw Unsendable(UNREADABLE)
        val made = try {
            e.media.prepare(kind, p.mime, p.name, w, h, millis, thumb = small, once = once) { out -> stream.use { s ->
                // Counted on the way: some apps tell no size or a wrong one, and what cannot go must not fill the phone first.
                val part = ByteArray(1 shl 16); var all = 0L
                while (true) { val n = s.read(part); if (n < 0) break; all += n; if (all > most) throw Unsendable("This file is larger than the ${size(c, most)} that can go."); out.write(part, 0, n) }
            } }
        } catch (x: IOException) { throw words(x)?.let { Unsendable(it, x) } ?: x }
        made
    }

    /** Videos are made smaller first: 720p, without the place where they were taken. */
    suspend fun video(c: Context, e: Engine, u: Uri, name: String, once: Boolean = false, cut: Shrink.Cut = Shrink.Cut(), most: Long = if (once) BY_SERVICE else LIMIT, share: (Float) -> Unit = {}): FileRow {
        room(c, 0)
        val small = try { Shrink.video(c, u, e.settings.value.bestQuality, cut) { share(it * 0.95f) } } catch (x: IOException) { throw Unsendable(words(x) ?: BAD_VIDEO, x) }
        try {
            tooLarge(c, small.length(), video = true, most = most)?.let { throw Unsendable(it) }
            return withContext(Dispatchers.IO) {
                var w = 0; var h = 0; var millis = 0L; var thumb: ByteArray? = null
                MediaMetadataRetriever().use { m ->
                    m.setDataSource(small.path)
                    millis = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
                    m.getFrameAtTime(0)?.let { w = it.width; h = it.height; thumb = thumb(it) }
                }
                try {
                    e.media.prepare(FileKind.VIDEO, "video/mp4", name, w, h, millis, thumb = thumb, once = once) { out -> small.inputStream().use { it.copyTo(out, 1 shl 16) } }
                } catch (x: IOException) { throw words(x)?.let { Unsendable(it, x) } ?: x }
            }
        } finally { small.delete() }
    }

    suspend fun voice(e: Engine, f: File, millis: Long, wave: String): FileRow = try {
        e.media.prepare(FileKind.VOICE, if (Build.VERSION.SDK_INT >= 29) "audio/ogg" else "audio/mp4", millis = millis, wave = wave) { out -> f.inputStream().use { it.copyTo(out) } }
    } finally { f.delete() }
}
