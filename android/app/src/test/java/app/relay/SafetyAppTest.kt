package app.relay

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.app.RemoteInput
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.hardware.biometrics.BiometricManager as FingerLock
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkInfo
import androidx.work.WorkManager
import app.relay.core.Chats
import app.relay.core.FileKind
import app.relay.core.Missed
import app.relay.core.Phone
import app.relay.core.Preview
import app.relay.core.Relay
import app.relay.core.Reminder
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.CHAT_SOUND
import app.relay.ui.Page
import app.relay.ui.forwardWords
import app.relay.ui.placeAge
import app.relay.work.LinkService
import app.relay.work.Notifier
import app.relay.work.Timers
import app.relay.work.Voice
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** Hidden chats, notifications and reminders as the person meets them: from outside the app, by touch. */
@RunWith(RobolectricTestRunner::class)
class SafetyAppTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val android get() = app.getSystemService(NotificationManager::class.java)
    private lateinit var relay: Relay
    private lateinit var b: Phone

    @Before fun setUp() {
        relay = Relay()
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
        b = rule.work { relay.join("Contact", "contact_one") }
        rule.work { befriend(app.phone, b) }
        rule.see("Chats")
    }
    @After fun tearDown() { b.close(); app.phone.close(); relay.close() }

    private fun waitFor(what: String, ok: () -> Boolean) = try { rule.waitUntil(20_000) { rule.waitForIdle(); ok() } } catch (x: Throwable) {
        throw AssertionError("$what. Shown: ${shadowOf(android).allNotifications.map { it.text() }}; in the chat: ${e.dao.latest(b.id, 10).map { it.message.body }}; tone: ${e.dao.chat(b.id)?.tone}; channels: ${android.notificationChannels.map { it.id }}", x)
    }

    private fun code(c: String) { c.forEach { rule.tap(it.toString()) }; rule.tap("Continue") }

    /** Every piece of text a notification carries, also inside its messages. */
    private fun Notification.text(): String {
        fun all(x: Any?): List<String> = when (x) {
            is CharSequence -> listOf(x.toString())
            is Bundle -> x.keySet().flatMap { all(@Suppress("DEPRECATION") x.get(it)) }
            is Array<*> -> x.flatMap(::all)
            is Iterable<*> -> x.flatMap(::all)
            else -> emptyList()
        }
        return all(extras).joinToString(" | ")
    }

    private fun Notification.button(name: String) = actions.orEmpty().singleOrNull { it.title.toString() == name }

    /** As the phone does it: the words typed into the notification go to the app with the button's own message. */
    private fun answer(n: Notification, words: String) {
        val a = n.button("Reply")!!
        val i = Intent()
        RemoteInput.addResultsToIntent(a.remoteInputs, i, Bundle().apply { putCharSequence(a.remoteInputs.single().resultKey, words) })
        a.actionIntent.send(app, 0, i)
    }

    @Test fun aMessageIsAnsweredFromTheNotification() {
        assertEquals("as the app comes", Preview.ALL, e.settings.value.preview)
        rule.work { b.e.chats.send(app.phone.id, "Lunch at one?") }
        waitFor("a notification") { shadowOf(android).getNotification(b.id, Notifier.MESSAGE) != null }
        val n = shadowOf(android).getNotification(b.id, Notifier.MESSAGE)
        assertTrue("both buttons", n.button("Reply") != null && n.button("Mark as read") != null)
        answer(n, "Yes, see you there")
        waitFor("the answer is in the chat") { e.dao.latest(b.id, 10).any { it.message.mine && it.message.body == "Yes, see you there" } }
        rule.work { until("it arrives") { b.text(app.phone.id).any { it.body == "Yes, see you there" } } }
        waitFor("answered, so read and gone") { shadowOf(android).getNotification(b.id, Notifier.MESSAGE) == null && e.dao.chat(b.id)!!.unread == 0 }

        // on a full phone the answer cannot be kept: that is the reason given, not that they are no longer a contact
        rule.work { b.e.chats.send(app.phone.id, "And dinner?") }
        waitFor("another one") { shadowOf(android).getNotification(b.id, Notifier.MESSAGE) != null }
        val full = shadowOf(android).getNotification(b.id, Notifier.MESSAGE)
        fun room(on: Boolean) = rule.work { e.db.runInTransaction { e.db.openHelper.writableDatabase.query("PRAGMA max_page_count=" + if (on) 1_000_000 else 1).use { it.moveToFirst() } } }
        room(false)
        answer(full, "A long answer. ".repeat(1_000))
        waitFor("the reason") { shadowOf(android).getNotification("n-${b.id}", Notifier.MESSAGE)?.text()?.contains("This phone is full") == true }
        room(true)
        rule.work { e.chats.read(b.id) }

        // somebody who is no longer a contact cannot be answered, and the person hears about it
        rule.work { b.e.chats.send(app.phone.id, "One more thing") }
        waitFor("the next one") { shadowOf(android).getNotification(b.id, Notifier.MESSAGE) != null }
        val late = shadowOf(android).getNotification(b.id, Notifier.MESSAGE)
        rule.work { e.chats.block(b.id, true) }
        answer(late, "Too late")
        waitFor("said") { shadowOf(android).getNotification("n-${b.id}", Notifier.MESSAGE)?.text()?.contains("no longer write") == true }
        assertTrue(e.dao.latest(b.id, 10).none { it.message.body == "Too late" })
    }

    @Test fun aHiddenChatGivesNothingAwayOutside() {
        rule.work { app.graph.code.set("2580"); e.chats.change(b.id) { it.copy(locked = true) } }
        rule.work { b.e.chats.send(app.phone.id, "The door code is 4711"); until("it arrives") { e.dao.latest(b.id, 10).any { it.message.body.contains("4711") } } }
        waitFor("a notification") { shadowOf(android).getNotification(b.id, Notifier.MESSAGE) != null }
        val n = shadowOf(android).getNotification(b.id, Notifier.MESSAGE)
        assertFalse("neither the words nor the name: ${n.text()}", n.text().contains("4711") || n.text().contains("Contact"))

        // a reaction from a hidden chat: only that there is one, and it goes when the chat is read
        rule.work { e.chats.send(b.id, "Noted") }
        rule.work { until("it arrives") { b.text(app.phone.id).any { it.body == "Noted" } }; b.e.chats.react(b.text(app.phone.id).first { it.body == "Noted" }, "👍") }
        waitFor("the reaction, in the one note of the chat") { shadowOf(android).getNotification(b.id, Notifier.MESSAGE)?.text()?.contains("New message, new reaction") == true }
        assertFalse(shadowOf(android).getNotification(b.id, Notifier.MESSAGE).text().let { it.contains("Contact") || it.contains("Noted") })
        assertEquals("nothing beside it", null, shadowOf(android).getNotification("r-${b.id}", Notifier.MESSAGE))

        // opening it from the notification asks for the code first
        rule.runOnUiThread { rule.activity.door.value = Door.Open("chat/${b.id}") }
        rule.see("Open a hidden chat")
        assertFalse("the chat is not open below the code", rule.words().contains("The door code is 4711"))
        rule.shot("hidden-open-asks")
        code("2580")
        rule.see("The door code is 4711")
        waitFor("read, so gone") { shadowOf(android).getNotification("r-${b.id}", Notifier.MESSAGE) == null && shadowOf(android).getNotification(b.id, Notifier.MESSAGE) == null }
    }

    @Test fun hidingWithoutAnyLockFirstSetsACode() {
        org.robolectric.shadow.api.Shadow.extract<org.robolectric.shadows.ShadowBiometricManager>(app.getSystemService(FingerLock::class.java)).setCanAuthenticate(false)
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setIsDeviceSecure(false)
        assertFalse("the test phone has no screen lock", rule.activity.canLock())
        rule.onAllNodes(hasText("Contact")).onFirst().performTouchInput { longClick() }
        rule.tap("More")
        rule.tap("Hide behind the lock")
        rule.see("Hidden chats need a lock")
        rule.shot("hidden-needs-code")
        assertFalse("nothing hidden yet", e.dao.chat(b.id)!!.locked)
        rule.tap("Choose a code")
        rule.see("Choose a code"); code("369258"); rule.see("The same code again"); code("369258")
        rule.waitUntil(20_000) { rule.waitForIdle(); e.dao.chat(b.id)!!.locked && app.graph.code.on.value }
        rule.see("Hidden. Find it under Hidden chats.")
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Archive(true)) }
        rule.see("Open hidden chats")
        assertFalse(rule.words().contains("Contact"))
    }

    @Test fun remindersTheyCouldNotShowAreToldLater() {
        shadowOf(android).setNotificationsEnabled(false)
        // Due while the app is not on screen: nothing can tell about it before the app comes back, so the state is certain.
        rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        rule.work { e.tx { put(Reminder(text = "Call the Host", at = e.now() - 1_000)) }; Timers.remind(app, e) }
        val r = rule.work { e.tx { reminder(1) } }!!
        assertFalse("not marked done while nobody saw it", r.done)
        assertEquals(Missed.UNTOLD, r.missed)
        rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        rule.see("1 reminder while you were away")
        rule.waitUntil(20_000) { rule.waitForIdle(); e.dao.reminder(1)!!.missed == Missed.TOLD }
        rule.tap("Show")
        rule.see("Call the Host")
        assertTrue(rule.words().contains("Missed"))
        shadowOf(android).setNotificationsEnabled(true)
        rule.work { e.tx { put(Reminder(text = "Water the plants", at = e.now() - 1_000)) }; Timers.remind(app, e) }
        assertTrue("shown, so done", rule.work { e.tx { reminder(2) } }!!.done)
    }

    @Test fun theQuarterHourCheckStaysWithoutTheConnection() {
        LinkService.start(app)
        LinkService.stop(app)
        val w = WorkManager.getInstance(app).getWorkInfosForUniqueWork(LinkService.CHECK).get()
        assertTrue("messages still come every 15 minutes: $w", w.any { it.state == WorkInfo.State.ENQUEUED })
    }

    @Test fun aChatWithASoundOfItsOwn() {
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Sounds(CHAT_SOUND + b.id)) }
        rule.see("The same as all chats")
        rule.shot("sound-per-chat")
        rule.onAllNodes(hasScrollToIndexAction()).onLast().performScrollToIndex(Voice.RAIN.ordinal)
        rule.tap("Use Rain")
        rule.waitUntil(20_000) { rule.waitForIdle(); e.dao.chat(b.id)!!.tone == "rain" }
        val id = "chat.${b.id}."
        assertTrue("its own channel", app.graph.notifier.channelOf(e.dao.chat(b.id)!!, e.settings.value).startsWith(id))
        assertEquals(Uri.parse("android.resource://${app.packageName}/raw/v_rain"), android.notificationChannels.single { it.id.startsWith(id) }.sound)
        rule.tap("The same as all chats")
        waitFor("back to the sound of all chats") { e.dao.chat(b.id)!!.tone.isEmpty() }
        waitFor("its channel gone") { android.notificationChannels.none { it.id.startsWith(id) } }
    }

    @Test fun storageTellsTheTruth() {
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Settings("storage")) }
        rule.see("Free on this phone")
        rule.see("Large files")
        rule.see("Forwarded often")
        rule.shot("storage")
    }

    @Test fun wordsSayOnlyWhatIsAllowed() {
        assertEquals("Reacted 👍 to your message", Notifier.reacted("👍"))
        assertEquals("Contact reacted 👍 to your message", Notifier.reacted("👍", "Contact"))
        assertEquals("Reminder" to "", Timers.reminderWords(Preview.ALL, true, "Contact", "Secret"))
        assertEquals("Reminder" to "Secret", Timers.reminderWords(Preview.ALL, false, "Contact", "Secret"))
        assertEquals("1 photo could not be had and was not forwarded.", forwardWords(Chats.Forwarded(1, mapOf(FileKind.IMAGE to 1))))
        assertNull(forwardWords(Chats.Forwarded(2)))
        assertNull("fresh", placeAge(10 * 60_000, 9 * 60_000))
        assertEquals("Last position 5 minutes ago", placeAge(10 * 60_000, 5 * 60_000))
    }
}
