package app.relay.ui

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Makes videos smaller with the phone's own encoder. */
@OptIn(UnstableApi::class)
object Shrink {
    /** True while a video is being prepared, so the composer can say so. */
    val busy = MutableStateFlow(false)

    suspend fun video(c: Context, u: Uri, best: Boolean): File = withContext(Dispatchers.Main) {
        val out = File.createTempFile("video", ".mp4", c.cacheDir)
        busy.value = true
        try {
            suspendCancellableCoroutine { k ->
                val t = Transformer.Builder(c).setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC).addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) { if (k.isActive) k.resume(Unit) }
                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) { if (k.isActive) k.resumeWithException(IOException(exportException)) }
                }).build()
                val height = Presentation.createForShortSide(if (best) 1080 else 720)
                t.start(EditedMediaItem.Builder(MediaItem.fromUri(u)).setEffects(Effects(emptyList(), listOf(height))).build(), out.path)
                k.invokeOnCancellation { t.cancel() }
            }
            out
        } catch (x: Exception) { out.delete(); throw x } finally { busy.value = false }
    }
}
