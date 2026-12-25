package app.relay.work

import android.content.Context
import android.media.RingtoneManager
import android.net.Uri
import android.provider.Settings.System
import app.relay.R
import app.relay.core.Settings

/** The voices of the app, made by scripts/voices.py: each has a sound for messages and a ringtone. */
enum class Voice(val title: String, val about: String, val dye: Int, val message: Int, val ring: Int) {
    LOOM("Loom", "Plucked strings", 5, R.raw.v_loom, R.raw.r_loom),
    WAGTAIL("Wagtail", "A small bird, tail and all", 2, R.raw.v_wagtail, R.raw.r_wagtail),
    BAMBOO("Bamboo", "A flute of cane", 3, R.raw.v_bamboo, R.raw.r_bamboo),
    RAIN("Rain", "Drops on still water", 4, R.raw.v_rain, R.raw.r_rain),
    POT("Pot", "Hands on a clay pot", 0, R.raw.v_pot, R.raw.r_pot),
    TINES("Tines", "A little music box", 7, R.raw.v_tines, R.raw.r_tines),
    GLASS("Glass", "Bowls that ring for long", 6, R.raw.v_glass, R.raw.r_glass),
    HUSH("Hush", "Soft, for quiet places", 1, R.raw.v_hush, R.raw.r_hush);

    val key = name.lowercase()

    /** How strong the sound is at each moment, 25 times a second, 0 to 1. */
    fun beats(ring: Boolean): FloatArray = BEATS.getValue("${if (ring) "r" else "v"}_$key").map { it.digitToInt(16) / 15f }.toFloatArray()
}

/** What is heard: a voice by its key, the phone's own sound, nothing, or the address of a sound picked on the phone. */
object Tone {
    const val PHONE = "phone"
    const val SILENT = "silent"

    fun voice(tone: String) = Voice.entries.find { it.key == tone }

    /** By name and not by number: Android keeps this address, and the numbers change with every version of the app. */
    fun uri(c: Context, tone: String, ring: Boolean): Uri? = when {
        tone == SILENT -> null
        tone == PHONE -> if (!ring) System.DEFAULT_NOTIFICATION_URI
            else System.DEFAULT_RINGTONE_URI.takeIf { RingtoneManager.getActualDefaultRingtoneUri(c, RingtoneManager.TYPE_RINGTONE) != null } // the phone itself may be set to no ringtone
        tone.startsWith("content:") -> Uri.parse(tone)
        else -> Uri.parse("android.resource://${c.packageName}/raw/${if (ring) "r" else "v"}_${(voice(tone) ?: Voice.LOOM).key}")
    }

    /** A sound picked on this phone may be deleted later, or belong to another phone when a backup comes back. */
    fun readable(c: Context, tone: String) = !tone.startsWith("content:") || runCatching { c.contentResolver.openAssetFileDescriptor(Uri.parse(tone), "r")!!.close() }.isSuccess

    /** It was picked on this phone and is not there any more. One this app merely may not read is another matter: Android itself may still play it. */
    fun gone(c: Context, tone: String): Boolean = tone.startsWith("content:") && try { c.contentResolver.openAssetFileDescriptor(Uri.parse(tone), "r")?.close(); false }
        catch (_: java.io.FileNotFoundException) { true } catch (_: Exception) { false }

    fun title(c: Context, tone: String, ring: Boolean): String = when (tone) {
        SILENT -> "Silent"
        PHONE -> if (ring) "The phone's ringtone" else "The phone's sound"
        else -> voice(tone)?.title ?: named(c, Uri.parse(tone)) ?: "A sound from this phone"
    }

    /** What Android calls a sound; null if it is gone or may not be read. */
    fun named(c: Context, uri: Uri?): String? = uri?.let { runCatching { RingtoneManager.getRingtone(c, it)?.getTitle(c) }.getOrNull() }
}

fun Settings.tone(kind: String) = when (kind) { Notifier.CALLS -> ringTone; Notifier.GROUPS -> groupTone; else -> messageTone }
fun Settings.withTone(kind: String, tone: String) = when (kind) {
    Notifier.CALLS -> copy(ringTone = tone)
    Notifier.GROUPS -> copy(groupTone = tone, groupRound = groupRound + 1)
    else -> copy(messageTone = tone, messageRound = messageRound + 1)
}
