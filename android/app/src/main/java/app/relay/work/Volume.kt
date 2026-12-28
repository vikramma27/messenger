package app.relay.work

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioManager
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.RingtoneManager
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings.System
import android.util.Log
import app.relay.R
import app.relay.core.Settings
import app.relay.graph
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Base64

/**
 * The four controls of Settings, Volume. Each is a part of what the phone itself allows: 100 is all of it, 0 is silence. The phone's own volumes, its
 * silent mode and Do not disturb hold on top of them, because every sound is played as what it is (a notification, a ringtone, a call, a game).
 */
enum class Heard(val stream: Int, private val its: String) {
    MESSAGES(AudioManager.STREAM_NOTIFICATION, "notification"), RING(AudioManager.STREAM_RING, "ringtone"), VOICES(AudioManager.STREAM_VOICE_CALL, "call"), EFFECTS(AudioManager.STREAM_MUSIC, "media");

    fun of(s: Settings) = when (this) { MESSAGES -> s.messageLoud; RING -> s.ringLoud; VOICES -> s.voiceLoud; EFFECTS -> s.effectLoud }

    /** Why the phone itself lets nothing of this kind be heard now; null when it does. */
    fun hushed(c: Context): String? {
        val audio = c.getSystemService(AudioManager::class.java) ?: return null
        // First: with Do not disturb on, Android may say of itself that it is on silent as well, and that alone would lead to the wrong switch.
        val filter = c.getSystemService(NotificationManager::class.java)?.currentInterruptionFilter ?: 0
        if ((this == MESSAGES || this == RING) && filter > NotificationManager.INTERRUPTION_FILTER_ALL) return "Do not disturb is on. Your phone decides what may be heard."
        val mode = audio.ringerMode
        if (this != VOICES && mode == AudioManager.RINGER_MODE_SILENT) return "Your phone is on silent."
        if (this != VOICES && mode == AudioManager.RINGER_MODE_VIBRATE) return "Your phone is on silent and only vibrates."
        return if (audio.getStreamVolume(stream) == 0) "The $its volume of your phone is at zero." else null
    }
}

object Volume {
    /** The part of a sound that is left at [percent]. An ear hears steps of strength as steps of loudness only when they grow: 50 sounds half as loud. */
    fun part(percent: Int): Float = (percent.coerceIn(0, 100) / 100f).let { it * it }

    /** How strongly one of the app's own small sounds is played now, 0 to 1. Every one of them asks here: nothing is heard while the phone is on silent. */
    fun effects(c: Context): Float =
        if (c.getSystemService(AudioManager::class.java)?.ringerMode != AudioManager.RINGER_MODE_NORMAL) 0f
        else part((c.graph.state.value as? app.relay.Graph.State.Open)?.engine?.settings?.value?.effectLoud ?: 100)
}

/**
 * Quieter copies of notification sounds. Android plays the sound of a channel by itself and knows no loudness for it, so the only way to a quieter one
 * is a quieter sound. The address of a copy says what it is made of and how loud it is, so it can be made again whenever it is missing.
 */
object Softer {
    private const val QUIET = "quiet"
    /** The part of Android that plays the sounds of notifications. */
    private const val PLAYER = "com.android.systemui"
    private const val LONGEST = 20 // seconds; the phone's own list holds whole songs
    private const val PATIENCE = 15_000L

    /** Sound as numbers: 16 bits each, the channels in turn. */
    class Pcm(val data: ByteArray, val rate: Int, val channels: Int)

    /** Tests have no decoder and bring their own. */
    internal val usual: (Context, Uri) -> Pcm? = { c, u ->
        // The phone's own sound: the file it means today first, for the address that always means it opens only where Android has laid a copy of its own.
        val real = if (u == System.DEFAULT_NOTIFICATION_URI) RingtoneManager.getActualDefaultRingtoneUri(c, RingtoneManager.TYPE_NOTIFICATION) else null
        listOfNotNull(real, u).firstNotNullOfOrNull { x -> runCatching { decoded(c, x) }.onFailure { Log.w("quiet", "not decoded: ${it.javaClass.simpleName}") }.getOrNull()?.takeIf { it.data.isNotEmpty() } }
    }
    @Volatile internal var decode = usual

    /** [sound] at [percent] as an address for a channel. At 100 it is the sound itself, and what is silent stays silent. */
    fun at(c: Context, sound: Uri?, percent: Int): Uri? {
        if (sound == null || sound == Uri.EMPTY || percent >= 100) return sound
        // The phone's own sound can become another one at any time; which one this copy was made of stands in its address.
        val which = if (sound == System.DEFAULT_NOTIFICATION_URI) (RingtoneManager.getActualDefaultRingtoneUri(c, RingtoneManager.TYPE_NOTIFICATION) ?: return sound).toString().hash() else "0"
        return Uri.Builder().scheme("content").authority("${c.packageName}.share").appendPath(QUIET).appendPath("${percent.coerceAtLeast(0)}").appendPath(which)
            .appendPath(Base64.getUrlEncoder().withoutPadding().encodeToString(sound.toString().toByteArray())).build()
    }

    /** What a copy was made of; any other sound is itself. */
    fun source(u: Uri?): Uri? = parts(u)?.second ?: u

    /** The strength and the sound in the address of a copy; null: it is none. */
    private fun parts(u: Uri?): Pair<Int, Uri>? {
        val p = u?.takeIf { it.scheme == "content" }?.pathSegments?.takeIf { it.size == 4 && it[0] == QUIET } ?: return null
        val percent = p[1].toIntOrNull()?.takeIf { it in 0..99 } ?: return null
        return runCatching { percent to Uri.parse(String(Base64.getUrlDecoder().decode(p[3]))) }.getOrNull()
    }

    fun isCopy(u: Uri?) = parts(u) != null

    private fun folder(c: Context) = File(c.noBackupFilesDir, QUIET)
    private fun name(u: Uri) = "${u.path.orEmpty().hash()}.wav"
    private fun String.hash() = MessageDigest.getInstance("SHA-256").digest(toByteArray()).joinToString("") { "%02x".format(it) }.take(24)

    /** The file behind the address of a copy, made when it is not there. Throws what Android expects of a file that cannot be opened. */
    @Synchronized fun file(c: Context, u: Uri): File {
        val (percent, sound) = parts(u) ?: throw FileNotFoundException("no sound")
        val f = File(folder(c), name(u))
        if (f.length() > HEAD) return f
        // Silence is a sound too: for a channel without any, a phone that only vibrates would keep still as well.
        val pcm = if (percent == 0) Pcm(ByteArray(1_600), 8_000, 1) else runCatching { decode(c, sound) }.getOrNull()?.takeIf { it.data.isNotEmpty() } ?: throw FileNotFoundException("not readable")
        val part = File(folder(c).apply { mkdirs() }, "${f.name}.part")
        try { part.writeBytes(wav(pcm, Volume.part(percent))); if (!part.renameTo(f)) throw FileNotFoundException("not written") } catch (x: java.io.IOException) { part.delete(); throw x }
        return f
    }

    /** Makes the copy if there is none yet and lets Android read it. False: it cannot be made. Anything that is no copy is ready as it is. */
    fun ready(c: Context, u: Uri?): Boolean {
        if (u == null || !isCopy(u)) return true
        if (runCatching { file(c, u) }.isFailure) return false
        lend(c, u)
        return true
    }

    /** The app keeps its files to itself. This one address may be read by the part of Android that plays it; the leave lasts until the phone starts again. */
    fun lend(c: Context, u: Uri?) { if (u != null && isCopy(u)) runCatching { c.grantUriPermission(PLAYER, u, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }

    /** Copies that no channel plays any more go. */
    fun tidy(c: Context, used: Collection<Uri?>) {
        val keep = used.filterNotNull().filter(::isCopy).map(::name).toSet()
        folder(c).listFiles()?.forEach { if (it.name !in keep) it.delete() }
    }

    /** What Android's own pages call it. */
    fun title(c: Context, u: Uri): String { val x = source(u); return Voice.entries.find { v -> x == Tone.uri(c, v.key, false) }?.title ?: Tone.named(c, x) ?: c.getString(R.string.app_name) }

    private const val HEAD = 44
    /** A sound file with [pcm] at [part] of its strength; at the end it fades out if it was cut there. */
    internal fun wav(pcm: Pcm, part: Float): ByteArray {
        val frame = 2 * pcm.channels; val whole = pcm.data.size / frame; val frames = minOf(whole, LONGEST * pcm.rate); val fade = if (frames < whole) pcm.rate / 3 else 0
        val out = ByteBuffer.allocate(HEAD + frames * frame).order(ByteOrder.LITTLE_ENDIAN); val size = frames * frame
        out.put("RIFF".toByteArray()).putInt(HEAD - 8 + size).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(pcm.channels.toShort())
            .putInt(pcm.rate).putInt(pcm.rate * frame).putShort(frame.toShort()).putShort(16).put("data".toByteArray()).putInt(size)
        val x = ByteBuffer.wrap(pcm.data).order(ByteOrder.nativeOrder()).asShortBuffer()
        for (i in 0 until frames) {
            val k = part * if (frames - i < fade) (frames - i) / fade.toFloat() else 1f
            for (j in 0 until pcm.channels) out.putShort(Math.round(x.get(i * pcm.channels + j) * k).coerceIn(-32_768, 32_767).toShort())
        }
        return out.array()
    }

    /** The phone's own decoder runs through the sound once. Null: this phone cannot read it. */
    private fun decoded(c: Context, sound: Uri): Pcm? {
        val x = MediaExtractor(); var codec: MediaCodec? = null
        try {
            x.setDataSource(c, sound, null)
            val track = (0 until x.trackCount).firstOrNull { x.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: return null
            x.selectTrack(track)
            val format = x.getTrackFormat(track)
            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE); var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT); var float = false
            val d = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!).also { codec = it }
            d.configure(format, null, null, 0); d.start()
            val out = ByteArrayOutputStream(); val info = MediaCodec.BufferInfo(); var fed = false
            val end = SystemClock.elapsedRealtime() + PATIENCE
            while (true) {
                if (SystemClock.elapsedRealtime() > end) return null // a cut sound would stay for ever
                if (!fed) {
                    val i = d.dequeueInputBuffer(5_000)
                    if (i >= 0) {
                        val n = x.readSampleData(d.getInputBuffer(i)!!, 0)
                        if (n < 0) { d.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true } else { d.queueInputBuffer(i, 0, n, x.sampleTime.coerceAtLeast(0), 0); x.advance() }
                    }
                }
                val o = d.dequeueOutputBuffer(info, 5_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = d.outputFormat
                    rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE); channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    float = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                } else if (o >= 0) {
                    if (info.size > 0) {
                        val b = d.getOutputBuffer(o)!!; b.position(info.offset); b.limit(info.offset + info.size); b.order(ByteOrder.nativeOrder())
                        if (float) { val s = b.asFloatBuffer(); val y = ByteBuffer.allocate(s.remaining() * 2).order(ByteOrder.nativeOrder()); while (s.hasRemaining()) y.putShort((s.get() * 32_767).toInt().coerceIn(-32_768, 32_767).toShort()); out.write(y.array()) }
                        else out.write(ByteArray(b.remaining()).also(b::get))
                    }
                    d.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0 || out.size() > (LONGEST + 1) * rate * channels * 2) break
                }
            }
            return Pcm(out.toByteArray(), rate, channels)
        } finally { codec?.let { runCatching { it.stop() }; it.release() }; x.release() }
    }
}
