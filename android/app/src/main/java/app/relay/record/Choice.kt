package app.relay.record

import app.relay.core.Recorded
import app.relay.core.Settings

/** Whether a call with this chat is recorded by itself. "Never" for a person always counts; "Always" counts unless recording is off altogether. A hidden chat is recorded only when it was chosen itself. */
fun Settings.records(chat: String, video: Boolean, hidden: Boolean = false): Boolean {
    val own = (if (video) recordVideoOf else recordVoiceOf)[chat]
    return when (if (video) recordVideo else recordVoice) { Recorded.EVERY -> own ?: !hidden; Recorded.CHOSEN -> own == true; else -> false }
}

/** The choice for one person or group. Who says "always" for somebody while recording is off means "only for them": the general choice follows. */
fun Settings.recording(chat: String, video: Boolean, choice: Boolean?): Settings {
    val all = (if (video) recordVideoOf else recordVoiceOf).let { if (choice == null) it - chat else it + (chat to choice) }
    val general = (if (video) recordVideo else recordVoice).let { if (choice == true && it == Recorded.NEVER) Recorded.CHOSEN else it }
    return if (video) copy(recordVideoOf = all, recordVideo = general) else copy(recordVoiceOf = all, recordVoice = general)
}

const val DAY = 86_400_000L
/** Is this recording old enough to be cleared away? Starred ones never are. */
fun Settings.clears(startedAt: Long, star: Boolean, now: Long) = recordKeep > 0 && !star && now - startedAt > recordKeep * DAY
