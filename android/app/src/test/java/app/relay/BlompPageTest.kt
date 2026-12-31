package app.relay

import android.content.Intent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Attic
import app.relay.core.Engine
import app.relay.core.FileKind
import app.relay.core.Relay
import app.relay.core.Settings
import app.relay.core.Shelf
import app.relay.core.ShelfTrouble
import app.relay.core.join
import app.relay.core.json
import app.relay.core.until
import app.relay.ui.Page
import app.relay.ui.blompTrouble
import app.relay.ui.moreRoom
import app.relay.work.Backups
import app.relay.work.Blomp
import app.relay.work.Grant
import app.relay.work.Way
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
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowStatFs
import java.io.File

/** Blomp as the first place for the copy, Google Drive for the chats beside it, and the way between them. Blomp is played on this computer. */
@RunWith(RobolectricTestRunner::class)
class BlompPageTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val bench get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = bench.phone.e
    private val graph get() = bench.graph as BenchGraph
    private val google get() = graph.google
    private val drive get() = graph.cloud
    private val nav get() = rule.activity.nav!!
    private lateinit var relay: Relay
    private val far = PlayedSwift()
    private val now get() = System.currentTimeMillis()

    @Suppress("DEPRECATION")
    @Before fun setUp() {
        relay = Relay(); graph.home = relay.door(); graph.swift = far
        val m = bench.getSystemService(android.net.ConnectivityManager::class.java); shadowOf(m).setActiveNetworkInfo(m.getNetworkInfo(android.net.ConnectivityManager.TYPE_WIFI))
    }
    @After fun tearDown() { bench.phone.close(); relay.close(); far.close() }

    private fun enter() { rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }; rule.see("Chats") }
    private fun page() { rule.runOnUiThread { nav.home(); nav.go(Page.Backup) }; rule.waitForIdle() }
    private fun type(code: String = "482915") { rule.see("Continue"); code.forEach { rule.tap(it.toString()) }; rule.tap("Continue") }
    private fun note(words: String) = rule.work { e.chats.send(e.me.value!!.id, words) }
    private fun photo(n: Int) = rule.work { e.chats.send(e.me.value!!.id, "", listOf(e.media.prepare(FileKind.IMAGE, "image/jpeg") { it.write(ByteArray(40_000) { i -> (i * n).toByte() }) })) }
    private fun there(start: String) = far.ours().count { it.substringAfter('/').startsWith(start) }
    private fun still() = rule.holds("the copy is there") { e.settings.value.atticLast > 0 && e.attic.now.value == null }
    private fun have() = rule.tap("I have an account")
    private fun signIn(password: String = far.opens) { if (rule.onAllNodes(hasText("I have an account")).fetchSemanticsNodes().isNotEmpty()) have(); rule.write("E-mail address", far.mail); rule.write("Password", password); rule.tap("Connect") }
    private fun connect() { page(); rule.tap("Connect Blomp"); signIn(); type(); type(); still() }
    private fun set(change: (Settings) -> Settings) { rule.work { e.save(change) }; rule.waitForIdle() }

    @Test fun anAddressAPasswordAndTheCode() {
        enter(); note("Lamp oil"); photo(3); page(); rule.see("40 GB free"); rule.gone("Connect Google Drive"); rule.shot("blomp-off"); rule.tap("Connect Blomp"); have(); rule.see("goes to Blomp only"); rule.shot("blomp-sign-in"); far.quota = 40_000_000_000
        signIn(); rule.see("Choose a code of six digits"); rule.gone("Test it"); type(); type(); still(); rule.see("In your Blomp since"); rule.see("The chats, and 1 photo or file"); rule.see(far.mail); rule.see("free there. Tap to type the password again"); rule.shot("blomp-on")
        assertEquals(listOf(1, 1, 1), listOf("key", "chats-", "f-").map(::there)); rule.gone("Keep the chats in Google Drive, too"); assertEquals("nothing to Google", 0, drive.names("").size)
        assertTrue(e.settings.value.atticSeen > 0); assertEquals("Blomp", e.settings.value.atticPlace)
        // The password stands nowhere, and the app begun anew still gets in.
        val all = listOf(bench.phone.root, File(bench.applicationInfo.dataDir)).flatMap { d -> d.walkTopDown().filter { it.isFile } }; assertTrue(all.any { it.name == "cloud.way" })
        assertEquals(emptyList<String>(), all.filter { String(it.readBytes(), Charsets.ISO_8859_1).contains(far.opens) }.map { it.name }); assertEquals("", graph.attics.typed!!.word)
        note("One more"); rule.tap("Copy now"); rule.holds("the last two") { there("chats-") == 2 && e.attic.now.value == null }
        rule.tap("Switch this copy off"); rule.tap("Delete it from my Blomp"); rule.holds("gone there") { far.ours().isEmpty() && graph.attics.typed == null }
    }

    @Test fun aPasswordManagerKnowsTheFields() {
        enter(); page(); rule.tap("Connect Blomp"); have(); val fields = rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().map { it.config.getOrNull(SemanticsProperties.ContentType) }
        assertEquals(2, fields.size); assertTrue("$fields", fields.all { it != null }); assertTrue(fields[0] != fields[1])
    }

    @Test fun eachTroubleHasItsOwnWords() {
        enter(); page(); rule.tap("Connect Blomp"); signIn("not this one"); rule.see("Blomp does not take this address or this password."); rule.shot("blomp-wrong"); assertNull(graph.attics.typed); assertEquals(0, far.files.size)
        rule.write("Password", far.opens); rule.gone("Blomp does not take this address"); far.allowed = false; rule.tap("Connect"); rule.see("does not open its files yet"); far.allowed = true
        far.quota = 5; rule.write("Password", far.opens + " "); rule.write("Password", far.opens); rule.tap("Connect"); rule.see("There is no room left at Blomp.")
        val ask = ShelfTrouble.Why.ASK; fun at(w: ShelfTrouble.Why, d: String = "") = blompTrouble(ShelfTrouble(w, d, Way.BLOMP))
        val all = listOf(at(ask), at(ask, Blomp.LOCKED), at(ask, Blomp.CLOSED), at(ask, Blomp.OLD), at(ask, Blomp.SHUT), at(ShelfTrouble.Why.FULL), at(ShelfTrouble.Why.BUSY), at(ShelfTrouble.Why.ODD), blompTrouble(java.net.UnknownHostException("x")),
            blompTrouble(javax.net.ssl.SSLHandshakeException("x").apply { initCause(java.security.cert.CertificateException(java.security.cert.CertificateNotYetValidException("x"))) }), blompTrouble(javax.net.ssl.SSLHandshakeException("x")))
        assertEquals("${all}", all.size, all.toSet().size); assertTrue("the clock of this phone" in all[9])
    }

    @Test fun theChatsGoToGoogleTooWhenThePersonSaysSo() {
        google.possible = true; google.says = Grant.Answer.No; enter(); note("Lamp oil"); photo(3); connect(); rule.see("Keep the chats in Google Drive, too?"); rule.shot("blomp-both-ask")
        google.says = Grant.Answer.Pass("pass"); rule.tap("Keep them there, too"); rule.holds("the chats are at both") { drive.names("chats-").size == 1 && drive.names("key").size == 1 && e.settings.value.run { atticBeside && atticBesideLast > 0 } }
        rule.gone("Keep the chats in Google Drive, too?"); rule.shot("blomp-both"); assertEquals("no photo", 0, drive.names("f-").size); assertEquals(1, there("f-"))
        // One of them is behind: the page says which, and the other one goes on.
        drive.trouble = { ShelfTrouble(ShelfTrouble.Why.FULL) }; note("Two wicks"); rule.tap("Copy now"); rule.see("The chats in your Google Drive are behind: it is full."); rule.shot("blomp-drive-behind"); rule.holds("Blomp went on") { there("chats-") == 2 && e.settings.value.atticError.isEmpty() }
        drive.trouble = null; rule.tap("Try now"); rule.gone("The chats in your Google Drive are behind"); far.opens = "changed there"; far.endTokens(); note("Three"); rule.tap("Copy now")
        rule.see("Only Blomp is behind."); rule.shot("blomp-behind"); assertEquals(2, drive.names("chats-").size); assertEquals("", e.settings.value.atticBesideError)
        // Not at both any more: what was there goes, and Google gets its permission back.
        rule.tap("Keep the chats in Google Drive, too"); rule.holds("nothing at Google") { drive.names("").isEmpty() && !e.settings.value.atticBeside }; page(); rule.gone("Keep the chats in Google Drive, too?")
    }

    private fun spill(scale: Float = 1f, dark: Boolean = false) {
        google.possible = true; enter(); set { it.copy(textScale = scale, theme = if (dark) app.relay.core.Theme.DARK else app.relay.core.Theme.LIGHT) }; note("Lamp oil"); photo(3); connect(); rule.holds("both hold the chats") { drive.names("chats-").size == 1 && e.attic.now.value == null }
        far.quota = far.files.values.sumOf { it.size.toLong() } + (64L shl 20) + 1_000; photo(5); photo(7); rule.tap("Copy now"); rule.holds("they went on at Google") { drive.names("f-").size == 2 && e.attic.now.value == null }
    }

    @Test fun whenBlompIsFullPhotosGoOnAtGoogle() {
        spill(); assertEquals(1, there("f-")); assertEquals("", e.settings.value.atticError); rule.see("At two places"); rule.see("In your Google Drive: the chats, and 2 photos and files"); rule.shot("points-1-two-places")
        // Two of them leave this phone; whoever wants nothing at Google any more gets them back first.
        rule.work { val f = e.attic; val ids = e.dao.latest(e.me.value!!.id, 10).flatMap { e.dao.files(it.message.guid) }.map { it.id }; e.space.clear(graph.attics.shelf, ids); assertEquals(2, f.onlyThere(first = false).size) }
        rule.tap("Keep the chats in Google Drive, too"); rule.see("2 files lie only in your Google Drive"); rule.shot("points-1-only-there"); assertEquals(2, drive.names("f-").size)
        rule.tap("Bring back first"); rule.see("This phone has not enough room"); assertEquals("nothing is taken away before it is here", 2, drive.names("f-").size)
        ShadowStatFs.registerStats(bench.filesDir.path, 1_000_000, 500_000, 500_000)
        rule.tap("Bring back first"); rule.holds("nothing at Google, and nothing lost") { drive.names("").isEmpty() && !e.settings.value.atticBeside && rule.work { e.attic.onlyThere(first = false).isEmpty() } }
    }

    @Test fun bothFullIsSaidInWords() {
        spill(); drive.limit = 1; photo(9); rule.tap("Copy now"); rule.holds("said") { e.settings.value.atticError == Attic.FULL }; rule.see("No room there"); rule.shot("points-1-full")
    }

    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun twoPlacesOnTheNarrowestPhone() { spill(2f); rule.see("At two places"); rule.shot("points-1-narrow"); assertEquals(emptyList<String>(), rule.stumbles()); assertEquals(emptyList<String>(), rule.crooked().filter { "@" !in it } /* an address may be broken */) }
    @Config(qualifiers = "w800dp-h1280dp-xhdpi") @Test fun twoPlacesOnATabletAtNight() { spill(dark = true); rule.see("At two places"); rule.shot("points-1-tablet"); assertEquals(emptyList<String>(), rule.stumbles()) }

    @Test fun whoAllowedGoogleBeforeIsNotAsked() { google.possible = true; enter(); note("Lamp oil"); connect(); rule.holds("by itself") { e.settings.value.atticBeside && drive.names("chats-").size == 1 }; rule.gone("Keep the chats in Google Drive, too?"); assertEquals(0, google.chosen) }

    @Test fun whoSaysNoIsNotAskedAgain() {
        google.possible = true; google.says = Grant.Answer.No; enter(); note("Lamp oil"); connect(); rule.tap("Only at Blomp"); rule.holds("said") { e.settings.value.atticBesideAsked }; page(); rule.gone("Keep the chats in Google Drive, too?"); rule.see("Keep the chats in Google Drive, too"); assertEquals(0, drive.names("").size)
    }

    /** What 1.4.1 wrote knows nothing of a second place. The copy in the Drive goes on as it was, and the move is offered once. */
    @Test fun aCopyInTheDriveFrom141StaysAndIsOfferedTheMoveOnce() {
        val old = json.decodeFromString(Settings.serializer(), """{"attic":true,"atticLast":1790000000000,"atticMail":"","atticMedia":true}""")
        old.run { assertTrue(attic && atticPlace.isEmpty() && !atticBeside && !atticOffered && atticBefore.isEmpty()); assertTrue(moreRoom(this)); assertFalse(moreRoom(copy(atticOffered = true))); assertFalse(Backups.closes(this, now)) }
        google.possible = true; enter(); note("Lamp oil"); photo(3); page(); rule.tap("Connect Google Drive"); type(); type(); still(); rule.gone("More room for your copy"); set { it.copy(atticOffered = false) }
        rule.see("More room for your copy"); rule.shot("blomp-offer"); val before = drive.names("").toSet(); rule.tap("No, thank you"); rule.gone("More room for your copy"); page(); rule.gone("More room for your copy"); assertEquals(before, drive.names("").toSet()); assertEquals("", e.settings.value.atticPlace)
        set { it.copy(atticOffered = false) }; rule.runOnUiThread { nav.home() }; rule.see("Blomp gives 40 GB free."); rule.shot("blomp-offer-list"); page(); rule.tap("Move to Blomp"); signIn(); type("730264"); type("730264")
        rule.holds("all of it is there") { there("f-") == 1 && e.settings.value.run { attic && atticPlace == "Blomp" } && e.attic.now.value == null }; rule.holds("and the chats at Google, too") { e.settings.value.run { atticBeside && atticBesideLast > 0 } }
        assertEquals("what lay there is not deleted", 1, drive.names("f-").size); assertEquals(1, drive.names("key").size)
    }

    @Test fun onceAYearTheAccountWantsToBeSeen() {
        val day = Engine.DAY; val s = Settings(attic = true, atticPlace = "Blomp", atticSeen = now); assertFalse(Backups.closes(s, now + 303 * day)); assertTrue(Backups.closes(s, now + 305 * day)); assertFalse(Backups.closes(s.copy(atticPlace = ""), now + 305 * day)); assertFalse(Backups.closes(s.copy(attic = false), now + 305 * day))
        enter(); note("Lamp oil"); connect(); val notes = shadowOf(bench.getSystemService(android.app.NotificationManager::class.java)); fun told() = notes.allNotifications.count { it.extras.getCharSequence("android.text").toString().contains("nobody has signed in to for a year") || it.extras.getCharSequence("android.title").toString().contains("Sign in at Blomp") }
        fun remind() = rule.work { Backups.closing(bench, e) }
        remind(); assertEquals(0, e.settings.value.atticNudged); set { it.copy(atticSeen = now - 305 * day) }; remind(); val at = e.settings.value.atticNudged; assertTrue(at > 0); assertEquals("${notes.allNotifications.map { it.extras }}", 1, told())
        remind(); assertEquals("not every day", at, e.settings.value.atticNudged); set { it.copy(atticNudged = now - 13 * day) }; remind(); assertTrue(e.settings.value.atticNudged < now - 12 * day); set { it.copy(atticNudged = now - 15 * day) }; remind(); assertTrue("two weeks later", e.settings.value.atticNudged >= at)
        page(); rule.see("Sign in at Blomp once"); rule.shot("blomp-year"); shadowOf(bench).clearNextStartedActivities(); rule.tap("Open Blomp's page"); assertEquals(Blomp.OWN, generateSequence { shadowOf(bench).nextStartedActivity }.first { it.action == Intent.ACTION_VIEW }.dataString)
        rule.tap("Done"); rule.gone("Sign in at Blomp once"); assertTrue(now - e.settings.value.atticSeen < day); assertEquals(0L, e.settings.value.atticNudged)
    }

    /** Somebody's old phone: the whole copy at Blomp, the chats in the Drive as well. */
    private fun old(): String = rule.work {
        val old = relay.join("Host", "host"); val d = Blomp(File(old.root, "seen"), far.mail, far.opens, "Wagtongue", far.doors(), nap = 1); old.e.attic.shelf = { d }
        old.e.chats.send(old.id, "Lamp oil", listOf(old.e.media.prepare(FileKind.IMAGE, "image/jpeg") { it.write(ByteArray(40_000) { i -> (i * 7).toByte() }) })); until("sent") { old.text(old.id).all { it.state > 0 } }
        old.e.attic.begin(d, "482915"); old.e.save { it.copy(atticBeside = true) }; old.e.attic.saveBeside(drive as Shelf); old.e.attic.save(d); old.id.also { old.close() }
    }

    @Test fun aNewPhoneFindsItAtBlomp() {
        val id = old(); google.possible = true; rule.tap("Restore from a backup"); rule.see("From my Google Drive"); rule.see("either of them will do"); rule.shot("blomp-start"); rule.tap("From Blomp"); rule.see("Is your copy at Blomp?"); rule.shot("blomp-start-ask"); have(); rule.shot("blomp-start-sign-in"); signIn(); rule.see("You chose it when you connected your Blomp."); type()
        rule.holds("the account is here") { e.me.value?.id == id }; rule.see("Notifications"); assertTrue(rule.work { e.dao.latest(id, 10).any { it.message.body == "Lamp oil" } }); rule.holds("it goes on there") { e.settings.value.run { attic && atticPlace == "Blomp" && atticBefore.isEmpty() && atticSeen > 0 } && graph.attics.typed != null }
    }

    @Test fun aNewPhoneFindsTheChatsAtGoogleWhenBlompIsGone() {
        val id = old(); far.files.clear(); google.possible = true; rule.tap("Restore from a backup"); rule.tap("From Blomp"); signIn(); rule.see("There is no copy in your Blomp."); rule.tap("From my Google Drive"); type()
        rule.holds("the account is here") { e.me.value?.id == id }; rule.see("Notifications"); assertTrue(rule.work { e.dao.latest(id, 10).any { it.message.body == "Lamp oil" } }); rule.holds("it goes on at Google") { e.settings.value.run { attic && atticPlace.isEmpty() && atticBefore == "Blomp" } }
        set { it.copy(introDone = true) }; page(); rule.see("Your photos and files lie at Blomp"); rule.shot("blomp-photos-there"); rule.tap("Leave them there"); rule.gone("Your photos and files lie at Blomp")
    }

    private fun looks(name: String, dark: Boolean = false, scale: Float = 1f) {
        google.possible = true; google.says = Grant.Answer.No; enter(); note("Lamp oil"); set { it.copy(textScale = scale, theme = if (dark) app.relay.core.Theme.DARK else app.relay.core.Theme.LIGHT) }
        fun look(what: String) { rule.shot("blomp-$name-$what"); assertEquals("$name $what", emptyList<String>(), rule.stumbles()); assertEquals("$name $what", emptyList<String>(), rule.crooked()) }
        page(); rule.see("Connect Blomp"); look("off"); rule.tap("Connect Blomp"); rule.see("I am new to Blomp"); look("ask"); have(); look("sign-in"); signIn("not this one"); rule.see("Blomp does not take this address"); rule.holds("the button is in sight") { rule.onNodeWithText("Connect").isDisplayed() }; look("wrong")
        rule.write("Password", far.opens); rule.tap("Connect"); type(); type(); still(); rule.see("Keep the chats in Google Drive, too?"); look("both-ask"); google.says = Grant.Answer.Pass("pass"); rule.tap("Keep them there, too"); rule.holds("both") { e.settings.value.atticBesideLast > 0 }; look("on")
        set { it.copy(atticSeen = now - 305 * Engine.DAY) }; page(); rule.see("Sign in at Blomp once"); look("year")
    }
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun byDay() = looks("day")
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun inTheDark() = looks("dark", dark = true)
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun onTheNarrowestPhone() = looks("narrow")
    @Config(qualifiers = "w892dp-h412dp-xhdpi") @Test fun lyingDown() = looks("flat")
    @Config(qualifiers = "w800dp-h1280dp-xhdpi") @Test fun onATablet() = looks("tablet")
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun withDoubleText() = looks("double", scale = 2f)
}
