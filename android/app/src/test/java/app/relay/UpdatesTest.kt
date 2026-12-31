package app.relay

import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Relay
import app.relay.core.Settings
import app.relay.core.json
import app.relay.ui.Page
import app.relay.work.Morning
import app.relay.work.NewVersion
import app.relay.work.UpdateReceiver
import app.relay.work.Updates
import app.relay.work.Updates.State
import app.relay.work.Updates.Why
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.io.IOException

/** The app renews itself: found, brought, checked, handed to Android, and everything that can go wrong on the way. */
@RunWith(RobolectricTestRunner::class)
class UpdatesTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val g get() = app.graph
    private val u get() = g.updates
    private val e get() = app.phone.e
    private lateinit var relay: Relay
    private val dir get() = File(app.noBackupFilesDir, "update")
    private val next = NewVersion("9.1.0", 9_000, 5, "ab".repeat(32), news = listOf("Updates inside the app"))
    private val old = listOf(Updates.read, Updates.fetch, Updates.fits, Updates.put)
    private var handed = 0; private var fetched = 0

    @Before fun setUp() {
        quietRig(); relay = Relay(); tell(next); Updates.fetch = { f, _, share -> fetched++; share(0.5f); f.writeText("12345"); share(1f) }; Updates.fits = { _, _, code -> code == next.code }; Updates.put = { _, _ -> handed++ }
        shadowOf(app.packageManager).setCanRequestPackageInstalls(true)
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true, updateCheck = false) } }; rule.see("Chats")
    }
    @Suppress("UNCHECKED_CAST")
    @After fun tearDown() { Updates.read = old[0] as suspend () -> String; Updates.fetch = old[1] as suspend (File, String, (Float) -> Unit) -> Unit; Updates.fits = old[2] as (android.content.Context, File, Long) -> Boolean; Updates.put = old[3] as (android.content.Context, File) -> Unit; dir.deleteRecursively(); runCatching { relay.close() } }

    private fun tell(v: NewVersion) { Updates.read = { json.encodeToString(NewVersion.serializer(), v) } }
    private fun go() { rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.go(Page.Settings("update")) }; rule.waitForIdle() }
    private fun titles() = app.getSystemService(NotificationManager::class.java).activeNotifications.mapNotNull { it.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() }
    private fun answer(status: Int) { rule.runOnUiThread { UpdateReceiver().onReceive(app, Intent().putExtra(PackageInstaller.EXTRA_STATUS, status).apply { if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) putExtra(Intent.EXTRA_INTENT, Intent("ask.the.person")) }) }; rule.waitForIdle() }

    @Test fun foundBroughtAndHandedToAndroid() {
        go(); rule.see("New versions"); rule.shot("update-1-page"); rule.tap("Look now"); rule.see("Version 9.1.0 is there"); rule.see("Updates inside the app"); rule.shot("update-2-found")
        rule.tap("Get it"); rule.see("Version 9.1.0 is ready"); rule.shot("update-3-ready"); rule.tap("Install"); rule.holds("handed over") { handed == 1 }; rule.see("is being installed")
        answer(PackageInstaller.STATUS_FAILURE_ABORTED); rule.see("You keep version"); rule.tap("Try again"); rule.see("Version 9.1.0 is ready"); assertEquals("not fetched twice", 1, fetched)
        val x = rule.stumbles(); assertTrue(x.joinToString(), x.isEmpty())
    }
    @Test fun nothingNewerIsSaidSo() { tell(next.copy(code = 1)); go(); rule.tap("Look now"); rule.see("You have the newest version") }
    @Test fun aVersionForANewerAndroidIsNotOffered() { tell(next.copy(least = 99)); go(); rule.tap("Look now"); rule.see("You have the newest version") }
    @Test fun aStrangeFileIsNoVersion() = runBlocking {
        for (v in listOf(next.copy(version = "../../x"), next.copy(sha256 = "AB"), next.copy(size = 0), next.copy(size = 900L shl 20), next.copy(code = -1))) { tell(v); u.look(); assertTrue("$v", u.state.value is State.Failed) }
        Updates.read = { "<html>" }; u.look(); assertTrue(u.state.value is State.Failed)
    }
    @Test fun withoutANetworkWhatIsKnownStays() = runBlocking {
        u.look(); assertEquals(State.Found(next), u.state.value); Updates.read = { throw IOException() }; u.look(); assertEquals(State.Found(next), u.state.value)
        Updates.fetch = { _, _, _ -> throw IOException() }; u.load(); assertEquals(State.Failed(Why.NETWORK, next), u.state.value)
    }
    @Test fun anotherAppOrAnotherSizeIsThrownAway() = runBlocking {
        u.look(); Updates.fits = { _, _, _ -> false }; u.load(); assertEquals(State.Failed(Why.DAMAGED, next), u.state.value); assertTrue(dir.listFiles().orEmpty().none { it.name.endsWith(".apk") || it.name.endsWith(".part") })
        Updates.fits = { _, _, _ -> true }; Updates.fetch = { f, _, _ -> f.writeText("1234567") }; u.load(); assertEquals(State.Failed(Why.DAMAGED, next), u.state.value)
        Updates.fetch = { _, _, _ -> throw IllegalStateException("damaged") }; u.load(); assertEquals(State.Failed(Why.DAMAGED, next), u.state.value); u.install(); assertEquals("nothing goes to Android", 0, handed)
    }
    /** Android 9 and 10 said of a right installer that nobody signed it, and it was thrown away (seen on Android 10). */
    @Suppress("DEPRECATION")
    @Test fun whoSignedAFileIsAskedInBothWays() {
        assertTrue(Updates.FILE_KEYS and android.content.pm.PackageManager.GET_SIGNATURES != 0)
        val file = android.content.pm.PackageInfo().apply { signatures = arrayOf(android.content.pm.Signature("abcd")) }
        assertEquals(setOf("abcd"), Updates.keys(file)); assertTrue(Updates.keys(android.content.pm.PackageInfo()).isEmpty())
    }
    @Test fun byItselfOnlyWhatIsSwitchedOnAndOnlyWhenItIsQuiet() = runBlocking {
        fun set(f: (Settings) -> Settings) = rule.work { e.save(f) }
        u.look(); u.byItself(e); assertEquals("switched off", State.Found(next), u.state.value)
        set { it.copy(updateCheck = true, updateLoad = true, updateMobile = true, updateInstall = true) }; g.visible.value = true; u.byItself(e); assertEquals("fetched, but somebody uses the app", State.Ready(next), u.state.value); assertEquals(0, handed)
        g.visible.value = false; Morning.Known(app).next = Morning.clock() + 10 * 60_000; u.byItself(e); assertEquals("a wake-up is near", 0, handed)
        Morning.Known(app).next = 0; u.byItself(e); assertEquals(1, handed)
    }
    /** Newer Androids stop an app a few seconds after it was left: its own clock never came to the end, and nothing was installed (seen on Android 15). */
    @Test fun afterTheAppWasLeftAndroidKeepsTheTime() {
        fun planned() = androidx.work.WorkManager.getInstance(app).getWorkInfosForUniqueWork(Updates.SOON).get().any { !it.state.isFinished }
        fun open(on: Boolean) { rule.runOnUiThread { app.graph.visible.value = on }; rule.waitForIdle() }
        rule.work { e.save { it.copy(updateCheck = true) } }; open(true); tell(next.copy(code = 1)); rule.work { u.look() }; open(false); assertFalse("nothing newer: nothing is planned", planned())
        open(true); tell(next); rule.work { u.look() }; open(false); rule.waitUntil(10_000) { planned() }
        open(true); rule.waitUntil(10_000) { !planned() }
    }
    @Test fun androidsQuestionComesOnceAndNotEverySixHours() = runBlocking {
        rule.work { e.save { it.copy(updateCheck = true, updateMobile = true) } }; g.visible.value = false; u.look(); u.byItself(e); assertEquals(1, handed)
        answer(PackageInstaller.STATUS_PENDING_USER_ACTION); assertTrue("A new version is ready" in titles()); assertEquals(State.Ready(next), u.state.value); u.byItself(e); u.byItself(e); assertEquals("not again by itself", 1, handed)
        u.install(); assertEquals("by hand it can", 2, handed)
    }
    @Test fun withoutTheLeaveItIsToldOnce() = runBlocking {
        shadowOf(app.packageManager).setCanRequestPackageInstalls(false); rule.work { e.save { it.copy(updateCheck = true, updateMobile = true) } }; g.visible.value = false; u.look(); u.byItself(e)
        assertEquals(0, handed); assertTrue("Version 9.1.0 is there" in titles())
        g.visible.value = true; go(); rule.tap("Install"); rule.see("Allow it once"); rule.shot("update-4-allow")
    }
    /** Told of a version while it could not be installed yet, the person allows it: from then on it goes by itself. It never did (seen on Android 15 and 16 with the published 1.9.0). */
    @Test fun whatWasOnlyToldIsInstalledOnceItIsAllowed() = runBlocking {
        shadowOf(app.packageManager).setCanRequestPackageInstalls(false); rule.work { e.save { it.copy(updateCheck = true, updateMobile = true) } }; g.visible.value = false; u.look(); u.byItself(e)
        assertTrue("Version 9.1.0 is there" in titles()); assertEquals(0, handed)
        shadowOf(app.packageManager).setCanRequestPackageInstalls(true); u.look(); u.byItself(e); assertEquals("allowed now", 1, handed)
        answer(PackageInstaller.STATUS_PENDING_USER_ACTION); u.look(); u.byItself(e); assertEquals("and Android's question comes once", 1, handed)
    }
    /** Told of it over mobile data, where it is not fetched: over Wi-Fi it is, and then it is installed. */
    @Test fun whatWasToldOverMobileDataIsInstalledOverWifi() = runBlocking {
        rule.work { e.save { it.copy(updateCheck = true, updateLoad = false) } }; g.visible.value = false; u.look(); u.byItself(e); assertTrue("Version 9.1.0 is there" in titles()); assertEquals(0, fetched)
        rule.work { e.save { it.copy(updateLoad = true, updateMobile = true) } }; u.look(); u.byItself(e); assertEquals(1, fetched); assertEquals(1, handed)
    }
    /** Android's own installer takes the leave for calls over the locked screen away from whatever is installed by hand. This one hands on what was allowed, and never more than that. */
    @Test fun whatWasAllowedForCallsIsHandedOn() {
        assertEquals(PackageInstaller.SessionParams.PERMISSION_STATE_GRANTED, Updates.lockScreen(true)); assertEquals(PackageInstaller.SessionParams.PERMISSION_STATE_DEFAULT, Updates.lockScreen(false))
    }
    @Test fun theNewVersionCleansUpAndTheCardCanBePutAway() {
        rule.work { u.look() }; rule.runOnUiThread { rule.activity.nav!!.home() }; rule.see("Version 9.1.0 is there"); rule.shot("update-5-card"); rule.work { e.save { it.copy(updateSeen = next.code) } }; rule.gone("Version 9.1.0 is there")
        rule.work { u.load() }; assertTrue(dir.listFiles().orEmpty().isNotEmpty()); u.renewed(); assertTrue(dir.listFiles().orEmpty().isEmpty()); assertEquals(State.Newest, u.state.value); assertFalse("Version 9.1.0 is there" in titles())
    }
}
