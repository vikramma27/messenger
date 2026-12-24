package app.relay

import android.app.Notification
import android.app.NotificationManager
import android.graphics.Bitmap
import android.os.Bundle
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import app.relay.calls.Call
import app.relay.calls.PhoneOutside
import app.relay.core.Event
import app.relay.core.FileKind
import app.relay.core.FileRow
import app.relay.core.Later
import app.relay.core.Message
import app.relay.core.Phone
import app.relay.core.Preview
import app.relay.core.Relay
import app.relay.core.Reminder
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.work.Notifier
import app.relay.work.Timers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * What notifications give away, kind by kind, at every level of "Who and what / Who / Nothing", for a chat that is hidden
 * behind the lock and one that is not, and what the locked screen sees (the public version). Then what people know from
 * other messengers: several chats in one summary, pictures, voice lengths, edits and deletions, the own answer, a restart.
 */
@RunWith(RobolectricTestRunner::class)
class NotifyLevelsTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val android get() = app.getSystemService(NotificationManager::class.java)
    private lateinit var relay: Relay
    private lateinit var b: Phone

    @Before fun setUp() {
        relay = Relay()
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
        b = rule.work { relay.join("Host", "host_one") }
        rule.work { befriend(app.phone, b) }
        rule.see("Chats")
    }
    @After fun tearDown() { b.close(); app.phone.close(); relay.close() }

    private fun waitFor(what: String, ok: () -> Boolean) = try { rule.waitUntil(20_000) { rule.waitForIdle(); ok() } } catch (x: Throwable) {
        throw AssertionError("$what. Shown: ${android.activeNotifications.map { it.tag + ": " + it.notification.text() }}", x)
    }

    /** Every piece of text a notification carries, also inside its messages. */
    private fun Notification.text(): String {
        fun all(x: Any?): List<String> = when (x) {
            is CharSequence -> listOf(x.toString())
            is android.app.Person -> listOf(x.name.toString())
            is Bundle -> x.keySet().flatMap { all(@Suppress("DEPRECATION") x.get(it)) }
            is Array<*> -> x.flatMap(::all)
            is Iterable<*> -> x.flatMap(::all)
            else -> emptyList()
        }
        return all(extras).joinToString(" | ")
    }

    private fun shown(tag: String): Notification? = android.activeNotifications.firstOrNull { it.tag == tag && it.id == Notifier.MESSAGE }?.notification
    private fun tagged(start: String): Notification? = android.activeNotifications.firstOrNull { it.tag?.startsWith(start) == true }?.notification

    /**
     * The rule for one notification: a hidden chat shows neither name nor words; "Nothing" neither; "Who" the name only;
     * "Who and what" both, as far as this kind carries them. The locked screen never sees the name or the words.
     */
    private fun check(what: String, n: Notification?, level: Int, hidden: Boolean, words: String, carriesName: Boolean = true, carriesWords: Boolean = true) {
        assertNotNull("$what is shown", n)
        val t = n!!.text()
        val name = !hidden && level != Preview.NOTHING
        val text = !hidden && level == Preview.ALL
        if (name && carriesName) assertTrue("$what at level $level shows the name: $t", t.contains("Host")) else assertFalse("$what at level $level, hidden $hidden: no name in $t", t.contains("Host"))
        if (text && carriesWords) assertTrue("$what at level $level shows the words: $t", t.contains(words)) else assertFalse("$what at level $level, hidden $hidden: no words in $t", t.contains(words))
        if (n.visibility != Notification.VISIBILITY_PUBLIC) {
            val p = n.publicVersion
            assertNotNull("$what has a version for the locked screen", p)
            assertFalse("$what on the locked screen: ${p!!.text()}", p.text().contains("Host") || p.text().contains(words))
        } else assertFalse("$what is public, so it holds nothing: $t", t.contains("Host") || t.contains(words))
    }

    @Test fun everyKindAtEveryLevel() {
        rule.work { app.graph.code.set("2580"); e.tx { put(contact(b.id)!!.copy(favourite = true)) } }
        var round = 0
        for (hidden in listOf(false, true)) for (level in listOf(Preview.ALL, Preview.NAME, Preview.NOTHING)) {
            round++
            val words = "Door code 47$round"
            rule.work { e.save { it.copy(preview = level) }; e.chats.change(b.id) { it.copy(locked = hidden) } }
            android.cancelAll()

            // a message
            rule.work { b.e.chats.send(app.phone.id, words); until("it arrives") { e.dao.latest(b.id, 10).any { it.message.body == words } } }
            if (hidden && level == Preview.NOTHING) { rule.waitForIdle(); assertNull("a hidden chat at Nothing says nothing", shown(b.id)) }
            else { waitFor("the message, round $round") { shown(b.id) != null }; check("message", shown(b.id), level, hidden, words) }

            // a reaction to one of mine
            val mine = Message(guid = "mine-$round", chat = b.id, sender = "me", mine = true, at = e.now(), body = "Plan $round")
            e.events.tryEmit(Event.Reacted(mine, b.id, "👍"))
            waitFor("the reaction, round $round") { shown("r-${b.id}") != null }
            check("reaction", shown("r-${b.id}"), level, hidden, "Plan $round")

            // a new status
            e.events.tryEmit(Event.Story(b.id))
            waitFor("the status, round $round") { shown("s-${b.id}") != null }
            check("status", shown("s-${b.id}"), level, hidden, "never", carriesWords = false)

            // a reminder about a message in the chat
            rule.work { e.tx { put(Reminder(text = "Reminder $words", at = e.now() - 1_000, chat = b.id)) }; Timers.remind(app, e) }
            waitFor("the reminder, round $round") { tagged("m-") != null }
            check("reminder", tagged("m-"), level, hidden, "Reminder $words", carriesName = level == Preview.NAME)

            // a scheduled message that could not go out
            e.events.tryEmit(Event.Stuck(Later(guid = "later-$round", chat = b.id, at = e.now(), body = "Later $words", failed = "blocked")))
            waitFor("the scheduled message, round $round") { tagged("l-") != null }
            check("scheduled message", tagged("l-"), level, hidden, "Later $words", carriesName = false)

            // an incoming call
            val call = Call("call-$round", b.id, false, false, b.id, "Host", null, e.now(), false)
            val ring = rule.work { PhoneOutside(app.graph).notification(call) }
            check("incoming call", ring, level, hidden, "never", carriesWords = false)

            rule.work { e.chats.read(b.id) }
        }
    }

    @Test fun severalChatsInOneSummary() {
        val c = rule.work { relay.join("Guest", "guest_one").also { befriend(app.phone, it) } }
        try {
            for (level in listOf(Preview.ALL, Preview.NAME, Preview.NOTHING)) {
                rule.work { e.save { it.copy(preview = level) } }
                rule.work { b.e.chats.send(app.phone.id, "Bring the map $level"); c.e.chats.send(app.phone.id, "Two tickets $level") }
                waitFor("the summary at $level") { shown(Notifier.SUMMARY) != null && shown(b.id) != null && shown(c.id) != null }
                val s = shown(Notifier.SUMMARY)!!
                assertEquals("2 new messages from 2 chats", s.extras.getString(NotificationCompat.EXTRA_TITLE))
                assertTrue("it is the group's summary", s.flags and Notification.FLAG_GROUP_SUMMARY != 0)
                val t = s.text()
                assertEquals("names at $level: $t", level != Preview.NOTHING, t.contains("Host") && t.contains("Guest"))
                assertEquals("words at $level: $t", level == Preview.ALL, t.contains("Bring the map") && t.contains("Two tickets"))
                assertFalse("not on the locked screen", s.publicVersion!!.text().let { it.contains("Host") || it.contains("Bring") })
                rule.work { e.chats.read(b.id) }
                waitFor("one chat left: no summary") { shown(Notifier.SUMMARY) == null && shown(b.id) == null && shown(c.id) != null }
                rule.work { e.chats.read(c.id) }
                waitFor("all read") { android.activeNotifications.none { it.id == Notifier.MESSAGE && it.tag in setOf(b.id, c.id, Notifier.SUMMARY) } }
            }
        } finally { c.close() }
    }

    @Test fun photosShowSmallVoiceSaysHowLong() {
        val small = java.io.ByteArrayOutputStream().also { Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
        fun arrive(guid: String, file: FileRow) {
            val m = Message(guid = guid, chat = b.id, sender = b.id, mine = false, at = e.now(), read = false)
            rule.work { e.tx { add(m); add(file.copy(message = guid)) } }
            e.events.tryEmit(Event.Incoming(m, false))
        }
        fun lines() = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(shown(b.id)!!)!!.messages
        arrive("photo", FileRow(message = "", kind = FileKind.IMAGE, mime = "image/jpeg", size = 900, key = "k", thumb = small))
        waitFor("the photo") { shown(b.id) != null }
        val photo = lines().single()
        assertEquals("Photo", photo.text.toString())
        assertNotNull("a small picture of the photo", photo.dataUri)

        arrive("once", FileRow(message = "", kind = FileKind.IMAGE, mime = "image/jpeg", size = 900, key = "k", thumb = small, once = true))
        waitFor("the photo to be seen once") { shown(b.id)?.let { lines().size == 2 } == true }
        assertNull("never a picture of what is seen once", lines().last().dataUri)

        arrive("voice", FileRow(message = "", kind = FileKind.VOICE, mime = "audio/ogg", size = 900, key = "k", millis = 12_400))
        waitFor("the voice message") { shown(b.id)?.let { lines().size == 3 } == true }
        assertEquals("Voice message (0:12)", lines().last().text.toString())

        // nothing of the picture when notifications may not show what
        rule.work { e.save { it.copy(preview = Preview.NAME) } }
        arrive("photo2", FileRow(message = "", kind = FileKind.IMAGE, mime = "image/jpeg", size = 900, key = "k", thumb = small))
        waitFor("the second photo") { shown(b.id)?.let { lines().size == 4 } == true }
        assertTrue(lines().all { it.dataUri == null && it.text.toString() == "New message" })
    }

    @Test fun editedDeletedAnsweredAndAfterARestart() {
        rule.work { b.e.chats.send(app.phone.id, "Meet at five"); b.e.chats.send(app.phone.id, "Bring the keys") }
        waitFor("both") { shown(b.id)?.text()?.let { it.contains("Meet at five") && it.contains("Bring the keys") } == true }

        // edited on the other side: the notification says the new words, without a sound
        rule.work { b.e.chats.edit(b.text(app.phone.id).first { it.body == "Meet at five" }, "Meet at six") }
        waitFor("the new words") { shown(b.id)?.text()?.let { it.contains("Meet at six") && !it.contains("Meet at five") } == true }

        // deleted on the other side: it stays for the other message, and says that one was deleted
        rule.work { b.e.chats.delete(listOf(b.text(app.phone.id).first { it.body == "Bring the keys" }), true) }
        waitFor("deleted") { shown(b.id)?.text()?.let { it.contains("Message deleted") && !it.contains("Bring the keys") && it.contains("Meet at six") } == true }

        // the own answer shows in the notification while it is sent
        rule.work { app.graph.notifier.answering(e, b.id, "On my way") }
        val answered = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(shown(b.id)!!)!!.messages.last()
        assertEquals("On my way", answered.text.toString())
        assertNull("written by this person", answered.person)

        // the phone started again: Android forgot it, the app shows it once more
        android.cancelAll()
        rule.work { app.graph.notifier.restore(e) }
        waitFor("shown again") { shown(b.id)?.text()?.contains("Meet at six") == true }

        // read: gone
        rule.work { e.chats.read(b.id) }
        waitFor("read, so gone") { shown(b.id) == null }
    }
}
