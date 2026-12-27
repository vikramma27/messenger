package app.relay

import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Attic
import app.relay.core.FileKind
import app.relay.core.Relay
import app.relay.core.ShelfTrouble
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.Page
import app.relay.work.Backups
import app.relay.work.Backups.Health
import app.relay.work.Grant
import kotlinx.coroutines.runBlocking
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
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowBiometricManager
import java.io.File

/** The copy in the person's own Google Drive, as they meet it: on the page Backup, on a new phone, and when something is wrong with it. */
@RunWith(RobolectricTestRunner::class)
class CloudPageTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val bench get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = bench.phone.e
    private val google get() = (bench.graph as BenchGraph).google
    private val cloud get() = (bench.graph as BenchGraph).cloud
    private val nav get() = rule.activity.nav!!
    private lateinit var relay: Relay
    private var joined = false

    @Before fun setUp() { relay = Relay(); google.possible = true; (bench.graph as BenchGraph).home = relay.door(); network(android.net.ConnectivityManager.TYPE_WIFI) }
    @After fun tearDown() { bench.phone.close(); relay.close() }

    /** Robolectric counts a mobile network as one that costs something. */
    @Suppress("DEPRECATION")
    private fun network(type: Int) { val m = bench.getSystemService(android.net.ConnectivityManager::class.java); org.robolectric.Shadows.shadowOf(m).setActiveNetworkInfo(m.getNetworkInfo(type)) }
    private fun enter() { rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }; rule.see("Chats"); joined = true }
    private fun page() { rule.runOnUiThread { nav.home(); nav.go(Page.Backup) }; rule.waitForIdle() }
    private fun type(code: String) { code.forEach { rule.tap(it.toString()) }; rule.tap("Continue") }
    private fun note(words: String) = rule.work { e.chats.send(e.me.value!!.id, words) }
    private fun photo(n: Int) = rule.work { e.chats.send(e.me.value!!.id, "", listOf(e.media.prepare(FileKind.IMAGE, "image/jpeg") { it.write(ByteArray(40_000) { i -> (i * n).toByte() }) })) }
    private fun connect(code: String = "482915") { page(); rule.tap("Connect Google Drive"); type(code); type(code); rule.holds("the copy is there") { e.settings.value.atticLast > 0 && e.attic.now.value == null } }

    @Test fun aFewTouchesAndEverythingLiesInTheOwnDrive() {
        enter(); note("Lamp oil"); photo(3); page()
        rule.see("Your own copy in Google Drive"); rule.see("Use a folder"); rule.shot("cloud-off")
        fun left(t: String) = rule.see(t).fetchSemanticsNode().positionInRoot.x // also of what lies below the edge
        assertEquals("the heading stands in line with the words under it", left("The same, as one encrypted file"), left("OR A FILE OF YOUR OWN"), 1f)
        rule.tap("Connect Google Drive"); assertEquals("Google asks which account", 1, google.chosen)
        rule.see("Choose a code of six digits"); rule.shot("cloud-code")
        type("111111"); rule.see("Too easy to guess"); type("482915")
        rule.see("The same code again"); type("482916"); rule.see("That was a different code"); type("482915")
        rule.see("In your Drive since"); rule.see("The chats, and 1 photo or file"); rule.shot("cloud-on")
        assertEquals(1, cloud.names("f-").size); assertEquals(1, cloud.names("key").size)
        // Left out, photos leave the Drive as well; back again, they return.
        rule.tap("Photos, videos and files, too"); rule.holds("gone there") { cloud.names("f-").isEmpty() && e.attic.now.value == null }
        rule.tap("Photos, videos and files, too"); rule.holds("back") { cloud.names("f-").size == 1 && e.attic.now.value == null }
        note("One more"); rule.tap("Copy now"); rule.holds("the last two") { cloud.names("chats-").size == 2 && e.attic.now.value == null }
    }

    @Test fun aNewPhoneGoesOnWhereTheOldOneStopped() {
        val old = rule.work { relay.join("Host", "host") }
        old.e.attic.shelf = { cloud }
        rule.work { old.e.chats.send(old.id, "Lamp oil"); until("sent") { old.text(old.id).all { it.state > 0 } }; old.e.attic.begin(cloud, "482915"); old.e.attic.save(cloud) }
        val id = old.id; old.close()
        rule.tap("Restore from a backup"); rule.see("From my Google Drive"); rule.shot("cloud-start")
        rule.tap("From my Google Drive"); rule.see("Your code of six digits")
        type("000111"); rule.see("Wrong code. 9 more tries"); rule.shot("cloud-wrong")
        type("482915"); rule.holds("the account is here") { e.me.value?.id == id }
        rule.see("Notifications"); assertTrue("the chats are here", rule.work { e.dao.latest(id, 10).any { it.message.body == "Lamp oil" } }); rule.holds("this phone goes on with the copy") { e.settings.value.attic }
        assertTrue("with the same code and the same account at Google", rule.work { e.attic.known() })
        note("Two wicks"); rule.work { bench.graph.attics.now(e) }; assertEquals("what is new goes there, too", 2, cloud.names("chats-").size)
    }

    @Test fun whoForgotTheCodeTypesTheKey() {
        val old = rule.work { relay.join("Host", "host") }
        val key = rule.work { old.e.attic.begin(cloud, "482915"); old.e.attic.save(cloud); old.e.account.recoveryKey()!! }
        val id = old.id; old.close()
        rule.tap("Restore from a backup"); rule.tap("From my Google Drive"); rule.tap("Use the recovery key"); rule.see("The copy in your Google Drive"); rule.shot("cloud-key")
        rule.write("Recovery key", key); rule.tap("Restore"); rule.holds("the account is here") { e.me.value?.id == id }
    }

    @Test fun whatIsNotThereOrNotAllowedIsSaid() {
        rule.tap("Restore from a backup")
        rule.tap("From my Google Drive"); rule.see("There is no copy in this Google Drive")
        google.says = Grant.Answer.No; rule.tap("From my Google Drive"); rule.see("Google did not open the folder")
        google.says = null; rule.tap("From my Google Drive"); rule.see("Google could not be reached")
        google.says = Grant.Answer.Pass("pass"); cloud.trouble = { java.net.SocketException("no network") }; rule.tap("From my Google Drive"); rule.see("No connection")
    }

    @Test fun aPhoneWithoutGoogleIsOfferedNothingOfIt() {
        google.possible = false; enter(); page()
        rule.see("Turn backups on"); rule.gone("Connect Google Drive"); rule.gone("Your own copy in Google Drive")
    }

    @Test fun troubleIsSaidOnceAndOnThePage() {
        enter(); note("Lamp oil"); connect(); rule.see("In your Drive since")
        for ((why, words) in listOf(ShelfTrouble.Why.FULL to "Your Google Drive is full.", ShelfTrouble.Why.ASK to "Google asks you to allow this app its folder again.")) {
            cloud.trouble = { ShelfTrouble(why) }; rule.tap("Copy now"); rule.see(words); rule.shot("cloud-${why.name.lowercase()}")
        }
        rule.runOnUiThread { nav.home(); nav.go(Page.Settings()) }; rule.see("Google Drive has to be allowed again")
        cloud.trouble = null; page(); rule.tap("Allow"); rule.gone("Google asks you to allow this app its folder again."); rule.holds("in order again") { e.settings.value.atticError.isEmpty() }
        assertEquals("the code stays", 1, cloud.names("key").size); assertTrue("not a new choice of account", google.chosen == 1)
    }

    /** The chats go over any network; photos and files only where it costs nothing, unless the person says otherwise. */
    @Test fun photosWaitForWifi() {
        network(android.net.ConnectivityManager.TYPE_MOBILE); assertTrue(app.relay.work.Attics.costs(bench))
        enter(); note("Lamp oil"); photo(4); connect()
        assertEquals("the chats are there", 1, cloud.names("chats-").size); assertEquals("the photo waits", 0, cloud.names("f-").size); assertTrue(rule.work { e.attic.due() })
        rule.tap("Photos and files over mobile data"); rule.holds("now it goes") { cloud.names("f-").size == 1 && e.attic.now.value == null }; assertFalse(rule.work { e.attic.due() })
    }

    /** However often the copy is asked for without Wi-Fi: one job waits for it. And once mobile data is allowed, none waits for Wi-Fi in front of it. */
    @Test fun oneJobWaitsForWifiAndNoneOnceMobileDataIsAllowed() {
        network(android.net.ConnectivityManager.TYPE_MOBILE)
        enter(); note("Lamp oil"); photo(4); connect()
        fun jobs() = rule.work { androidx.work.WorkManager.getInstance(bench).getWorkInfosForUniqueWork(app.relay.work.Attics.MORE).get().filter { !it.state.isFinished } }
        repeat(3) { rule.work { assertFalse("the photo waits", bench.graph.attics.now(e)) } }
        assertEquals("one that waits for Wi-Fi", listOf(androidx.work.NetworkType.UNMETERED), jobs().map { it.constraints.requiredNetworkType })
        app.relay.work.Attics.more(bench, true, androidx.work.ExistingWorkPolicy.KEEP); assertEquals("the regular round adds none", 1, jobs().size)
        app.relay.work.Attics.more(bench, true, androidx.work.ExistingWorkPolicy.REPLACE)
        assertEquals("only the one that takes any network", listOf(androidx.work.NetworkType.CONNECTED), jobs().map { it.constraints.requiredNetworkType })
    }

    @Test fun switchedOffItStaysOrGoes() {
        enter(); note("Lamp oil"); connect()
        rule.tap("Switch this copy off"); rule.see("Switch the copy off?"); rule.shot("cloud-switch-off"); rule.tap("Switch off and leave it there")
        rule.see("Connect Google Drive"); assertFalse(e.settings.value.attic); assertEquals(1, cloud.names("chats-").size)
        rule.tap("Connect Google Drive"); rule.holds("the same code goes on") { e.settings.value.attic && e.attic.now.value == null }; rule.see("Copy now")
        rule.tap("Switch this copy off"); cloud.trouble = { java.net.SocketException("no network") }; rule.tap("Delete it from my Drive"); rule.see("The copy is still there. No connection"); rule.shot("cloud-stuck"); assertTrue("not off before it is gone", e.settings.value.attic)
        cloud.trouble = null; rule.tap("Delete it from my Drive"); rule.see("Connect Google Drive"); assertEquals(0, cloud.names("").size)
    }

    @Test fun anotherPhoneOrAccountIsAskedAbout() {
        val old = rule.work { relay.join("Host", "host") }
        rule.work { old.e.attic.begin(cloud, "482915"); old.e.attic.save(cloud) }
        enter(); page(); rule.tap("Connect Google Drive"); rule.see("Replace the copy that is there?"); rule.shot("cloud-other")
        rule.tap("Cancel"); assertEquals(1, cloud.names("chats-").size); assertFalse(e.settings.value.attic)
        rule.tap("Connect Google Drive"); rule.tap("Replace it"); type("730264"); type("730264"); rule.holds("ours now") { e.settings.value.attic && e.settings.value.atticLast > 0 && e.attic.now.value == null }
        assertNull("the other one stops", rule.work { runCatching { old.e.attic.save(cloud) }.getOrNull() }); assertEquals(Attic.MOVED, old.e.settings.value.atticError)
        old.close()
    }

    @Test fun aDeletedAccountTakesItsCopyAlong() {
        // This phone has no lock of its own that would be asked first.
        shadowOf(bench.getSystemService(android.app.KeyguardManager::class.java)).setIsDeviceSecure(false)
        Shadow.extract<ShadowBiometricManager>(bench.getSystemService(android.hardware.biometrics.BiometricManager::class.java)).setCanAuthenticate(false)
        enter(); note("Lamp oil"); connect(); rule.work { e.save { it.copy(atticMail = "person@example.org") } }
        rule.runOnUiThread { nav.home(); nav.go(Page.Settings("privacy")) }; rule.waitForIdle()
        rule.tap("Delete my account"); rule.see("The copy in your Google Drive is deleted, too."); rule.write("Type DELETE", "DELETE")
        cloud.trouble = { java.net.SocketException("no network") }; rule.tap("Delete everything"); rule.see("The copy in your Google Drive is still there"); assertNotNull("nothing was deleted yet", e.me.value)
        rule.tap("Cancel"); cloud.trouble = null; val all = cloud.dir; rule.tap("Delete everything")
        rule.holds("all of it") { all.listFiles().orEmpty().isEmpty() && google.back == "person@example.org" }
    }

    @Test fun whatIsSaidAboutTheCopy() = runBlocking {
        val now = System.currentTimeMillis(); val s = app.relay.core.Settings(attic = true, atticLast = now)
        assertNull("a copy in the Drive is enough", Backups.health(s, true, now))
        assertNull("the first one is on its way", Backups.health(s.copy(atticLast = 0), true, now)); assertEquals(Health.LATE, Backups.health(s.copy(atticLast = 0, atticError = Attic.OTHER), true, now))
        assertEquals(Health.LATE, Backups.health(s, true, now + 4 * app.relay.core.Engine.DAY))
        for ((x, h) in listOf(Attic.ASK to Health.ASK, Attic.FULL to Health.FULL, Attic.CODE to Health.CODE)) assertEquals(h, Backups.health(s.copy(atticError = x), true, now))
        assertNull("one night without a network is no problem", Backups.health(s.copy(atticError = Attic.OTHER), true, now))
        assertEquals("the folder beside it refuses", Health.FOLDER, Backups.health(s.copy(backupError = "folder"), true, now))
    }

    private fun looks(name: String, dark: Boolean = false, scale: Float = 1f) {
        enter(); note("Lamp oil"); photo(5); rule.work { e.save { it.copy(textScale = scale, theme = if (dark) app.relay.core.Theme.DARK else app.relay.core.Theme.LIGHT) } }
        page(); rule.see("Your own copy in Google Drive"); rule.shot("cloud-$name-off"); assertEquals(name, emptyList<String>(), rule.stumbles())
        connect(); rule.see("In your Drive since"); rule.shot("cloud-$name-on")
        if (name != "flat") assertEquals("$name: the words of the message bar stand in line with those in the cards", 32f, rule.see("Everything is in your Google Drive").fetchSemanticsNode().boundsInRoot.left / rule.density.density, 1f)
        assertEquals(name, emptyList<String>(), rule.stumbles())
    }
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun inTheDark() = looks("dark", dark = true)
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun onTheNarrowestPhone() = looks("narrow")
    @Config(qualifiers = "w892dp-h412dp-xhdpi") @Test fun lyingDown() = looks("flat")
    @Config(qualifiers = "w360dp-h780dp-xhdpi") @Test fun withLargeText() = looks("large", scale = 1.6f)
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun withDoubleText() = looks("double", scale = 2f)
    @Config(qualifiers = "w412dp-h892dp-night-xhdpi") @Test fun withDoubleTextInTheDark() = looks("double-dark", dark = true, scale = 2f)
}
