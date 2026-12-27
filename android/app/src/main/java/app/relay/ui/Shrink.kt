package app.relay.ui

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Format
import androidx.media3.common.Metadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.Effect
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.container.Mp4OrientationData
import androidx.media3.muxer.BufferInfo
import androidx.media3.muxer.Muxer
import androidx.media3.transformer.DefaultMuxer
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt

/** Makes videos smaller with the phone's own encoder. */
@OptIn(UnstableApi::class)
object Shrink {
    /** The part of a video that goes, in milliseconds ([to] 0: to the end), whether its sound stays, and what is drawn and written on it. */
    data class Cut(val from: Long = 0, val to: Long = 0, val mute: Boolean = false, val look: PhotoEdit = PhotoEdit())

    /** The shorter side of what goes. A small film keeps its own: larger frames would only make the file larger. Even, as encoders want it. */
    private fun short(w: Int, h: Int, best: Boolean): Int { val most = if (best) 1080 else 720; val own = minOf(w, h); return if (own <= 1) most else minOf(most, own / 2 * 2) }

    /** The size of the frames that come out of a video of [w] by [h] as it is seen (turned already). */
    fun outSize(w: Int, h: Int, best: Boolean): Pair<Int, Int> {
        if (w <= 0 || h <= 0) return 0 to 0
        val k = short(w, h, best).toFloat() / minOf(w, h)
        return (w * k).roundToInt() to (h * k).roundToInt()
    }

    /** What the encoder is told: the part, the sound, the height. */
    fun item(u: Uri, best: Boolean, cut: Cut, w: Int = 0, h: Int = 0): EditedMediaItem {
        val clip = MediaItem.ClippingConfiguration.Builder().setStartPositionMs(cut.from.coerceAtLeast(0)).apply { if (cut.to > cut.from) setEndPositionMs(cut.to) }.build()
        val media = MediaItem.Builder().setUri(u).setClippingConfiguration(clip).build()
        val video = mutableListOf<Effect>(Presentation.createForShortSide(short(w, h, best)))
        val (ow, oh) = outSize(w, h, best)
        if (ow > 0) Layers.over(ow, oh, cut.look)?.let { video += OverlayEffect(com.google.common.collect.ImmutableList.of<androidx.media3.effect.TextureOverlay>(BitmapOverlay.createStaticBitmapOverlay(it))) } // the words and the drawing, frame by frame
        return EditedMediaItem.Builder(media).setRemoveAudio(cut.mute).setEffects(Effects(emptyList(), video)).build()
    }

    /**
     * Writes the video and nothing about it: the encoder would copy what the camera wrote into the original, such as the place
     * where it was filmed. Only the turn of the picture stays, which the video needs to be seen upright.
     */
    class Placeless(private val inner: Muxer.Factory = DefaultMuxer.Factory()) : Muxer.Factory by inner {
        override fun create(path: String): Muxer = object : Muxer {
            val m = inner.create(path)
            override fun addTrack(format: Format) = m.addTrack(format.buildUpon().setMetadata(keep(format.metadata)).build())
            override fun writeSampleData(trackId: Int, byteBuffer: java.nio.ByteBuffer, bufferInfo: BufferInfo) = m.writeSampleData(trackId, byteBuffer, bufferInfo)
            override fun addMetadataEntry(metadataEntry: Metadata.Entry) { if (metadataEntry is Mp4OrientationData) m.addMetadataEntry(metadataEntry) }
            override fun close() = m.close()
        }
        private fun keep(all: Metadata?): Metadata? = all?.let { x -> (0 until x.length()).map(x::get).filterIsInstance<Mp4OrientationData>().takeIf { it.isNotEmpty() }?.let { Metadata(it) } }
    }

    /** About how large the sent video will be: what the encoder usually makes of this length, never more than the original's share. */
    fun estimate(millis: Long, original: Long, best: Boolean, cut: Cut): Long {
        val length = ((if (cut.to > cut.from) cut.to else millis) - cut.from).coerceAtLeast(0)
        val bits = (if (best) 6_000_000L else 2_600_000L) + if (cut.mute) 0 else 128_000L
        val made = bits / 8 * length / 1000
        val share = if (original > 0 && millis > 0) original * length / millis else Long.MAX_VALUE
        return minOf(made, share)
    }

    /** [share] goes from 0 to 1 while it works. Stopping the coroutine stops the encoder and leaves no file. */
    suspend fun video(c: Context, u: Uri, best: Boolean, cut: Cut = Cut(), share: (Float) -> Unit = {}): File = withContext(Dispatchers.Main) {
        val size = withContext(Dispatchers.IO) { seen(c, u) }
        val out = File.createTempFile("video", ".mp4", c.cacheDir)
        try {
            coroutineScope {
                var t: Transformer? = null
                val ticker = launch { val h = ProgressHolder(); while (true) { delay(250); t?.let { if (it.getProgress(h) == Transformer.PROGRESS_STATE_AVAILABLE) share(h.progress / 100f) } } }
                try {
                    suspendCancellableCoroutine { k ->
                        val x = Transformer.Builder(c).setMuxerFactory(Placeless()).setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC).addListener(object : Transformer.Listener {
                            override fun onCompleted(composition: Composition, exportResult: ExportResult) { if (k.isActive) k.resume(Unit) }
                            override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) { if (k.isActive) k.resumeWithException(IOException(exportException)) }
                        }).build()
                        t = x
                        k.invokeOnCancellation { android.os.Handler(android.os.Looper.getMainLooper()).post { x.cancel() } } // only on the thread it was made on
                        // Phones film in HDR; as such the video would look pale or stay black on many others.
                        @Suppress("DEPRECATION") val one = EditedMediaItemSequence.Builder(item(u, best, cut, size.first, size.second)).build()
                        x.start(Composition.Builder(one).setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL).build(), out.path)
                    }
                } finally { ticker.cancel() }
            }
            out
        } catch (x: Throwable) { out.delete(); throw x }
    }

    /** Width and height as the video is seen, its turn included. */
    fun seen(c: Context, u: Uri): Pair<Int, Int> = runCatching {
        android.media.MediaMetadataRetriever().use { m ->
            m.setDataSource(c, u)
            val w = m.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = m.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val r = m.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (r % 180 != 0) h to w else w to h
        }
    }.getOrDefault(0 to 0)

    // ---- status videos: up to 90 seconds as they are; longer ones are cut to a window or split

    const val STATUS_LONGEST = 90_000L
    val WINDOWS = listOf(60_000L, 90_000L)

    /** Whether a video of [millis] has to be cut or split before it can be a status. */
    fun tooLongForStatus(millis: Long) = millis > STATUS_LONGEST

    /** A window of [length] that starts at [from], kept inside the video. */
    fun window(from: Long, length: Long, millis: Long): Cut {
        val l = length.coerceIn(1_000, maxOf(1_000, millis))
        val f = from.coerceIn(0, (millis - l).coerceAtLeast(0))
        return Cut(f, if (f + l >= millis) 0 else f + l)
    }

    /** The video in parts of equal length, none longer than 90 seconds, in order and with nothing left out. */
    fun parts(millis: Long, from: Long = 0, to: Long = 0): List<Cut> {
        val end = if (to in (from + 1)..millis) to else millis
        val all = (end - from).coerceAtLeast(0)
        if (all <= STATUS_LONGEST) return listOf(Cut(from, if (end >= millis) 0 else end))
        val n = ((all + STATUS_LONGEST - 1) / STATUS_LONGEST).toInt()
        return (0 until n).map { i -> val a = from + all * i / n; val b = from + all * (i + 1) / n; Cut(a, if (b >= millis) 0 else b) }
    }
}
