package app.relay.ai

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.lastOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/** Speech to text with Android's own recogniser that works without the internet. */
class Ears(private val c: Context) {
    /** Files can be read since Android 13. The simulated recogniser of tests and old phones have none. */
    val can: Boolean by lazy { Build.VERSION.SDK_INT >= 33 && runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(c) }.getOrDefault(false) }

    private fun order(language: String) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
        .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true).putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true).putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, c.packageName)

    /** What was understood so far. Ends by itself when the speaker is silent. */
    fun listen(language: String, change: Intent.() -> Unit = {}): Flow<String> = callbackFlow {
        val r = if (Build.VERSION.SDK_INT >= 31) SpeechRecognizer.createOnDeviceSpeechRecognizer(c) else error("old Android")
        var done = "" // long recordings arrive in parts
        fun text(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
        r.setRecognitionListener(object : RecognitionListener {
            override fun onPartialResults(b: Bundle?) { text(b).takeIf { it.isNotBlank() }?.let { trySend("$done $it".trim()) } }
            override fun onResults(b: Bundle?) { trySend("$done ${text(b)}".trim()); close() }
            override fun onSegmentResults(b: Bundle) { done = "$done ${text(b)}".trim(); trySend(done) }
            override fun onEndOfSegmentedSession() { close() }
            override fun onError(e: Int) { if (done.isNotEmpty() || e == SpeechRecognizer.ERROR_NO_MATCH || e == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) close() else close(IllegalStateException(if (e == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE || e == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED) "speech_language" else "speech")) }
            override fun onReadyForSpeech(b: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(v: Float) = Unit
            override fun onBufferReceived(b: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onEvent(t: Int, b: Bundle?) = Unit
        })
        r.startListening(order(language).apply(change))
        awaitClose { r.destroy() }
    }.flowOn(Dispatchers.Main)

    suspend fun write(voice: InputStream, language: String): String? {
        if (!can || Build.VERSION.SDK_INT < 33) return null
        val (read, feed) = ParcelFileDescriptor.createPipe()
        val job = kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch { runCatching { ParcelFileDescriptor.AutoCloseOutputStream(feed).use { plain(voice, it) } } }
        return try {
            listen(language) {
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, read).putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1).putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, RATE).putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
            }.lastOrNull()?.takeIf { it.isNotBlank() }
        } finally { job.cancel(); read.close() }
    }

    /** A voice message as a 16 kHz mono WAV file in memory, for a model that hears. */
    suspend fun wav(voice: InputStream): ByteArray {
        val pcm = java.io.ByteArrayOutputStream().also { plain(voice, it) }.toByteArray()
        val h = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        h.put("RIFF".toByteArray()).putInt(36 + pcm.size).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(RATE).putInt(RATE * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(pcm.size)
        return h.array() + pcm
    }

    /** Unpacks a voice message into plain 16 kHz samples. The unencrypted copy lives in a pipe and a short-lived file. */
    private suspend fun plain(voice: InputStream, out: OutputStream) = withContext(Dispatchers.IO) {
        val t = File.createTempFile("voice", null, c.cacheDir)
        try {
            voice.use { i -> t.outputStream().use { i.copyTo(it) } }
            val x = MediaExtractor().apply { setDataSource(t.path) }
            val n = (0 until x.trackCount).first { x.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/") }
            x.selectTrack(n)
            val f = x.getTrackFormat(n)
            val codec = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME)!!).apply { configure(f, null, null, 0); start() }
            var rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE); var many = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var at = 0.0
            val info = MediaCodec.BufferInfo()
            var fed = false
            try {
                while (true) {
                    if (!fed) codec.dequeueInputBuffer(10_000).takeIf { it >= 0 }?.let { i -> val s = x.readSampleData(codec.getInputBuffer(i)!!, 0); if (s < 0) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true } else { codec.queueInputBuffer(i, 0, s, x.sampleTime, 0); x.advance() } }
                    val o = codec.dequeueOutputBuffer(info, 10_000)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { rate = codec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE); many = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }
                    if (o < 0) continue
                    val s = codec.getOutputBuffer(o)!!.asShortBuffer()
                    val frames = s.remaining() / many
                    val b = java.io.ByteArrayOutputStream()
                    while (at < frames) { val v = s.get(at.toInt() * many).toInt(); b.write(v and 255); b.write(v shr 8); at += rate.toDouble() / RATE } // every n-th sample is enough for speech
                    at -= frames
                    out.write(b.toByteArray())
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            } finally { codec.release(); x.release() }
        } finally { t.delete() }
    }

    private companion object { const val RATE = 16_000 }
}
