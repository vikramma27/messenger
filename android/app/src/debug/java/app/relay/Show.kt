package app.relay

import android.app.Notification
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.core.app.NotificationCompat
import app.relay.calls.Call
import app.relay.calls.PhoneOutside
import app.relay.calls.Seat
import app.relay.calls.Stage
import app.relay.work.Drawn
import app.relay.work.Face
import app.relay.work.Notifier
import app.relay.work.Rings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Only in the second app for the try-outs and in the tests: every kind of notification with sample words, made by the functions the app itself uses.
 * [what] is one of them, "waiting" a second call during a call, "clear" takes all away. See scripts/device/shade.py.
 */
class Show : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val g = c.graph; val done = goAsync(); val what = i.getStringExtra("what") ?: ""
        val shade = c.getSystemService(NotificationManager::class.java)
        g.scope.launch {
            try {
                val who = g.engine.tx { friends().first().id }
                when (what) {
                    "clear" -> { shade.cancelAll(); withContext(Dispatchers.Main) { g.calls.waiting.value = null } }
                    "waiting" -> {
                        val second = Call("second", who, false, false, who, "Contact", null, g.engine.now(), false).also { it.seats += Seat(who, "Contact", null); it.stage = Stage.ASKING }
                        withContext(Dispatchers.Main) { g.calls.waiting.value = second; PhoneOutside(g).waiting(second) }
                    }
                    else -> { Rings.channel(c); shade.notify("show", 90, every(g, who).first { it.first == what }.second) }
                }
                done.resultData = "shown $what"
            } catch (x: Exception) { x.printStackTrace(); done.resultData = "not shown $what: $x" } finally { done.finish() }
        }
    }

    companion object {
        suspend fun every(g: Graph, who: String): List<Pair<String, Notification>> {
            val notes = g.notifier; val app = g.app; val e = g.engine
            fun go() = notes.open("home")
            val long = "Everybody who wants to walk around the lake on Sunday"
            val words = "The train leaves at seven, so we should be at the station by half past six at the latest. I will bring the tickets and something to eat."
            val face = notes.faces(e, null, who); val group = notes.faces(e, null, "circle", true)
            val shot = Bitmap.createBitmap(900, 600, Bitmap.Config.ARGB_8888).also { Canvas(it).apply { drawColor(0xFF7FA8C9.toInt()); drawRect(0f, 380f, 900f, 600f, Paint().apply { color = 0xFF5B7A4A.toInt() }) } }
            fun talk(title: String, n: Int, dye: Int, f: Face) = notes.base(Notifier.MESSAGES, title, "").of(dye, f).talk(n).also { it.addAction(NotificationCompat.Action.Builder(R.drawable.ic_reply, "Reply", go()).build()); it.addAction(R.drawable.ic_done_all, "Mark as read", go()) }
            return listOf(
                "one message" to talk("Host", 1, 4, face).line(null, "Lunch at one?", 4).build(),
                "a long one" to talk(long, 1, 4, face).line(null, words, 4).build(),
                "a photo" to talk("Host", 2, 4, face).line(null, "Look at this", 4).line(null, "Photo", 4).picture(Drawn.photo(app, shot)).build(),
                "a group" to talk("Circle", 5, 2, group).line("Host", "Who brings the map?", 4).line("Guest", "I do", 7).line("Host", "And who knows the way? The path is new since the winter", 4).line("Player", "நாளைக்கு எத்தனை மணிக்கு?", 1).line("Guest", "At nine 👍", 7).build(),
                "nothing said" to notes.base(Notifier.MESSAGES, app.getString(R.string.app_name), "3 new messages").build(),
                "reaction" to notes.base(Notifier.QUIET, "Host reacted 👍", "Dinner at eight", sign = R.drawable.ic_mood).of(4, face).build(),
                "missed" to notes.missed("Missed call", "Host").of(4, face).addAction(R.drawable.ic_call, "Call back", go()).build(),
                "missed, no name" to notes.missed("Missed call", "").build(),
                "reminder" to notes.plain(Rings.CHANNEL, "Host reminds you").setContentText("Take the tablets").addAction(0, "Done", go()).addAction(0, "In 10 minutes", go()).build(),
                "not sent" to notes.base(Notifier.REMIND, "A scheduled message was not sent", words, sign = R.drawable.ic_schedule).build(),
                "a turn" to notes.base(Notifier.GAMES, "Your turn", "Hemline").build(),
                "location" to notes.base(Notifier.ONGOING, "Sharing your location", "Only with the chat you chose", sign = R.drawable.ic_location_on).of(3).addAction(R.drawable.ic_stop, "Stop", go()).build(),
                "sending" to notes.base(Notifier.ONGOING, "Sending", "Files are on their way", sign = R.drawable.ic_upload).of(4).setProgress(0, 0, true).build(),
                "download" to notes.plain(Notifier.QUIET, "Downloading the assistant's model", R.drawable.ic_download).of(4).setContentText("Small, 40 %").setProgress(100, 40, false).addAction(0, "Stop", go()).build(),
                "connection" to notes.link(),
                "locked" to notes.base(Notifier.MISSED, "Missed call", "Host").build().publicVersion,
                "a full Drive" to notes.base(Notifier.QUIET, "Your Google Drive is nearly full", "Under Storage and data you see what takes the room, and can keep only what you sent.", sign = R.drawable.ic_storage).build(),
            )
        }
    }
}
