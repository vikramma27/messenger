package app.relay

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Bond
import app.relay.core.Chat
import app.relay.core.ChatKind
import app.relay.core.Invite
import app.relay.core.Phone
import app.relay.core.Refused
import app.relay.core.Relay
import app.relay.core.Reminder
import app.relay.core.ServerRef
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.explain
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File

/** The first minutes of a new person, and all that can come in between: a name that is taken, no network, a wrong link, the app ended half way. */
@RunWith(RobolectricTestRunner::class)
class StartEdgesTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private lateinit var relay: Relay
    private lateinit var other: Phone

    @Before fun setUp() { relay = Relay(); other = runBlocking { relay.join("Contact", "contact_one") }; app.graph.home = relay.door(); rule.see("Begin") }
    @After fun tearDown() { other.close(); app.phone.close(); relay.close() }

    private fun mark(handle: String) { rule.tap("Begin"); rule.see("Make your mark"); rule.write("Your name", "Local User"); rule.write("Handle", handle) }
    private fun opens(link: String) = rule.arrives(Intent(Intent.ACTION_VIEW, link.toUri(), app, MainActivity::class.java))

    @Test fun aHandleThatIsTakenIsSaidAndAnotherOneGoes() {
        mark("contact_one")
        rule.tap("Continue")
        rule.see("That handle is taken")
        rule.shot("start-handle-taken")
        assertNull("nothing was made", e.me.value)
        rule.write("Handle", "local_user_two")
        rule.gone("That handle is taken. Try another.")
        rule.tap("Continue")
        rule.see("Let it reach you")
        assertEquals("local_user_two", e.me.value!!.handle)
    }

    @Test fun withoutAConnectionNothingIsLostAndTheSecondTryWorks() {
        mark("local_user")
        relay.down()
        rule.tap("Continue")
        rule.see("No connection to the service")
        rule.shot("start-no-connection")
        assertNull(e.me.value)
        assertTrue("what was typed is still there: ${rule.words()}", "local_user" in rule.words() && "Local User" in rule.words())
        relay.up()
        rule.tap("Continue")
        rule.see("Let it reach you", 60)
        assertEquals("local_user", e.me.value!!.handle)
    }

    /** A reminder that came with a backup, or whose alarm Android dropped when the app was stopped by force: it has its alarm as soon as the app runs. */
    @Test fun aReminderHasItsAlarmAgainWhenTheAppStarts() {
        val at = System.currentTimeMillis() + 3 * 3_600_000L
        rule.work { e.tx { put(Reminder(text = "Water the plants", at = at)) } }
        fun next() = shadowOf(app.getSystemService(android.app.AlarmManager::class.java)).scheduledAlarms.minOfOrNull { it.triggerAtMs } ?: 0L
        assertEquals(0L, next())
        rule.work { e.account.join(relay.door(), "local_user", "Local User") }
        rule.holds("the alarm is set") { next() == at }
    }

    /** Signed out of one account, whose chats are still here, and now a new one: they must not end up together. */
    @Test fun theChatsOfAnotherAccountAreErasedBeforeANewOneBegins() {
        rule.work { e.tx { put(Chat("somebody-of-before", ChatKind.DIRECT, lastAt = 1)) } }
        mark("local_user")
        rule.tap("Continue")
        rule.see("The chats of another account are here")
        rule.shot("start-other-chats")
        rule.tap("Cancel")
        assertNull(e.me.value)
        assertEquals("nothing was erased without a yes", 1, rule.work { e.tx { chats().size } })
        rule.tap("Continue")
        rule.see("The chats of another account are here")
        rule.tap("Erase them")
        rule.see("Let it reach you", 60)
        assertEquals("local_user", e.me.value!!.handle)
        assertNull(rule.work { e.tx { chat("somebody-of-before") } })
    }

    @Test fun aLinkThatIsNoInvitationIsSaid() {
        rule.runOnUiThread { rule.activity.door.value = Door.Link("https://${relay.host}/#nothing") }
        rule.see("That is not an invitation")
        rule.shot("start-no-invitation")
        assertNull(e.me.value)
    }

    @Test fun anInvitationOfAnotherServiceIsSaid() {
        val i = rule.work { other.e.account.friendCode(door = false) }
        opens(i.copy(server = ServerRef("somewhere-else.example", null)).web())
        rule.see("This invitation is not for this app")
        rule.shot("start-other-service")
        rule.tap("All right")
        rule.see("Begin")
    }

    @Test fun anInvitationOpenedBeforeTheStartIsFinishedWaitsForItsEnd() {
        rule.work { e.account.join(relay.door(), "local_user", "Local User") } // the account is there, the permissions are still to come
        rule.see("Let it reach you")
        val i = rule.work { other.e.account.friendCode(door = false) }
        rule.runOnUiThread { rule.activity.door.value = Door.Link(i.web()) }
        rule.waitForIdle()
        rule.work { e.save { it.copy(introDone = true) } }
        rule.see("wants to connect with you")
        rule.tap("Connect")
        rule.work { until("connected") { e.dao.contact(other.id)?.bond == Bond.FRIEND } }
    }

    @Test fun whatWasTypedIsThereAgainWhenAndroidEndedTheApp() {
        mark("local_user_typed")
        rule.activityRule.scenario.recreate()
        rule.see("Make your mark")
        assertTrue("name and handle: ${rule.words()}", "Local User" in rule.words() && "local_user_typed" in rule.words())
        rule.tap("Continue")
        rule.see("Let it reach you")
        assertEquals("local_user_typed", e.me.value!!.handle)
    }

    /** A backup chosen, its key half typed, and the page is made anew (the phone turned, or Android ended the app): both are still there. A damaged file is called that, a wrong key too, and the whole one opens after them. */
    @Test fun restoringOutlivesANewPageADamagedFileAndAWrongKey() {
        val key = other.e.account.newRecoveryKey()
        val whole = File(app.cacheDir, "whole"); val cut = File(app.cacheDir, "cut")
        rule.work { other.e.account.setRecoveryKey(key); whole.outputStream().use { other.e.account.backup(it, media = true) } }
        whole.readBytes().let { cut.writeBytes(it.copyOf(it.size - 40)) }
        fun choose(button: String, f: File) {
            rule.tap(button)
            var i: Intent? = null
            rule.waitUntil(10_000) { rule.waitForIdle(); i = shadowOf(rule.activity).nextStartedActivityForResult?.intent; i != null }
            rule.runOnUiThread { shadowOf(rule.activity).receiveResult(i, Activity.RESULT_OK, Intent().setData(Uri.fromFile(f))) }
            rule.see("Backup file chosen")
        }
        rule.tap("Restore from a backup")
        choose("Choose the backup file", cut)
        rule.write("Recovery key", key.take(12))
        rule.activityRule.scenario.recreate()
        rule.see("Backup file chosen")
        assertTrue("what was typed: ${rule.words()}", key.take(12) in rule.words().replace("-", ""))
        rule.write("Recovery key", key)
        rule.tap("Restore")
        rule.see("If the key is right, the file is damaged.") // so small that its only piece is cut: nothing can tell the two apart
        rule.shot("start-restore-damaged")
        choose("Change", File(app.cacheDir, "other").apply { writeText("a letter to somebody ".repeat(20)) })
        rule.tap("Restore")
        rule.see("This is not a backup made by this app, or it is damaged.")
        choose("Change", whole)
        rule.write("Recovery key", other.e.account.newRecoveryKey())
        rule.tap("Restore")
        rule.see("That key does not open this backup")
        assertNull("nothing half made", e.me.value)
        rule.write("Recovery key", key)
        rule.tap("Restore")
        rule.see("Let it reach you", 60)
        assertEquals("the account is back", "contact_one", e.me.value!!.handle)
    }

    /** Refused, and refused again: the page says where it can be changed, sees the change when the person comes back, and never stands in the way. */
    @Test fun refusedNotificationsLeadToTheSettingsAndNothingStandsInTheWay() {
        rule.work { e.account.join(relay.door(), "local_user", "Local User") }
        rule.see("1 of 4")
        rule.tap("Allow")
        val asked = shadowOf(rule.activity).lastRequestedPermission
        assertEquals(listOf(Manifest.permission.POST_NOTIFICATIONS), asked.requestedPermissions.toList())
        rule.runOnUiThread { rule.activity.onRequestPermissionsResult(asked.requestCode, asked.requestedPermissions, intArrayOf(PackageManager.PERMISSION_DENIED)) }
        rule.see("Open settings")
        rule.shot("start-notifications-refused")
        rule.tap("Open settings")
        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, shadowOf(app).nextStartedActivity?.action)

        rule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS) // done on Android's page
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.gone("Let it reach you \u00b7 1 of 4") // seen by itself
        repeat(4) { if ("Not now" in rule.words()) { rule.tap("Not now"); rule.mainClock.advanceTimeBy(1_500); rule.waitForIdle() } }
        rule.see("The rest, when you first need them")
        rule.shot("start-the-rest")
        rule.tap("Start")
        rule.see("No threads yet", 40)
    }

    /** Whatever the service refuses is told in words of its own, never as a code. The codes are read from the service's source. */
    @Test fun everyRefusalOfTheServiceHasASentence() {
        val source = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "cloud/src") }.first { it.isDirectory }
        val codes = source.walk().filter { it.extension == "ts" }.flatMap { Regex("""new Fail\((\d+), "([a-z_]+)"|\b(bad|conflict)\("([a-z_]+)"""").findAll(it.readText()) }
            .map { m -> if (m.groupValues[2].isNotEmpty()) m.groupValues[1].toInt() to m.groupValues[2] else (if (m.groupValues[3] == "bad") 400 else 409) to m.groupValues[4] }.toSet()
        assertTrue("codes found: $codes", codes.size > 15)
        // What only the operator's tools or the app itself ever get.
        val inside = setOf("too_many_keys", "device_mismatch", "backup_key", "restore", "wake_off", "wake_refused")
        for ((status, code) in codes) {
            if (code in inside) continue
            val said = explain(Refused(status, code))
            assertTrue("$code: \"$said\"", said.length > 15 && said.endsWith(".") && "($code" !in said && '_' !in said && status.toString() !in said)
        }
    }
}
