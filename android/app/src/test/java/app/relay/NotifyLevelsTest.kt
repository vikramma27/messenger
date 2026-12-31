package app.relay

import android.app.Notification
import android.app.NotificationManager
import android.app.RemoteInput
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import android.widget.TextView
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import app.relay.calls.Call
import app.relay.calls.PhoneOutside
import app.relay.core.Event
import app.relay.core.FileKind
import app.relay.core.FileRow
import app.relay.core.Later
import app.relay.core.Meet
import app.relay.core.Message
import app.relay.core.Phone
import app.relay.core.Preview
import app.relay.core.Relay
import app.relay.core.Reminder
import app.relay.core.WakeUp
import app.relay.core.Woken
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.work.Notifier
import app.relay.work.Timers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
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
import org.robolectric.annotation.Config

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

    /** A notification that names a page leads to that page, not to the list of chats. */
    @Test fun whatSpeaksOfAPageLeadsThere() {
        fun way(n: Notification) = shadowOf(n.contentIntent).savedIntent.data.toString()
        val n = app.graph.notifier
        assertEquals("open:backup", way(n.backup("Backups do not run", "The folder is gone.").build()))
        assertEquals("open:storage", way(n.drive("Google Drive").build()))
    }

    /** Every piece of text a notification carries, also inside its messages and in the content that the app draws, small, large and coming down. */
    private fun Notification.text(): String {
        fun all(x: Any?): List<String> = when (x) {
            is CharSequence -> listOf(x.toString())
            is android.app.Person -> listOf(x.name.toString())
            is Bundle -> x.keySet().flatMap { all(@Suppress("DEPRECATION") x.get(it)) }
            is Array<*> -> x.flatMap(::all)
            is Iterable<*> -> x.flatMap(::all)
            else -> emptyList()
        }
        return (all(extras) + drawn(app)).joinToString(" | ")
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

    /** Only the card in the chat changed, and somebody set out for a dinner that had been called off. */
    @Test fun anEventThatIsCalledOffIsTold() {
        val dinner = Meet("Dinner", System.currentTimeMillis() + 86_400_000)
        val m = rule.work { e.save { it.copy(preview = Preview.ALL) }; b.e.chats.sendMeet(e.me.value!!.id, dinner) }
        waitFor("the event") { shown(b.id)?.text()?.contains("Event: Dinner") == true }
        rule.work { e.chats.read(b.id) }
        waitFor("read") { shown(b.id) == null }
        rule.work { b.e.chats.changeMeet(b.e.dao.message(m)!!, dinner.copy(off = true)) }
        waitFor("told") { shown(b.id)?.text()?.contains("Called off: Dinner") == true }
        rule.tap("Host"); rule.see("Host called off \u201cDinner\u201d"); rule.shot("event-called-off")
    }

    /** Only a line in the chat said it: who had been added knew nothing of it, and who asked to come in waited for an admin who knew nothing either. */
    @Test fun beingAddedAndAskingToJoinAreTold() {
        rule.work { e.save { it.copy(preview = Preview.ALL) } }
        val g = rule.work { b.e.chats.createGroup("Circle", listOf(e.me.value!!.id)) }
        waitFor("added") { shown(g)?.text()?.let { "Added you to the group" in it && "Circle" in it } == true }
        val own = rule.work { e.chats.createGroup("Walkers", listOf(b.id)) }
        val c = rule.work { relay.join("Third", "third_one") }
        try {
            rule.work { c.e.joins.ask(e.joins.make(own), "From the school") }
            waitFor("somebody waits") { shown(own)?.text()?.let { "Asks to join the group" in it && "Third" in it } == true }
        } finally { c.close() }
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
            // a hidden chat says "New message" at every level, so that nobody misses a message
            waitFor("the message, round $round") { shown(b.id) != null }; check("message", shown(b.id), level, hidden, words)

            // a reaction to one of mine
            feel("Plan $round")
            waitFor("the reaction, round $round") { shown(b.id)?.text()?.contains("eact") == true }
            check("message with a reaction", shown(b.id), level, hidden, words); assertFalse("never the own words", shown(b.id)!!.text().contains("Plan $round"))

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

    /** Every note that names the person stands there already, and then the chat is hidden: each stays or goes, but none keeps the name or the words. */
    @Test fun hiddenWhileTheNotesStand() {
        val minute = 60_000L
        rule.work { app.graph.code.set("2580"); e.save { it.copy(preview = Preview.ALL) }; e.tx {
            put(WakeUp("wake-1", b.id, e.me.value!!.id, b.id, start = java.time.LocalDate.now().toEpochDay(), at = e.now(), made = e.now(), state = Woken.AWAKE, stateAt = e.now()))
            put(Later(guid = "later-1", chat = b.id, at = e.now(), body = "Door code 47", failed = "blocked"))
            put(Reminder(text = "Door code 47", at = e.now() - minute, chat = b.id))
        } }
        android.cancelAll()
        for (x in listOf(Event.Support(b.id, true), Event.Here(b.id), Event.Listen(b.id, "asked"), Event.Woke("wake-1"), Event.Stuck(rule.work { e.tx { later("later-1")!! } }))) e.events.tryEmit(x)
        rule.work { Timers.remind(app, e); b.e.chats.send(app.phone.id, "Door code 47") }
        for (tag in listOf("n-support-${b.id}", "n-here-${b.id}", "n-listen-${b.id}", "w-wake-1", "l-later-1", b.id)) waitFor("$tag stands") { shown(tag) != null }
        waitFor("the reminder stands") { tagged("m-") != null }
        fun open() = android.activeNotifications.filter { x -> x.notification.text().let { "Host" in it || "Door code" in it } }.map { it.tag }
        assertTrue("before, they say who and what: ${open()}", open().size >= 6)
        rule.work { e.chats.change(b.id) { it.copy(locked = true) } }
        waitFor("no note keeps the name or the words") { open().isEmpty() }
        assertNotNull("a call for support is not lost", shown("n-support-${b.id}")); assertNotNull("nor the reminder", tagged("m-"))
        assertEquals("open:home", shadowOf(shown("n-support-${b.id}")!!.contentIntent).savedIntent.data.toString())
    }

    /** The message comes in the very moment the chat is hidden: whichever was first, the name does not stay. */
    @Test fun hiddenInTheMomentAMessageComes() {
        rule.work { app.graph.code.set("2580"); e.save { it.copy(preview = Preview.ALL) } }
        app.graph.notifier.before = { chat -> if (chat == b.id) { app.graph.notifier.before = null; e.chats.change(b.id) { it.copy(locked = true) }; delay(1_500) } } // hidden after the note was made up and before Android has it
        rule.work { b.e.chats.send(app.phone.id, "Door code 47") }
        waitFor("the note stands without the name") { shown(b.id)?.text()?.let { "Host" !in it && "Door code" !in it } == true }
    }

    /** This person writes [words], and the other one touches [sign] under it. Gives back which message it is. */
    private fun feel(words: String, sign: String = "👍"): String = rule.work { e.chats.send(b.id, words).also { g -> until("there") { b.e.dao.message(g) != null }; b.e.chats.react(b.e.dao.message(g)!!, sign) } }
    /** All notes that stand there of the chat with the other one: tags. */
    private fun beside() = android.activeNotifications.filter { it.id == Notifier.MESSAGE && it.tag?.endsWith(b.id) == true }.map { it.tag }
    private fun lines() = shown(b.id)?.let { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(it) }?.messages.orEmpty().map { it.text.toString() }

    /** Whoever looked over a shoulder read in the note of a reaction what this person had written. It says that there is one, and to a message. */
    @Test fun aReactionNeverShowsTheOwnMessage() {
        rule.work { app.graph.code.set("2580") }
        for (hidden in listOf(false, true)) for (level in listOf(Preview.ALL, Preview.NAME, Preview.NOTHING)) {
            rule.work { e.save { it.copy(preview = level) }; e.chats.change(b.id) { it.copy(locked = hidden) } }
            val words = "My own words $hidden $level"; feel(words)
            waitFor("told") { shown("r-${b.id}") != null }; val n = shown("r-${b.id}")!!
            check("reaction", n, level, hidden, words, carriesWords = false)
            fun says(k: String) = n.extras.getCharSequence(k)?.toString().orEmpty()
            assertEquals(if (hidden || level == Preview.NOTHING) "New reaction" to "" else "Host" to "Reacted 👍 to your message", says(Notification.EXTRA_TITLE) to says(Notification.EXTRA_TEXT))
            assertEquals("the locked screen", "New reaction", n.publicVersion.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
            rule.work { e.chats.read(b.id) }; waitFor("read, so gone") { beside().isEmpty() }
        }
        // In a group the title is the group, so the line says who it was.
        rule.work { e.save { it.copy(preview = Preview.ALL) } }
        val g = rule.work { e.chats.createGroup("Circle", listOf(b.id)).also { g -> until("there") { b.e.dao.chat(g) != null } } }
        rule.work { val m = e.chats.send(g, "Words for the circle"); until("there") { b.e.dao.message(m) != null }; b.e.chats.react(b.e.dao.message(m)!!, "❤️") }
        waitFor("told in the group") { shown("r-$g") != null }
        assertTrue(shown("r-$g")!!.text(), shown("r-$g")!!.text().let { "Circle" in it && "Host reacted ❤️ to your message" in it && "Words for" !in it })
    }

    /** A reaction stood beside the messages of the same person, as a second note. Whatever comes from one person is one note, in its order. */
    @Test fun oneNoteForOnePerson() {
        rule.work { e.save { it.copy(preview = Preview.ALL) } }
        fun writes(x: String) = rule.work { b.e.chats.send(app.phone.id, x).also { until("it arrives") { e.dao.latest(b.id, 20).any { m -> m.message.body == x } } } }
        val said = "Reacted 👍 to your message"
        val one = feel("Mine, the first"); waitFor("the first reaction") { shown("r-${b.id}") != null }
        feel("Mine, the second"); waitFor("two in one note") { shown("r-${b.id}")?.text()?.contains("2 new reactions to your messages") == true }; assertEquals(listOf("r-${b.id}"), beside())
        // words join them
        val w = writes("Lunch at one?"); waitFor("the words, and what was there before them") { lines() == listOf(said, said, "Lunch at one?") }
        waitFor("one note") { beside() == listOf(b.id) }; assertEquals("only messages are counted", 1, shown(b.id)!!.number)
        // a reaction joins the words, without a sound of its own
        val last = feel("Mine, the third"); waitFor("after them") { lines() == listOf(said, said, "Lunch at one?", said) }; assertEquals(listOf(b.id), beside())
        assertTrue("the note does not ring for it", shown(b.id)!!.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
        // taken back, and changed
        rule.work { b.e.chats.react(b.e.dao.message(last)!!, null) }; waitFor("taken back") { lines() == listOf(said, said, "Lunch at one?") }
        rule.work { b.e.chats.react(b.e.dao.message(one)!!, "❤️") }; waitFor("changed: one line, with its last sign") { lines().sorted() == listOf("Lunch at one?", said, "Reacted ❤️ to your message").sorted() }
        rule.work { b.e.chats.react(b.e.dao.message(one)!!, null) }; waitFor("the other one stays") { lines() == listOf(said, "Lunch at one?") }
        // the app was ended meanwhile: what stands there says it itself
        rule.work { delay(2_100) }; for (k in listOf("began", "given", "rang")) (Notifier::class.java.getDeclaredField(k).apply { isAccessible = true }.get(app.graph.notifier) as MutableMap<*, *>).clear()
        val more = writes("By the lake"); waitFor("still in it") { lines() == listOf(said, "Lunch at one?", "By the lake") }
        // the words are gone, not read: the reaction stands on, by itself
        rule.work { e.chats.delete(listOf(w, more).map { e.dao.message(it)!! }, false) }
        waitFor("the reaction alone") { beside() == listOf("r-${b.id}") }; assertTrue(shown("r-${b.id}")!!.text().contains(said))
        rule.work { e.chats.read(b.id) }; waitFor("read") { beside().isEmpty() }
        // what was read once does not come again with the next message
        writes("Later"); waitFor("only the new one") { lines() == listOf("Later") }
    }

    /** Three messages in a row rang and came down three times. The first one rings, the next ones join it; after a moment the chat may ring again. */
    @Test fun messagesInARowRingOnce() {
        fun writes(x: String) { rule.work { b.e.chats.send(app.phone.id, x) }; waitFor(x) { lines().lastOrNull() == x } }
        fun joins() = shown(b.id)!!.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0
        fun mute() = shown(b.id)!!.groupAlertBehavior == Notification.GROUP_ALERT_SUMMARY
        rule.work { e.save { it.copy(preview = Preview.ALL) } }
        writes("Are you there"); assertFalse("the first one rings", joins() || mute())
        rule.work { b.e.chats.send(app.phone.id, "I have the tickets"); b.e.chats.send(app.phone.id, "Call me back") }; waitFor("all three") { lines().size == 3 }
        assertTrue("they join it", joins()); assertFalse("and do not send away what hangs down", mute())
        assertEquals(listOf("Are you there", "I have the tickets", "Call me back"), lines()); assertEquals(listOf(b.id), beside()); assertEquals(3, shown(b.id)!!.number)
        rule.work { delay(Notifier.ROW + 200) }; writes("Hello?"); assertFalse("after a moment it rings again", joins() || mute())
        rule.work { e.chats.read(b.id) }; waitFor("read") { beside().isEmpty() }; writes("One more"); assertFalse("a new note rings at once", joins() || mute())
    }

    /** The list of what is new was drawn up a moment before the status came, and is looked at a moment after its notification was shown. */
    @Test fun aListFromAMomentAgoTakesNothingAway() {
        rule.work { e.tx { put(contact(b.id)!!.copy(favourite = true)) }; b.e.chats.postStory("Good morning", 0, null, 24, emptySet()) }
        waitFor("the status") { shown("s-${b.id}") != null }
        var looks = 0
        rule.work { app.graph.notifier.only("s-", flow { emit(if (looks++ == 0) emptyList() else listOf(b.id)) }) }
        assertEquals("it looked twice", 2, looks)
        assertNotNull("the notification is still there", shown("s-${b.id}"))
        rule.work { app.graph.notifier.only("s-", flowOf(emptyList())) }
        assertNull("without a reason it goes", shown("s-${b.id}"))
    }

    /** A notification goes when its reason has gone, whatever took it away. */
    @Test fun aNotificationGoesWithItsReason() {
        rule.work { e.save { it.copy(preview = Preview.ALL) }; e.tx { put(contact(b.id)!!.copy(favourite = true)) } }
        val me = app.phone.id
        // a reaction taken back; a later one of somebody else would have stayed
        val g = rule.work { e.chats.send(b.id, "Dinner at eight").also { g -> until("there") { b.e.dao.message(g) != null } } }
        rule.work { b.e.chats.react(b.e.dao.message(g)!!, "👍") }; waitFor("the reaction") { shown("r-${b.id}") != null }
        assertEquals("the locked screen says what it is", "New reaction", shown("r-${b.id}")!!.publicVersion.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        rule.work { b.e.chats.react(b.e.dao.message(g)!!, null) }; waitFor("it goes with the reaction") { shown("r-${b.id}") == null }
        // a status that was seen, and one that was deleted
        rule.work { b.e.chats.postStory("Good morning", 0, null, 24, emptySet()) }; waitFor("the status") { shown("s-${b.id}") != null }
        assertTrue("it goes by itself with the status", shown("s-${b.id}")!!.timeoutAfter in 1..24 * 3_600_000L)
        assertEquals("New status", shown("s-${b.id}")!!.publicVersion.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        rule.work { e.tx { storiesOf(b.id, e.now()).forEach { storySeen(it.guid) } } }; waitFor("it goes when it is seen") { shown("s-${b.id}") == null }
        // a contact request that is answered in the app
        val c = rule.work { relay.join("Guest", "guest_one") }
        try {
            rule.work { c.e.chats.ask(me, "Local User", "local_user", note = "It is me") }
            waitFor("the request") { shown("a-${c.id}") != null }
            rule.work { e.chats.answer(c.id, true) }; waitFor("it goes when it is answered") { shown("a-${c.id}") == null }
        } finally { c.close() }
        // a scheduled message that could not go out, and is thrown away
        rule.work { e.tx { val l = Later(guid = "late", chat = b.id, at = e.now(), body = "Too late", failed = "blocked"); put(l); after { e.events.tryEmit(Event.Stuck(l)) } } }
        waitFor("the scheduled message") { shown("l-late") != null }
        rule.work { e.tx { dropLater("late") } }; waitFor("it goes with the message") { shown("l-late") == null }
        // a missed call, and then a call back
        app.graph.notifier.show("m-${b.id}", app.graph.notifier.base(Notifier.MISSED, "Missed call", "Host"))
        waitFor("the missed call") { shown("m-${b.id}") != null }
        rule.runOnUiThread { PhoneOutside(app.graph).outgoing(Call("back", b.id, false, true, me, "Host", null, e.now(), false)) }
        waitFor("nobody is missed any more") { shown("m-${b.id}") == null }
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
                assertEquals("both chats and their summary belong together", setOf(Notifier.GROUP), setOf(s.group, shown(b.id)!!.group, shown(c.id)!!.group))
                val t = s.text()
                assertEquals("names at $level: $t", level != Preview.NOTHING, t.contains("Host") && t.contains("Guest"))
                assertEquals("words at $level: $t", level == Preview.ALL, t.contains("Bring the map") && t.contains("Two tickets"))
                assertFalse("not on the locked screen", s.publicVersion!!.text().let { it.contains("Host") || it.contains("Bring") })
                rule.work { e.chats.read(b.id) }
                waitFor("one chat is read") { shown(b.id) == null && shown(c.id) != null }
                // Android would take the other chat away together with the head of the group, and draws no head for a single one.
                assertEquals("1 new message", shown(Notifier.SUMMARY)?.extras?.getString(NotificationCompat.EXTRA_TITLE))
                rule.work { e.chats.read(c.id) }
                waitFor("all read") { android.activeNotifications.none { it.id == Notifier.MESSAGE && it.tag in setOf(b.id, c.id, Notifier.SUMMARY) } }
                assertEquals("no head of a group is left", emptyList<String>(), android.activeNotifications.filter { it.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0 }.map { it.tag })
            }
        } finally { c.close() }
    }

    /** "Reply" as a person uses it: the words go, they stand in the note once, it goes after a moment, and neither another chat nor what came meanwhile goes with it. */
    @Test fun answeredInTheNote() {
        fun Notification.last() = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(this)!!.messages.last().text.toString()
        fun answer(words: String) {
            val a = shown(b.id)!!.actions.first { it.title == "Reply" }
            val fill = Intent().also { RemoteInput.addResultsToIntent(a.remoteInputs, it, Bundle().apply { putCharSequence(a.remoteInputs.single().resultKey, words) }) }
            rule.runOnUiThread { a.actionIntent.send(app, 0, fill) }
        }
        val c = rule.work { relay.join("Guest", "guest_one").also { befriend(app.phone, it) } }
        try {
            app.graph.notifier.stays = 8_000 // long enough to be seen here
            rule.work { c.e.chats.send(app.phone.id, "Two tickets"); b.e.chats.send(app.phone.id, "Lunch at one?") }
            waitFor("both chats") { shown(b.id) != null && shown(c.id) != null && shown(Notifier.SUMMARY) != null }
            answer("On my way")
            waitFor("the own answer") { shown(b.id)?.last() == "On my way" }
            waitFor("it is read here") { rule.work { e.tx { chat(b.id)!!.unread } } == 0 }
            assertEquals("Android has to let it go later", "On my way", shown(b.id)?.last())
            waitFor("it arrives") { rule.work { b.text(app.phone.id) }.any { it.body == "On my way" } }
            waitFor("then the note goes") { shown(b.id) == null }
            assertNotNull("the other chat stays", shown(c.id)); assertNotNull("and the head with it", shown(Notifier.SUMMARY))

            // Two answers in a row: both stand there, and the end of the first does not take the note away under the second.
            rule.work { b.e.chats.send(app.phone.id, "Who comes") }; waitFor("a question") { shown(b.id)?.last() == "Who comes" }
            val question = shown(b.id)!!
            answer("I do"); waitFor("the first answer") { shown(b.id)?.last() == "I do" && rule.work { e.tx { chat(b.id)!!.unread } } == 0 }
            rule.work { delay(5_000) }; answer("And Guest")
            waitFor("the second answer under the first") { shown(b.id)?.let { n -> NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)!!.messages.map { it.text.toString() } }?.takeLast(3) == listOf("Who comes", "I do", "And Guest") }
            rule.work { delay(4_500) } // the time of the first is over, that of the second is not
            assertEquals("the second has its time, too", "And Guest", shown(b.id)?.last())
            waitFor("both arrive") { rule.work { b.text(app.phone.id) }.map { it.body }.containsAll(listOf("I do", "And Guest")) }
            waitFor("then it goes") { shown(b.id) == null }

            // Something changes in the chat while the answer is on its way and nothing is read yet: the note is made anew with the answer.
            rule.work { b.e.chats.send(app.phone.id, "How many") }; waitFor("one more question") { shown(b.id)?.last() == "How many" }
            val going = CompletableDeferred<Unit>(); app.graph.scope.launch { app.graph.notifier.answering(e, b.id, "Four") { going.await(); e.chats.read(b.id) } }
            waitFor("this answer") { shown(b.id)?.last() == "Four" }; val before = shown(b.id)!!.`when`
            e.events.tryEmit(Event.Quiet(b.id)); rule.work { delay(2_000) }
            assertEquals("the answer is still there", "Four", shown(b.id)?.last()); assertTrue("made anew", shown(b.id)!!.`when` > before)
            going.complete(Unit); waitFor("read, and gone") { shown(b.id) == null }

            // The app was ended before the note went: the next start takes it away, and leaves what is unread.
            android.notify(b.id, Notifier.MESSAGE, question)
            rule.work { app.graph.notifier.left(e) }
            waitFor("nothing unread, so gone") { shown(b.id) == null }; assertNotNull("this is unread", shown(c.id))

            rule.work { b.e.chats.send(app.phone.id, "Where") }; waitFor("a new one") { shown(b.id)?.last() == "Where" }
            answer("By the lake"); waitFor("answered and read") { shown(b.id)?.last() == "By the lake" && rule.work { e.tx { chat(b.id)!!.unread } } == 0 }
            rule.work { b.e.chats.send(app.phone.id, "Bring bread") }; waitFor("something new meanwhile") { shown(b.id)?.last() == "Bring bread" }
            rule.work { delay(9_500) }
            assertEquals("nobody has read this", "Bring bread", shown(b.id)?.last())
        } finally { c.close() }
    }

    /** Android fits a picture whole into the notification: of a page twenty times as tall as wide a thin strip was left. Its upper part goes there now; a usual photo goes whole. */
    /** And none may be so tall that Android has no room left for the line above it: on a coarse screen "Photo", or the words sent along, were gone. */
    @Test fun ofAVeryTallPictureTheUpperPartShows() {
        val dp = app.resources.displayMetrics.density
        fun jpeg(w: Int, h: Int) = java.io.ByteArrayOutputStream().also { o -> Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b -> Canvas(b).apply { drawColor(Color.BLUE); clipRect(0, 0, w, h / 10); drawColor(Color.RED) } }.compress(Bitmap.CompressFormat.JPEG, 90, o) }.toByteArray()
        fun arrive(guid: String, w: Int, h: Int): Bitmap {
            val m = Message(guid = guid, chat = b.id, sender = b.id, mine = false, at = e.now(), read = false); val before = shown(b.id)?.let { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(it)!!.messages.last().dataUri }
            rule.work { e.tx { add(m); add(FileRow(message = guid, kind = FileKind.IMAGE, mime = "image/jpeg", size = 900, key = "k", thumb = jpeg(w, h))) } }; e.events.tryEmit(Event.Incoming(m, false))
            fun uri() = shown(b.id)?.let { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(it)!!.messages.last().dataUri }
            waitFor("the picture of $guid") { uri().let { it != null && it != before } }
            // The pipe between two apps is a file here, and a reader who comes too early finds it empty; on a phone he waits.
            return listOf(500L, 2_000L, 6_000L).firstNotNullOf { wait -> app.contentResolver.openInputStream(uri()!!)!!.use { Thread.sleep(wait); BitmapFactory.decodeStream(it) } }
        }
        val tall = arrive("page", 60, 1200)
        assertTrue("a shape that can be seen: ${tall.width} x ${tall.height}", tall.height <= tall.width * 3 / 2 && tall.width >= 30)
        assertTrue("its upper part", Color.red(tall.getPixel(tall.width / 2, tall.height / 2)) > 200)
        val usual = arrive("photo", 360, 800); assertEquals("a usual photo goes whole", 360 / 800f, usual.width / usual.height.toFloat(), 0.01f)
        for ((name, p) in listOf("page" to tall, "photo" to usual, "large" to arrive("large", 1440, 1920))) assertTrue("$name leaves room for the words above it: ${p.height / dp} dp", p.height in (100 * dp).toInt()..(140 * dp).toInt() + 1)
        // Before the photo itself is here only its tiny preview is, and Android draws it dot for dot: a speck under the word "Photo".
        for ((name, w, h) in listOf(Triple("preview", 40, 30), Triple("strip", 5, 140), Triple("wide", 60, 12))) {
            val p = arrive(name, w, h); assertTrue("$name can be seen: ${p.width / dp} x ${p.height / dp} dp", p.width >= 95 * dp && p.height >= 47 * dp && p.height <= 140 * dp + 1)
        }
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
        val (said, photo) = lines()
        assertEquals("Android shows no words beside a picture, so they stand before it", listOf("Photo", null), listOf(said.text.toString(), said.dataUri))
        assertEquals("Photo", photo.text.toString())
        assertNotNull("a small picture of the photo", photo.dataUri)

        arrive("once", FileRow(message = "", kind = FileKind.IMAGE, mime = "image/jpeg", size = 900, key = "k", thumb = small, once = true))
        waitFor("the photo to be seen once") { shown(b.id)?.let { lines().size == 3 } == true }
        assertNull("never a picture of what is seen once", lines().last().dataUri)

        arrive("voice", FileRow(message = "", kind = FileKind.VOICE, mime = "audio/ogg", size = 900, key = "k", millis = 12_400))
        waitFor("the voice message") { shown(b.id)?.let { lines().size == 4 } == true }
        assertEquals("Voice message (0:12)", lines().last().text.toString())

        // nothing of the picture when notifications may not show what
        rule.work { e.save { it.copy(preview = Preview.NAME) } }
        arrive("photo2", FileRow(message = "", kind = FileKind.IMAGE, mime = "image/jpeg", size = 900, key = "k", thumb = small))
        waitFor("the second photo, without a picture") { shown(b.id)?.let { lines().size == 4 } == true && lines().all { it.dataUri == null && it.text.toString() == "New message" } }
    }

    /** Somebody who cannot see the picture still learns what came: in the small note, in the large one and in the one that comes down, in what Android builds of them, in the words of the chat list. */
    @Config(sdk = [30, 31, 36]) @Test fun whatCameIsSaidInWords() {
        val small = java.io.ByteArrayOutputStream().also { Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
        fun file(kind: Int, once: Boolean = false, millis: Long = 0, thumb: ByteArray? = small) = FileRow(message = "", kind = kind, mime = "x/y", size = 900, name = "plan.pdf", key = "k", thumb = thumb, once = once, millis = millis)
        val came = listOf(
            Triple("one photo", "Photo", listOf("" to file(FileKind.IMAGE))),
            Triple("three photos in one message", "Photo", List(3) { "" to file(FileKind.IMAGE) }), Triple("three photos one by one", "Photo", List(3) { "" to file(FileKind.IMAGE) }),
            Triple("a photo with words", "Look at this", listOf("Look at this" to file(FileKind.IMAGE))),
            Triple("a video", "Video", listOf("" to file(FileKind.VIDEO, millis = 9_000))),
            Triple("a voice message", "Voice message (0:12)", listOf("" to file(FileKind.VOICE, millis = 12_400, thumb = null))),
            Triple("a file", "Document", listOf("" to file(FileKind.FILE, thumb = null))),
            Triple("a photo to be seen once", "Photo", listOf("" to file(FileKind.IMAGE, once = true, thumb = null))))
        fun RemoteViews.seen(): List<String> = open(app).let { top ->
            // as Android's panel does it, with the most a large note may have: without a height the lines of a conversation find no room and hide
            val d = app.resources.displayMetrics.density
            repeat(2) { top.measure(View.MeasureSpec.makeMeasureSpec((380 * d).toInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec((358 * d).toInt(), View.MeasureSpec.AT_MOST)); top.layout(0, 0, top.measuredWidth, top.measuredHeight) }
            top.all().filterIsInstance<TextView>().filter { it.width > 0 && it.height > 0 }.map { it.text.toString() }
        }
        for ((what, words, all) in came) {
            val one = what.endsWith("in one message")
            val rows = all.mapIndexed { i, (body, f) -> Message(guid = if (one) what else "$what $i", chat = b.id, sender = b.id, mine = false, at = e.now(), body = body, read = false) to f }
            rule.work { e.tx { rows.distinctBy { it.first.guid }.forEach { add(it.first) }; rows.forEach { (m, f) -> add(f.copy(message = m.guid)) } } }
            rows.distinctBy { it.first.guid }.forEach { (m, _) -> e.events.tryEmit(Event.Incoming(m, false)) }
            waitFor(what) { shown(b.id)?.number == if (one) 1 else all.size }
            val n = shown(b.id)!!; val build = Notification.Builder.recoverBuilder(app, n)
            for ((size, v) in listOf("small" to build.createContentView(), "large" to build.createBigContentView(), "coming down" to build.createHeadsUpContentView())) {
                val seen = v.seen()
                assertTrue("$what, $size, Android ${Build.VERSION.SDK_INT}: $seen", seen.any { it == words })
            }
            rule.work { e.chats.read(b.id) }; waitFor("$what is read") { shown(b.id) == null }
        }
    }

    @Test fun editedDeletedAnsweredAndAfterARestart() {
        rule.work { b.e.chats.send(app.phone.id, "Meet at five"); b.e.chats.send(app.phone.id, "Bring the keys") }
        waitFor("both") { shown(b.id)?.text()?.let { it.contains("Meet at five") && it.contains("Bring the keys") } == true }

        // edited on the other side: the notification says the new words, without a sound
        rule.work { b.e.chats.edit(b.text(app.phone.id).first { it.body == "Meet at five" }, "Meet at six") }
        waitFor("the new words") { shown(b.id)?.text()?.let { it.contains("Meet at six") && !it.contains("Meet at five") } == true }

        // deleted on the other side: its words go, the notification stays for the other message
        rule.work { b.e.chats.delete(listOf(b.text(app.phone.id).first { it.body == "Bring the keys" }), true) }
        waitFor("deleted") { shown(b.id)?.text()?.let { !it.contains("Bring the keys") && it.contains("Meet at six") } == true }

        // the own answer shows in the notification while it is sent
        var now: Notification? = null
        app.graph.notifier.stays = 0
        rule.work { app.graph.notifier.answering(e, b.id, "On my way") { now = shown(b.id) } }
        val answered = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(now!!)!!.messages.last()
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
