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
import androidx.core.app.Person
import app.relay.calls.Call
import app.relay.calls.PhoneOutside
import app.relay.calls.Seat
import app.relay.calls.Stage
import app.relay.work.Drawn
import app.relay.ui.backupTrouble
import app.relay.work.Backups
import app.relay.work.Face
import app.relay.work.Notifier
import app.relay.work.Rings
import app.relay.work.ShareProvider
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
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
                val who = g.engine.tx { friends().first().id }; var title = ""
                when (what) {
                    "clear" -> { shade.cancelAll(); withContext(Dispatchers.Main) { g.calls.waiting.value = null } }
                    "waiting" -> {
                        val second = Call("second", who, false, false, who, "Contact", null, g.engine.now(), false).also { it.seats += Seat(who, "Contact", null); it.stage = Stage.ASKING }
                        withContext(Dispatchers.Main) { g.calls.waiting.value = second; PhoneOutside(g).waiting(second) }
                    }
                    else -> { Rings.channel(c); val n = if (what in CALLS) call(g, who, what) else every(g, who).first { it.first == what }.second; shade.notify(what, 90, n); title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: "" }
                }
                done.resultData = "shown $what|$title"
            } catch (x: Exception) { x.printStackTrace(); done.resultData = "not shown $what: $x" } finally { done.finish() }
        }
    }

    companion object {
        private val CALLS = listOf("a call rings", "a video call rings", "a call runs")
        /** A call as [PhoneOutside] tells of it. Android takes a running one from a service only, or from what could fill the screen: here nothing serves, so the sample says it could. */
        private suspend fun call(g: Graph, who: String, what: String): Notification {
            val stage = if (what == "a call runs") Stage.ON else Stage.ASKING; val video = what == "a video call rings"
            val c = Call("shown", who, false, false, who, "Host", null, g.engine.now(), video).also { it.seats += Seat(who, "Host", null); it.stage = stage; if (stage == Stage.ON) it.answeredAt = System.currentTimeMillis() - 65_000 }
            return PhoneOutside(g).notification(c, true).also { if (it.fullScreenIntent == null) it.fullScreenIntent = g.notifier.open("home") }
        }

        suspend fun every(g: Graph, who: String): List<Pair<String, Notification>> {
            val notes = g.notifier; val app = g.app; val e = g.engine
            fun go() = notes.open("home")
            val long = "Everybody who wants to walk around the lake on Sunday"
            val words = "The train leaves at seven, so we should be at the station by half past six at the latest. I will bring the tickets and something to eat."
            val face = notes.faces(e, null, who); val group = notes.faces(e, null, "circle", true)
            val shot = Bitmap.createBitmap(900, 600, Bitmap.Config.ARGB_8888).also { Canvas(it).apply { drawColor(0xFF7FA8C9.toInt()); drawRect(0f, 380f, 900f, 600f, Paint().apply { color = 0xFF5B7A4A.toInt() }) } }
            val messages = Notifier.channel(Notifier.MESSAGES, e.settings.value)
            /** As the app makes it: the own lines, and beside them the conversation that Android draws from. */
            suspend fun talk(title: String, dye: Int, f: Face, vararg all: Triple<String?, String, Int>, photo: Boolean = false): Notification {
                val circle = all.any { it.first != null }
                val style = NotificationCompat.MessagingStyle(Person.Builder().setName("You").setKey("me").build()).setConversationTitle(title.takeIf { circle }).setGroupConversation(circle)
                val b = notes.base(messages, title, "").of(dye, f).talk(all.size)
                all.forEachIndexed { n, (name, said, hue) ->
                    val p = Person.Builder().setName(name ?: title).setKey(name ?: who).setIcon(notes.face(e, null, name ?: who)).build()
                    val picture = if (photo && n == all.size - 1) ShareProvider.keep(app, "n-show", "photo.jpg", "image/jpeg") { ByteArrayInputStream(ByteArrayOutputStream().also { shot.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()) } else null
                    notes.apply { style.came(app, said, e.now() - 1000L * (all.size - n), p, picture) }; b.line(name, said, hue)
                }
                if (photo) b.picture(Drawn.photo(app, shot))
                b.setCategory(NotificationCompat.CATEGORY_MESSAGE).setStyle(style)
                b.addAction(NotificationCompat.Action.Builder(R.drawable.ic_reply, "Reply", go()).build()); b.addAction(R.drawable.ic_done_all, "Mark as read", go())
                return b.build()
            }
            return listOf(
                "one message" to talk("Host", 4, face, Triple(null, "Lunch at one?", 4)),
                "a long one" to talk(long, 4, face, Triple(null, words, 4)),
                "a photo" to talk("Host", 4, face, Triple(null, "Look at this", 4), Triple(null, "Photo", 4), photo = true),
                "a group" to talk("Circle", 2, group, Triple("Host", "Who brings the map?", 4), Triple("Guest", "I do", 7), Triple("Host", "And who knows the way? The path is new since the winter", 4), Triple("Player", "நாளைக்கு எத்தனை மணிக்கு?", 1), Triple("Guest", "At nine 👍", 7)),
                "nothing said" to notes.base(messages, app.getString(R.string.app_name), "3 new messages").build(),
                "reaction" to notes.base(Notifier.QUIET, "Host", Notifier.reacted("👍"), sign = R.drawable.ic_mood).of(4, face).brief(Notifier.reacted("👍", whole = false)).build(),
                "missed" to notes.missed("Missed call", "Host").of(4, face).addAction(R.drawable.ic_call, "Call back", go()).build(),
                "missed, with a picture" to notes.missed("Missed video call", "Host").of(4, face).addAction(R.drawable.ic_videocam, "Call back", go()).build(),
                "missed, no name" to notes.missed("Missed call", "").build(),
                "reminder" to notes.plain(Rings.CHANNEL, "Host reminds you").setContentText("Take the tablets").addAction(0, "Done", go()).addAction(0, "In 10 minutes", go()).build(),
                "not sent" to notes.base(Notifier.REMIND, "A scheduled message was not sent", words, sign = R.drawable.ic_schedule).build(),
                "a turn" to notes.base(Notifier.GAMES, "Your turn", "").own("Hemline").build(),
                "the others wait" to notes.base(Notifier.GAMES, "The others are waiting for you at the table", "").own("Hemline").build(),
                "location" to notes.place(false).addAction(R.drawable.ic_stop, "Stop", go()).build(),
                "location off" to notes.place(true).build(),
                "location ended" to notes.placeEnded().build(),
                "sending" to notes.sending(false).setProgress(0, 0, true).build(),
                "a large file" to notes.sending(true).setProgress(0, 0, true).build(),
                "download" to notes.plain(Notifier.QUIET, "Downloading the assistant's model", R.drawable.ic_download).of(4).setContentText("Small, 40 %").setProgress(100, 40, false).addAction(0, "Stop", go()).build(),
                "connection" to notes.link(),
                "locked" to notes.base(Notifier.MISSED, "Missed call", "Host").build().publicVersion,
                "a full Drive" to notes.drive("Google Drive").build(),
                "a backup" to backupTrouble(Backups.Health.ASK, 0).let { (title, said) -> notes.backup(title, said).build() },
                "another cloud" to backupTrouble(Backups.Health.ASK, 0, "Nextcloud").let { (title, said) -> notes.backup(title, said).build() },
                "signed out" to notes.removed().build(),
                "not answered" to notes.unsent(null, "This chat is closed", "You can no longer write in this chat.").build(),
                "a full phone" to notes.unsent(null, "This phone is full", "This phone is full. Free some space, then try again.").build(),
                "connected" to notes.friends(who, "Host").of(4, face).build(),
            )
        }
    }
}
