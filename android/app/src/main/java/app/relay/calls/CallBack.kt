package app.relay.calls

import android.content.Context
import android.content.Intent
import android.net.Uri
import app.relay.Door
import app.relay.MainActivity
import app.relay.core.newId

/**
 * "Call back" from outside the pages, such as from the note of a missed call. The page of the app takes messages from every app on the
 * phone, and a call opens the microphone: so the intent carries a word that lies only in the files of this app, and nothing else rings.
 */
object CallBack {
    private const val ACTION = "app.relay.CALL_BACK"
    private const val VIDEO = "video"
    private const val WORD = "word"

    private fun word(c: Context): String {
        val p = c.getSharedPreferences("callback", Context.MODE_PRIVATE)
        return p.getString(WORD, null) ?: newId().also { p.edit().putString(WORD, it).apply() }
    }

    /** For `PendingIntent.getActivity`: opens the app, through its lock where there is one, and rings [chat] again. */
    fun intent(c: Context, chat: String, video: Boolean): Intent = Intent(c, MainActivity::class.java).setAction(ACTION).setData(Uri.fromParts("call", chat, null))
        .putExtra(VIDEO, video).putExtra(WORD, word(c)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Whom to ring; null when it is something else, comes from somebody else, or is only the way back from the list of recent apps. */
    internal fun from(c: Context, i: Intent): Door.Call? {
        if (i.action != ACTION || i.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0 || i.getStringExtra(WORD) != word(c)) return null
        return i.data?.schemeSpecificPart?.ifEmpty { null }?.let { Door.Call(it, i.getBooleanExtra(VIDEO, false)) }
    }
}
