package app.relay

import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Relay
import app.relay.core.Settings
import app.relay.core.Theme
import app.relay.core.join
import app.relay.ui.Page
import app.relay.work.Blomp
import app.relay.work.Comings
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

/** The way of somebody who has no account at Blomp yet: an address, Blomp's own page, a letter, and the rest by itself. Blomp is played on this computer and lets nobody in before [answered]. */
@RunWith(RobolectricTestRunner::class)
class BlompNewTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val bench get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = bench.phone.e
    private val graph get() = bench.graph as BenchGraph
    private val attics get() = graph.attics
    private val nav get() = rule.activity.nav!!
    private lateinit var relay: Relay
    private val far = PlayedSwift()
    private val day = 86_400_000L

    @Before fun setUp() { relay = Relay(); graph.home = relay.door(); graph.swift = far; attics.tick = 5 }
    @After fun tearDown() { bench.phone.close(); relay.close(); far.close() }

    private fun enter() { rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }; rule.see("Chats") }
    private fun page() { rule.runOnUiThread { nav.home() }; rule.waitForIdle(); rule.runOnUiThread { nav.go(Page.Backup) }; rule.waitForIdle() } // first away: or the page would stay as it was
    /** The button is there, but nothing can be done with it yet. */
    private fun shut() { rule.onNodeWithText("Create my account").assertIsNotEnabled(); assertNull(attics.coming.now) }
    private fun set(change: (Settings) -> Settings) { rule.work { e.save(change) }; rule.waitForIdle() }
    private fun type(code: String = "482915") { rule.see("Continue"); code.forEach { rule.tap(it.toString()) }; rule.tap("Continue") }
    private fun new() { page(); rule.tap("Connect Blomp"); rule.tap("I am new to Blomp") }
    private fun create() { new(); rule.write("E-mail address", far.mail); shadowOf(bench).clearNextStartedActivities(); rule.tap("Create my account"); rule.see(WAITS) }
    /** The person has opened the link in the letter. */
    private fun answered() { far.opens = attics.coming.now!!.word }
    private fun went() = generateSequence { shadowOf(bench).nextStartedActivity }.toList()
    private val board get() = bench.getSystemService(ClipboardManager::class.java)
    private fun clip() = board.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
    private fun away() { rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED) }
    private fun home() { rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED); rule.waitForIdle() }
    private fun tries() = far.entered.size

    @Test fun anAddressAndTheRestByItself() {
        enter(); new(); rule.gone(WAITS); shut(); create()
        val c = attics.coming.now!!; assertEquals(far.mail, c.mail); assertTrue(Comings.fits(c.word)); assertEquals(20, c.word.length); assertFalse("$c", far.mail in "$c" || c.word in "$c")
        val out = went().first { it.action == Intent.ACTION_VIEW }; assertEquals("https://dashboard.blomp.com/register", out.dataString); assertTrue(out.hasExtra("android.support.customtabs.extra.SESSION")); assertFalse("nothing of the person in the address", far.mail in out.toUri(0) || c.word in out.toUri(0))
        assertEquals(c.word, clip()); assertTrue("hidden by Android", board.primaryClipDescription!!.extras!!.getBoolean("android.content.extra.IS_SENSITIVE"))
        val all = listOf(bench.phone.root, File(bench.applicationInfo.dataDir)).flatMap { d -> d.walkTopDown().filter { it.isFile } }; assertTrue(all.any { it.name == "blomp.new" })
        assertEquals("the password stands nowhere", emptyList<String>(), all.filter { String(it.readBytes(), Charsets.ISO_8859_1).contains(c.word) }.map { it.name })
        rule.holds("asked, and calm") { tries() >= 2 }; rule.see(WAITS); rule.gone("Blomp does not take this address")
        answered(); rule.see("Choose a code of six digits"); assertEquals("off the clipboard", "", clip()); type(); type(); rule.holds("the copy is there") { e.settings.value.run { attic && atticPlace == "Blomp" && atticLast > 0 && atticComing == 0L } }
        assertNull(attics.coming.now); assertFalse(File(bench.noBackupFilesDir, "blomp.new").exists())
        // Later, for a computer or a new phone.
        page(); rule.tap("Show the password for Blomp"); rule.waitForIdle(); rule.gone(c.word) // the lock of the phone is asked for first, and Android's window cannot be answered here
        shadowOf(bench.getSystemService(android.app.KeyguardManager::class.java)).setIsDeviceSecure(false); Shadow.extract<ShadowBiometricManager>(bench.getSystemService(android.hardware.biometrics.BiometricManager::class.java)).setCanAuthenticate(false)
        page(); rule.tap("Show the password for Blomp"); rule.see(c.word); rule.shot("blomp-new-password"); rule.see("sign in with the same address and this password"); rule.tap("Copy"); assertEquals(c.word, clip()); assertTrue(board.primaryClipDescription!!.extras!!.getBoolean("android.content.extra.IS_SENSITIVE"))
    }

    /** Wrong passwords can lock an account: the app stops by itself, and each return is one more question, no more. */
    @Test fun theLetterIsNeverAnswered() {
        attics.tick = 1; enter(); create(); rule.see("Try again", 60); val n = tries(); assertTrue("$n", n in 14..16); Thread.sleep(600); rule.waitForIdle(); assertEquals("it rests", n, tries()); rule.see(WAITS)
        away(); home(); rule.holds("asked once on the way back") { tries() == n + 1 }; Thread.sleep(600); rule.waitForIdle(); assertEquals(n + 1, tries())
        rule.tap("Try again"); rule.holds("and when they say so") { tries() == n + 2 }; answered(); rule.tap("Try again"); rule.see("Choose a code of six digits")
    }

    @Test fun neverSoonerThanTwentySeconds() {
        attics.tick = 1_000; enter(); create(); repeat(3) { away(); home() }; Thread.sleep(300); rule.waitForIdle(); assertEquals("not within twenty seconds, however often they come and go", 0, tries())
        assertEquals(20, Comings.pause(0)); assertTrue((0..Comings.MOST).map(Comings::pause).zipWithNext().all { (a, b) -> b > a })
    }

    @Test fun whenBlompLocksTheAppStops() {
        enter(); far.refusal = "The account is locked for user: 1"; create(); rule.see("Blomp takes no more tries for a while."); val n = tries(); Thread.sleep(500); rule.waitForIdle(); assertEquals(n, tries()); assertTrue(attics.coming.now!!.locked); assertEquals(1, n)
        away(); home(); Thread.sleep(300); rule.waitForIdle(); assertEquals("not even on the way back", n, tries())
        far.refusal = "The request you have made requires authentication."; answered(); rule.tap("Try again"); rule.see("Choose a code of six digits")
    }

    @Test fun blompIsAwayForAWhile() { enter(); repeat(40) { far.door += 503 }; create(); rule.see("Blomp could not be reached just now."); assertEquals("no wrong password was counted", 0, attics.coming.now!!.tried); far.door.clear(); answered(); rule.see("Choose a code of six digits") }

    @Test fun theAppWasClosedMeanwhile() {
        enter(); attics.tick = 60_000; create(); val word = attics.coming.now!!.word
        rule.runOnUiThread { rule.activity.recreate() }; rule.waitForIdle(); rule.see(WAITS); rule.see(far.mail)
        assertEquals("another start reads it from the file", word, Comings(File(bench.noBackupFilesDir, "blomp.new"), graph.secrets).now!!.word)
        rule.runOnUiThread { nav.home() }; rule.see("Your copy at Blomp is nearly ready"); rule.shot("blomp-new-list"); rule.tap("Your copy at Blomp is nearly ready"); rule.see("Your account at Blomp is nearly ready"); rule.gone("Connect Blomp again"); rule.shot("blomp-new-backup")
        rule.runOnUiThread { nav.home() }; rule.see("Chats"); rule.gone("Your copy at Blomp is nearly ready") // said once
        page(); attics.tick = 5; answered(); rule.tap("Go on"); rule.see("Choose a code of six digits")
    }

    @Test fun afterSevenDaysItIsForgotten() {
        enter(); attics.tick = 60_000; create(); page(); rule.see("Your account at Blomp is nearly ready")
        val c = attics.coming; val now = System.currentTimeMillis(); c.clock = { now + 6 * day }; assertNotNull(c.now); c.clock = { now + 7 * day + 60_000 }; assertNull(c.now); assertFalse(File(bench.noBackupFilesDir, "blomp.new").exists())
        page(); rule.see("Connect Blomp"); rule.gone("Your account at Blomp is nearly ready"); rule.tap("Connect Blomp"); rule.see("I am new to Blomp")
    }

    @Test fun whoWantsNoneForgetsItAtOnce() {
        enter(); attics.tick = 60_000; create(); page(); rule.tap("Forget it"); rule.gone("Your account at Blomp is nearly ready"); assertNull(attics.coming.now); assertEquals(0L, e.settings.value.atticComing)
        create(); rule.tap("I have an account"); rule.see("Sign in with another account?"); rule.tap("Forget it"); rule.see("Forgot password"); assertNull(attics.coming.now); assertEquals("", clip()); rule.see(far.mail)
        shadowOf(bench).clearNextStartedActivities(); rule.tap("Forgot password"); assertEquals(Blomp.FORGOT, went().first { it.action == Intent.ACTION_VIEW }.dataString)
    }

    @Test fun aMistypedAddressIsCorrected() {
        enter(); attics.tick = 60_000; new(); rule.write("E-mail address", "locl.user@example.test"); rule.tap("Create my account"); rule.see(WAITS); val word = attics.coming.now!!.word
        rule.tap("Your address"); rule.write("E-mail address", far.mail); attics.tick = 5; rule.tap("Correct it"); rule.holds("kept") { attics.coming.now?.mail == far.mail }; assertEquals("the password they set at Blomp stays", word, attics.coming.now!!.word); answered(); rule.see("Choose a code of six digits")
    }

    @Test fun aPasswordOfOnesOwn() {
        enter(); attics.tick = 60_000; new(); rule.see("You need not remember it"); rule.tap("Use my own instead"); rule.write("E-mail address", far.mail)
        for (bad in listOf("Sh0rt!", "onlylettersandmore!", "123456789012!", "NoSignAtAll2468", "With a space 2!", "x1!" + "a".repeat(46))) { assertFalse(bad, Comings.fits(bad)); rule.write("Password", bad); shut() }
        rule.see("12 signs or more"); val own = "Lamp-oil-2468"; rule.write("Password", own); rule.tap("Create my account"); rule.see(WAITS); assertEquals(own, attics.coming.now!!.word)
    }

    @Test fun passwordsOfTheApp() {
        val all = List(500) { Comings.make() }; assertEquals(500, all.toSet().size); assertTrue(all.all { Comings.fits(it) && it.length == 20 && it.none { c -> c in "lI1O0" } })
        assertTrue("the sign stands anywhere", all.map { w -> w.indexOfFirst { !it.isLetterOrDigit() } }.toSet().size > 10)
    }

    @Test fun noBrowserAndNoMailApp() {
        enter(); attics.tick = 60_000; new(); rule.write("E-mail address", far.mail); shadowOf(bench).checkActivities(true)
        try { rule.tap("Create my account"); rule.see("There is no browser on this phone."); rule.shot("blomp-new-no-browser"); rule.tap("Open my mail"); rule.see("No mail app was found here."); rule.tap("Send the letter again"); rule.see("There is no browser on this phone.") } finally { shadowOf(bench).checkActivities(false) }
        shadowOf(bench).clearNextStartedActivities(); rule.tap("Open my mail"); assertTrue(went().any { it.selector?.hasCategory(Intent.CATEGORY_APP_EMAIL) == true }); rule.gone("No mail app was found here.")
        rule.tap("Open Blomp's page again"); assertEquals(Blomp.NEW, went().first { it.action == Intent.ACTION_VIEW }.dataString); rule.tap("Send the letter again"); assertEquals(Blomp.LETTER, went().first { it.action == Intent.ACTION_VIEW }.dataString)
    }

    /** From the page Backup to the account that opens: what a new person touches in the app. Before, it was five, an address typed twice, and a password they had to think of. */
    @Test fun threeTouches() {
        enter(); page(); var n = 0; fun touch(what: String) { rule.tap(what); n++ }
        touch("Connect Blomp"); touch("I am new to Blomp"); rule.holds("the keyboard waits for the address") { rule.onAllNodes(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasSetTextAction()).fetchSemanticsNodes().size == 1 }
        rule.write("E-mail address", far.mail); touch("Create my account"); rule.see(WAITS); answered(); rule.see("Choose a code of six digits"); assertEquals(3, n)
    }

    /** On a new phone, too. */
    @Test fun inTheStartOfTheApp() {
        attics.tick = 60_000; rule.tap("Restore from a backup"); rule.tap("From Blomp"); rule.see("Is your copy at Blomp?"); rule.see("A new account has no copy in it yet."); rule.tap("I have an account"); rule.see("The same address as on your old phone"); rule.see("Forgot password")
    }

    private fun looks(name: String, dark: Boolean = false, scale: Float = 1f) {
        enter(); attics.tick = 60_000; set { it.copy(textScale = scale, theme = if (dark) Theme.DARK else Theme.LIGHT) }
        fun look(what: String) { rule.shot("blomp-new-$name-$what"); assertEquals("$name $what", emptyList<String>(), rule.stumbles()); assertEquals("$name $what", emptyList<String>(), rule.crooked()) }
        page(); rule.tap("Connect Blomp"); rule.see("I am new to Blomp"); look("ask"); rule.tap("I am new to Blomp"); rule.write("E-mail address", "local.user@example.test"); look("made"); rule.tap("Use my own instead"); rule.write("Password", "short"); look("own")
        rule.tap("Make one for me"); rule.tap("Create my account"); rule.see(WAITS); look("waits"); rule.work { attics.coming.no(true) }; page(); rule.see("Your account at Blomp is nearly ready"); look("backup"); rule.tap("Go on"); rule.see("Blomp takes no more tries"); look("locked")
    }
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun byDay() = looks("day")
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun inTheDark() = looks("dark", dark = true)
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun onTheNarrowestPhone() = looks("narrow")
    @Config(qualifiers = "w892dp-h412dp-xhdpi") @Test fun lyingDown() = looks("flat")
    @Config(qualifiers = "w800dp-h1280dp-xhdpi") @Test fun onATablet() = looks("tablet")
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun withDoubleText() = looks("double", scale = 2f)

    private companion object { const val WAITS = "Waiting for your click in the letter from Blomp" }
}
