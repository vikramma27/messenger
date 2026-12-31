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
import app.relay.core.Straight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

/** Asks Android about a film or a sound. "use" would not do: it closes with a call that this reader has only since Android 10, and on Android 8 and 9 the answer would be lost to the error. */
internal inline fun <T> reading(ask: (MediaMetadataRetriever) -> T): T { val m = MediaMetadataRetriever(); try { return ask(m) } finally { runCatching { m.release() } } }

/**
 * Turns what a person picks into encrypted attachments. Photos are drawn again, which makes them
 * smaller and leaves out the place, time and camera that phones write into them.
 */
object Attach {
    class Picked(val uri: Uri, val kind: Int, val mime: String, val name: String, val size: Long, /** A picture made of several. */ val moves: Boolean = false)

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
        else c.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { if (it.moveToFirst()) { // an app may leave out what it does not know, the whole column too
            val n = it.getColumnIndex(OpenableColumns.DISPLAY_NAME); val z = it.getColumnIndex(OpenableColumns.SIZE)
            if (n >= 0) name = it.getString(n).orEmpty(); if (z >= 0 && !it.isNull(z)) size = it.getLong(z)
        } }
        val mime = (if (u.scheme == "file") null else c.contentResolver.getType(u)) ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"
        val kind = when { mime.startsWith("image/") && mime != "image/svg+xml" -> FileKind.IMAGE; mime.startsWith("video/") -> FileKind.VIDEO; mime.startsWith("audio/") -> FileKind.AUDIO; else -> FileKind.FILE }
        return Picked(u, kind, mime, name.take(120), size, mime == "image/gif" || mime == WEBP && runCatching { c.contentResolver.openInputStream(u)?.use { s -> moves(ByteArray(21).also { b -> var n = 0; while (n < b.size) { val k = s.read(b, n, b.size - n); if (k < 0) break; n += k } }) } }.getOrNull() == true)
    }

    /** What the head of a WebP file says: whether it holds several pictures that follow each other. */
    internal fun moves(head: ByteArray) = head.size > 20 && head.decodeToString(0, 4) == "RIFF" && head.decodeToString(8, 16) == "WEBPVP8X" && head[20].toInt() and 2 != 0

    /**
     * Whether the file itself tells where it was taken, as cameras write it into photos and videos. Photos and videos that the
     * app makes anew lose it; a file sent as it is keeps it, and the person is told so first.
     */
    fun placed(c: Context, p: Picked): Boolean = runCatching {
        when (p.kind) {
            FileKind.IMAGE -> c.contentResolver.openInputStream(p.uri)?.use { ExifInterface(it).getLatLong(FloatArray(2)) } == true
            FileKind.VIDEO, FileKind.AUDIO -> reading { it.setDataSource(c, p.uri); !it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION).isNullOrBlank() }
            else -> false
        }
    }.getOrDefault(false)
    fun placedWords(many: Boolean) = if (many) "Some of these go exactly as they are, with the place where they were taken." else "It goes exactly as it is, with the place where it was taken."

    /** True for pictures that are sent as they are, frames and all. */
    fun moving(p: Picked) = p.kind == FileKind.IMAGE && p.moves

    suspend fun file(
        c: Context, e: Engine, p: Picked, asDocument: Boolean = false, once: Boolean = false, edits: Edits = Edits(),
        cut: Shrink.Cut = Shrink.Cut(), hd: Boolean = e.settings.value.bestQuality, most: Long = if (once) BY_SERVICE else LIMIT, share: (Float) -> Unit = {},
    ): FileRow = when {
        asDocument || p.kind == FileKind.FILE -> raw(c, e, p, FileKind.FILE, most = most)
        moving(p) -> raw(c, e, p, FileKind.IMAGE, once, most)
        p.kind == FileKind.IMAGE -> {
            val b = try { bitmap(c, p.uri, side(hd), least(hd)) } catch (x: IOException) { if (words(x) != null) throw x else null } // a format this phone cannot draw
            if (b != null) image(e, b, hd, once, edits, c, exact = p.mime in SCREENS)
            else if (once) throw Unsendable(NO_ONCE)
            else raw(c, e, p, FileKind.FILE, most = most)
        }
        p.kind == FileKind.VIDEO -> video(c, e, p.uri, p.name, once, cut, hd, most, share)
        else -> raw(c, e, p, FileKind.AUDIO, most = most)
    }.also { share(1f) }

    private fun side(hd: Boolean) = if (hd) 4096 else 2048
    private fun least(hd: Boolean) = if (hd) 1440 else 1080

    /**
     * How large a picture of [w] x [h] goes: [side] on its longer side. A very long one (a page of the screen taken by scrolling, a panorama) keeps
     * [least] on its shorter side, or nobody could read it; but never more dots than the other phone opens as they are ([CLOSE]), and never
     * longer than [LONGEST]: version 1.1.0 draws a picture in one piece, and on Android 8 most graphics chips take no more than that at once; the page stayed blank.
     */
    internal fun fit(w: Int, h: Int, side: Int, least: Int = 0): Pair<Int, Int> {
        val long = maxOf(w, h).toDouble(); val short = minOf(w, h).toDouble()
        val k = minOf(1.0, maxOf(side / long, minOf(least / short, LONGEST / long, kotlin.math.sqrt(CLOSE / (long * short)))))
        return (w * k).toInt().coerceAtLeast(1) to (h * k).toInt().coerceAtLeast(1)
    }
    private const val LONGEST = 8_192

    private const val WEBP = "image/webp"
    /**
     * The type of a photo that stands still. Older versions of this app take "image/webp", spelled like that, for a picture that may move: it has no tiny
     * copy before it is there, and is read anew each time it comes into sight. The spelling makes no difference to anybody else (RFC 2045), and they show it as a photo.
     */
    const val STILL = "image/WebP"
    /** What phones make of their screen and programs draw: where the grounds are quite even it can be kept to the dot in less room than a photo takes. */
    private val SCREENS = setOf("image/png", WEBP, "image/bmp")

    // Measured with scripts/device/weigh.py on 17 real photos, 27 December 2026. WebP 80 takes 75 % of the room of JPEG 82, as it was before, at 2048 dots, and is as close
    // to the plain picture (SSIM 0.966 and 0.960). Side by side at full size no difference was seen; three times as large the finest grain is a little smoother.
    // 75 would take 62 %, but there fur and skin lose their lines. HD at 90 takes 80 % of JPEG 92. AVIF, made on a computer, saved little more for the same
    // likeness, and phones before Android 12 cannot open it.
    private const val STANDARD = 80
    private const val HD = 90

    /** A photo as it goes. [exact]: it is kept to the dot where that takes no more room, as with a code or a plain drawing; a page of the screen takes six times as much that way, and its letters stay sharp in the other. */
    internal fun pressed(b: Bitmap, hd: Boolean, exact: Boolean = false): ByteArray {
        fun press(f: Bitmap.CompressFormat, q: Int) = ByteArrayOutputStream().also { if (!b.compress(f, q, it)) throw IOException("the picture cannot be written") }.toByteArray()
        @Suppress("DEPRECATION") val old = Bitmap.CompressFormat.WEBP
        val soft = press(if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else old, if (hd) HD else STANDARD)
        if (!exact || Build.VERSION.SDK_INT < 29) return soft // before Android 10 it could only be made with a loss
        val same = if (Build.VERSION.SDK_INT >= 30) press(Bitmap.CompressFormat.WEBP_LOSSLESS, 50) else press(old, 100)
        return if (same.size <= soft.size) same else soft
    }

    /** About how many bytes a photo has as it usually goes, and in HD. [of]: when only a [part] of it is kept. */
    class Weight(val usual: Long, val best: Long) { fun of(hd: Boolean, part: Float = 1f) = ((if (hd) best else usual) * part.coerceIn(0f, 1f)).toLong() }

    /**
     * Found out with a few small pieces at the size they go in: opening a photo of 50 megapixels twice only to name a number would take longer than
     * sending it, and a copy made small has lost the fine grain that takes most of the room. A page of the screen is made as a whole, just as it goes: its letters stand
     * here and nothing there, so pieces say little about it, and it is no larger than a screen.
     */
    suspend fun weigh(c: Context, p: Picked): Weight? = withContext(Dispatchers.IO) {
        runCatching {
            fun open() = c.contentResolver.openInputStream(p.uri) ?: throw FileNotFoundException("no file")
            val whole = bounds(::open) ?: throw IOException("not an image")
            fun fits(hd: Boolean) = fit(whole.first, whole.second, side(hd), least(hd))
            if (p.mime in SCREENS) {
                suspend fun made(hd: Boolean) = paper(bitmap(c, p.uri, side(hd), least(hd)))
                val b = made(false); val usual = pressed(b, false, true).size.toLong(); ensureActive()
                return@runCatching Weight(usual, pressed(if (fits(true) == fits(false)) b else made(true), true, true).size.toLong())
            }
            suspend fun of(hd: Boolean): Long {
                val (w, h) = fits(hd); val dots = w.toLong() * h
                val some = if (dots > SMALL) pieces(::open, w, h) else emptyList()
                val all = some.ifEmpty { listOf(bitmap(c, p.uri, minOf(1024, side(hd)))) }.map(::paper)
                return all.sumOf { pressed(it, hd).size.toLong() } * dots / all.sumOf { it.width.toLong() * it.height }
            }
            Weight(of(false), of(true))
        }.getOrNull()
    }
    /** Up to so many dots the whole picture is tried. */
    private const val SMALL = 700_000L

    /** How long a sound is, in milliseconds; 0 when nobody can say. Where the first reader knows no length, the second one is asked. */
    internal fun soundLength(c: Context, u: Uri): Long =
        runCatching { reading { it.setDataSource(c, u); it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() } }.getOrNull()?.takeIf { it > 0 }
            ?: runCatching {
                val x = android.media.MediaExtractor()
                try { x.setDataSource(c, u, null); (0 until x.trackCount).map(x::getTrackFormat).maxOfOrNull { if (it.containsKey(android.media.MediaFormat.KEY_DURATION)) it.getLong(android.media.MediaFormat.KEY_DURATION) / 1000 else 0 } } finally { x.release() }
            }.getOrNull() ?: 0

    /** How long a video is, in milliseconds; 0 when nobody can say. */
    suspend fun length(c: Context, u: Uri): Long = withContext(Dispatchers.IO) {
        runCatching { reading { it.setDataSource(c, u); it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() } }.getOrNull() ?: 0
    }

    /** What the person drew, wrote, blurred, turned and cut on a photo. It stays in layers until it is sent. */
    class Edits(val look: PhotoEdit = PhotoEdit())

    /** The picture with every change drawn into it. */
    suspend fun flat(source: Bitmap, edits: Edits): Bitmap = withContext(Dispatchers.Default) { Layers.render(source, edits.look) }

    /** On white, if parts of it are nothing: JPEG knows no "nothing" and makes it black. */
    fun paper(b: Bitmap): Bitmap = if (!b.hasAlpha()) b else Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888).also { android.graphics.Canvas(it).apply { drawColor(android.graphics.Color.WHITE); drawBitmap(b, 0f, 0f, null) }; it.setHasAlpha(false) }

    /** [exact]: it may well be a page of a screen or a drawing, so it is tried whether it can stay as it is, to the dot. */
    suspend fun image(e: Engine, source: Bitmap, hd: Boolean, once: Boolean = false, edits: Edits = Edits(), c: Context? = null, exact: Boolean = false): FileRow = withContext(Dispatchers.Default) {
        val flat = paper(flat(source, edits))
        c?.let { room(it, flat.width.toLong() * flat.height / 2) }
        val made = pressed(flat, hd, exact)
        e.media.prepare(FileKind.IMAGE, STILL, width = flat.width, height = flat.height, thumb = thumb(flat), once = once) { it.write(made) }
    }

    /** A square picture for a person or a group. */
    suspend fun avatar(c: Context, e: Engine, u: Uri): FileRow = withContext(Dispatchers.Default) {
        val b = bitmap(c, u, 1024)
        val n = minOf(b.width, b.height)
        val square = Bitmap.createScaledBitmap(Bitmap.createBitmap(b, (b.width - n) / 2, (b.height - n) / 2, n, n), 512, 512, true)
        e.media.prepare(FileKind.IMAGE, "image/jpeg", width = 512, height = 512) { square.compress(Bitmap.CompressFormat.JPEG, 85, it) }
    }

    /** Decoded at most [side] on its longer side ([least]: see [fit]): a big photo never lands in memory at full size. */
    suspend fun bitmap(c: Context, u: Uri, side: Int, least: Int = 0): Bitmap = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= 28) ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, u)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val (w, h) = fit(info.size.width, info.size.height, side, least)
            if (w < info.size.width || h < info.size.height) d.setTargetSize(w, h)
        } else {
            fun open() = c.contentResolver.openInputStream(u) ?: throw FileNotFoundException("no file")
            val (fw, fh) = bounds(::open)?.let { fit(it.first, it.second, side, least) } ?: throw IOException("not an image")
            val b = decode(::open, maxOf(fw, fh), CLOSE, longer = true) ?: throw IOException("not an image")
            val turn = open().use { when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) { 3, 4 -> 180; 5, 6 -> 90; 7, 8 -> 270; else -> 0 } }
            val k = minOf(1f, maxOf(fw, fh).toFloat() / maxOf(b.width, b.height))
            Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postScale(k, k); postRotate(turn.toFloat()) }, true)
        }
    }

    /** A frame of a video, at most [side] on its longer side. */
    suspend fun frame(c: Context, u: Uri, side: Int, at: Long = 0): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            reading { m ->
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
        if (kind == FileKind.AUDIO) millis = soundLength(c, p.uri)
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
    suspend fun video(c: Context, e: Engine, u: Uri, name: String, once: Boolean = false, cut: Shrink.Cut = Shrink.Cut(), hd: Boolean = e.settings.value.bestQuality, most: Long = if (once) BY_SERVICE else LIMIT, share: (Float) -> Unit = {}): FileRow {
        room(c, 0)
        val small = try { Shrink.video(c, u, hd, cut) { share(it * 0.95f) } } catch (x: IOException) { throw Unsendable(words(x) ?: BAD_VIDEO, x) }
        try {
            tooLarge(c, small.length(), video = true, most = most)?.let { throw Unsendable(it) }
            return withContext(Dispatchers.IO) {
                var w = 0; var h = 0; var millis = 0L; var thumb: ByteArray? = null
                reading { m ->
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
