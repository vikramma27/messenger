package app.relay

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Attic
import app.relay.core.Engine
import app.relay.core.FileKind
import app.relay.core.FileState
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.ShelfTrouble
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.Page
import app.relay.ui.placeTrouble
import app.relay.work.Dav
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
import org.robolectric.annotation.Config
import java.io.File

/** The copy at a place that is not Google's: chosen, tried, used, changed and left. The place is played on this computer; no real one was asked. */
@RunWith(RobolectricTestRunner::class)
class PlacePageTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val bench get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = bench.phone.e
    private val attics get() = bench.graph.attics
    private val google get() = (bench.graph as BenchGraph).google
    private val drive get() = (bench.graph as BenchGraph).cloud
    private val nav get() = rule.activity.nav!!
    private lateinit var relay: Relay
    private val far = PlayedPlace()
    private val address get() = "${far.base()}/my%20files"
    private val word = "word for the app"

    @Suppress("DEPRECATION")
    @Before fun setUp() {
        relay = Relay(); (bench.graph as BenchGraph).home = relay.door()
        val m = bench.getSystemService(android.net.ConnectivityManager::class.java); org.robolectric.Shadows.shadowOf(m).setActiveNetworkInfo(m.getNetworkInfo(android.net.ConnectivityManager.TYPE_WIFI))
    }
    @After fun tearDown() { bench.phone.close(); relay.close(); far.close() }

    private fun enter() { rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }; rule.see("Chats") }
    private fun page() { rule.runOnUiThread { nav.home(); nav.go(Page.Backup) }; rule.waitForIdle() }
    private fun type(code: String) { code.forEach { rule.tap(it.toString()) }; rule.tap("Continue") }
    private fun note(words: String) = rule.work { e.chats.send(e.me.value!!.id, words) }
    private fun photo(n: Int) = rule.work { e.chats.send(e.me.value!!.id, "", listOf(e.media.prepare(FileKind.IMAGE, "image/jpeg") { it.write(ByteArray(40_000) { i -> (i * n).toByte() }) })) }
    /** Sixty days old, and in the notes only. */
    private fun video(name: String) = rule.work {
        val g = e.chats.send(e.me.value!!.id, "", listOf(e.media.prepare(FileKind.VIDEO, "video/mp4", name) { it.write(ByteArray(90_000) { i -> (i * 3 + i / 251).toByte() }) }))
        until("it has gone") { e.dao.message(g)!!.state != 0 }
        val then = e.now() - 60 * Engine.DAY; e.tx { update(message(g)!!.copy(at = then)) }; e.files.file(e.dao.files(g).single().path!!).setLastModified(then); g
    }
    private fun back() { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }
    private fun there(start: String) = far.ours().count { it.substringAfterLast('/').startsWith(start) }
    private fun still() = rule.holds("the copy is there") { e.settings.value.atticLast > 0 && e.attic.now.value == null }
    private fun fill(at: String = address, password: String = word) { rule.write("Address", at); rule.write("User name", " local_user "); rule.write("Password", password) }
    private fun choose() { rule.tap("Another cloud"); fill(); rule.tap("Test it"); rule.tap("Use this cloud") }
    private fun connect(code: String = "482915") { page(); rule.tap("Use another cloud"); choose(); type(code); type(code); still() }

    @Test fun aPlaceIsTriedBeforeItIsUsed() {
        enter(); note("Lamp oil"); photo(3); page()
        rule.see("Your own copy in the cloud"); rule.tap("Use another cloud"); rule.see("Blomp"); rule.see("Koofr"); rule.see("InfiniCLOUD"); rule.see("New accounts have to wait for a place there"); rule.gone("Google Drive"); rule.shot("place-list")
        rule.tap("Koofr"); rule.see("Make a new password for apps there"); rule.see("E-mail address of your account"); assertTrue("its address is known", rule.onAllNodes(hasSetTextAction() and hasText("https://")).fetchSemanticsNodes().isEmpty()); rule.shot("place-koofr")
        back(); rule.tap("InfiniCLOUD"); rule.see("turn on Apps Connection"); rule.shot("place-infini"); back()
        rule.tap("Another cloud"); fill(password = "not this one"); rule.tap("Test it"); rule.see("The name or the password is not right."); rule.shot("place-wrong")
        assertNull("nothing is kept", attics.typed); assertEquals(0, far.files.size); rule.gone("Use this cloud")
        rule.write("Password", word); rule.gone("The name or the password is not right."); far.room = 5_000_000; rule.tap("Test it"); rule.see("It works"); rule.see("free there"); rule.shot("place-works")
        assertEquals("the small file is gone again", 0, far.files.size); assertNull("and still nothing is kept", attics.typed); assertEquals("", e.settings.value.atticPlace)
        rule.write("User name", "someone_else"); rule.gone("It works"); rule.see("Test it"); rule.write("User name", "local_user"); rule.gone("It works"); rule.tap("Test it")
        rule.tap("Use this cloud"); rule.see("On a new phone it opens your copy, once you have connected the same place."); type("482915"); type("482915"); still()
        rule.see("In your cloud since"); rule.see("The chats, and 1 photo or file"); rule.see("local_user"); rule.see("free there. Tap to type the password again"); rule.shot("place-on")
        assertEquals("cloud", e.settings.value.atticPlace); assertEquals(1, there("f-")); assertEquals(1, there("chats-")); assertEquals(1, there("key")); assertEquals("not a word of it to Google", 0, drive.names("").size)
        note("One more"); rule.tap("Copy now"); rule.holds("the last two") { there("chats-") == 2 && e.attic.now.value == null }
    }

    @Test fun thePasswordStandsNowhere() {
        enter(); note("Lamp oil"); connect()
        val all = listOf(bench.phone.root, File(bench.applicationInfo.dataDir)).flatMap { d -> d.walkTopDown().filter { it.isFile } }
        assertTrue("the way in is kept", all.any { it.name == "cloud.way" }); assertTrue(all.size > 5)
        for (secret in listOf(word, word.replace(' ', '+'), java.util.Base64.getEncoder().encodeToString("local_user:$word".toByteArray()))) {
            assertEquals("in no file as it is", emptyList<String>(), all.filter { f -> f.readBytes().let { String(it, Charsets.ISO_8859_1) }.contains(secret) }.map { it.path })
            assertFalse(e.settings.value.toString().contains(secret)); assertFalse("$secret in a report", Way("cloud", address, "local_user", word).toString().contains(secret))
        }
        assertEquals("", attics.typed!!.word)
        // Begun anew, the app still gets in there without asking.
        val again = app.relay.work.Attics(bench, google, bench.phone.secrets, { drive }, dav = { w, seen -> Dav(seen, w.address, w.user, w.word, "Wagtongue", w.place, nap = 1, plain = true) }).apply { place = { "cloud" } }
        assertEquals("the chats and the key", 2, rule.work { again.shelf.list() }.size)
    }

    @Test fun whatIsWrongIsSaid() {
        enter(); page(); rule.tap("Use another cloud"); rule.tap("Another cloud")
        fun test(words: String, at: String = address, before: () -> Unit = {}) { before(); fill(at); rule.tap("Test it"); rule.see(words); rule.write("Address", "x"); rule.gone(words); assertEquals(0, far.files.size) }
        test("Something answers at this address, but not the way a cloud") { far.bad += 302 }; assertEquals("the password goes to no other address", 0, far.elsewhere)
        test("There is no folder at this address.", "${far.base()}/nothing here")
        test("This address could not show that it is what it says", address.removePrefix("http://"))
        test("This address is not safe for a password.", "ftp://127.0.0.1/x")
        test("is full. Free some space there first.") { far.room = 10 }; far.room = -1
        test("has too much to do at the moment.") { repeat(5) { far.bad += 503 } }
        test("No connection", "http://127.0.0.1:9/dav")
        assertEquals("This address was not found. Check it, and your connection.", placeTrouble(java.net.UnknownHostException("x"), Way.KOOFR))
        assertTrue("password for apps, not the one you sign in with" in placeTrouble(ShelfTrouble(ShelfTrouble.Why.ASK), Way.KOOFR))
        assertNull(attics.typed)
    }

    /** The person made a new password at the place: the old one is not taken any more. */
    @Test fun anotherPasswordAndTheSameCode() {
        enter(); note("Lamp oil"); connect(); far.opens = "a new word"; note("Two wicks")
        rule.tap("Copy now"); rule.see("Your cloud does not take the name or the password any more."); rule.shot("place-ask"); assertEquals(Attic.ASK, e.settings.value.atticError)
        rule.runOnUiThread { nav.home(); nav.go(Page.Settings()) }; rule.see("Your cloud needs its password again")
        page(); rule.tap("Type them again"); assertTrue("the address is still there", rule.onAllNodes(hasSetTextAction() and hasText(address)).fetchSemanticsNodes().isNotEmpty()); rule.see("local_user"); rule.shot("place-again")
        rule.write("Password", "a new word"); rule.tap("Test it"); rule.tap("Use this cloud"); rule.gone("Your cloud does not take the name or the password any more. Nothing new goes there.")
        rule.holds("it goes on") { e.settings.value.atticError.isEmpty() && there("chats-") == 2 && e.attic.now.value == null }; assertEquals("without a new code", 1, there("key"))
    }

    @Test fun aFullPlaceIsSaidAndNothingIsLost() {
        enter(); note("Lamp oil"); connect(); far.room = far.files.values.sumOf { it.bytes.size } + 1_000L; photo(7)
        rule.tap("Copy now"); rule.see("Your cloud is full. Free some space there, or leave photos and files out."); rule.shot("place-full"); assertEquals(Attic.FULL, e.settings.value.atticError)
        far.room = -1; rule.tap("Try again"); rule.holds("then it goes") { there("f-") == 1 && e.settings.value.atticError.isEmpty() && e.attic.now.value == null }
    }

    @Test fun switchedOffThePasswordIsForgotten() {
        enter(); note("Lamp oil"); connect(); rule.tap("Switch this copy off"); rule.see("This phone keeps the password only if files lie nowhere but there."); rule.shot("place-switch-off")
        rule.tap("Switch off and leave it there"); rule.see("Use another cloud")
        rule.holds("nothing leads there any more") { attics.typed == null && e.settings.value.atticPlace.isEmpty() && !e.settings.value.attic }; assertEquals("it stays there", 1, there("chats-"))
        // Back again, with the password typed anew and the code of before.
        page(); rule.tap("Use another cloud"); choose(); rule.holds("the same code goes on") { e.settings.value.run { attic && atticPlace == "cloud" } && e.attic.now.value == null }
        page(); rule.tap("Switch this copy off"); rule.tap("Delete it from my cloud"); rule.holds("gone there") { far.ours().isEmpty() && attics.typed == null && e.settings.value.atticPlace.isEmpty() }
    }

    @Test fun fromGoogleToAnotherPlaceAndBack() {
        org.robolectric.shadows.ShadowStatFs.registerStats(bench.filesDir.path, 1_000_000, 500_000, 500_000)
        google.possible = true; enter(); note("Lamp oil"); val g = video("holiday.mp4"); page(); rule.shot("place-beside-google"); rule.tap("Connect Google Drive"); type("482915"); type("482915"); still(); assertEquals(1, drive.names("f-").size)
        // A file that lies nowhere but in the Drive is asked about first.
        rule.work { e.save { it.copy(clearAfter = 30) }; e.space.byItself(drive) }; assertEquals("it left the phone", 1, rule.work { e.attic.onlyThere() }.size)
        page(); rule.tap("Use another cloud"); rule.see("The copy that lies in Google Drive now stays there"); rule.shot("place-from-google"); choose()
        rule.see("1 file lies only in your Google Drive"); rule.see("In your Drive since"); rule.shot("place-only-there"); assertEquals("", e.settings.value.atticPlace); rule.tap("Bring back first"); rule.see("Choose a code of six digits"); assertEquals("it is here again", FileState.READY, e.dao.files(g).single().state)
        type("730264"); type("730264"); rule.holds("all of it lies there") { there("f-") == 1 && there("chats-") >= 1 && e.settings.value.atticPlace == "cloud" && e.attic.now.value == null }
        assertEquals("what was at Google is still there", 1, drive.names("f-").size); rule.see("In your cloud since")
        rule.tap("Tap to type the password again"); rule.tap("Choose another place"); rule.shot("place-change"); val asked = google.chosen; rule.tap("Google Drive")
        rule.holds("back at Google") { google.chosen == asked + 1 && e.settings.value.run { attic && atticPlace.isEmpty() } && e.attic.now.value == null }; rule.see("In your Drive since")
        assertNull("the password is forgotten", attics.typed); assertFalse(File(bench.noBackupFilesDir, "cloud.way").exists())
    }

    /** Android ended the app while the person looked for the code: the choice of the place is lost, and no code is given to another place. */
    @Test fun anAppThatIsClosedWhileThePlaceIsChosen() {
        google.possible = true; enter(); page(); rule.tap("Use another cloud"); choose(); rule.see("Choose a code of six digits")
        attics.chooseNothing(); rule.runOnUiThread { rule.activity.recreate() }; rule.waitForIdle(); rule.see("Your own copy in the cloud"); rule.gone("Choose a code of six digits")
        assertEquals("", e.settings.value.atticPlace); assertFalse(e.settings.value.attic); assertEquals(0, drive.names("").size)
    }

    @Test fun aNewPhoneFindsTheCopyThere() {
        val old = rule.work { relay.join("Host", "host") }; val dir = File(old.root, "seen")
        val d = Dav(dir, address, "local_user", word, "Wagtongue", "cloud", nap = 1, plain = true); old.e.attic.shelf = { d }
        rule.work { old.e.chats.send(old.id, "Lamp oil"); until("sent") { old.text(old.id).all { it.state > 0 } }; old.e.attic.begin(d, "482915"); old.e.attic.save(d) }
        val id = old.id; old.close()
        rule.tap("Restore from a backup"); rule.gone("From my Google Drive"); rule.see("From another cloud"); rule.see("from Blomp or another cloud with your code of six digits"); rule.shot("place-start"); rule.tap("From another cloud"); rule.shot("place-start-list")
        rule.tap("Another cloud"); fill("${far.base()}/"); rule.tap("Test it"); rule.tap("Use this cloud"); rule.see("There is no copy in your cloud.")
        rule.tap("From another cloud"); choose(); rule.see("You chose it when you connected your cloud."); type("000111"); rule.see("Wrong code. 9 more tries"); rule.shot("place-code")
        type("482915"); rule.holds("the account is here") { e.me.value?.id == id }; rule.see("Notifications")
        assertTrue("the chats are here", rule.work { e.dao.latest(id, 10).any { it.message.body == "Lamp oil" } }); rule.holds("this phone goes on with the copy") { e.settings.value.run { attic && atticPlace == "cloud" } && attics.typed != null }
        note("Two wicks"); rule.work { attics.now(e) }; assertEquals("what is new goes there, too", 2, there("chats-"))
    }

    private fun looks(name: String, dark: Boolean = false, scale: Float = 1f) {
        google.possible = true; enter(); rule.work { e.save { it.copy(textScale = scale, theme = if (dark) app.relay.core.Theme.DARK else app.relay.core.Theme.LIGHT) } }
        fun look(what: String) { rule.shot("place-$name-$what"); assertEquals("$name $what", emptyList<String>(), rule.stumbles()); assertEquals("$name $what", emptyList<String>(), rule.crooked()) }
        page(); rule.see("Use another cloud"); look("off"); rule.tap("Use another cloud"); rule.see("InfiniCLOUD"); look("list")
        rule.tap("InfiniCLOUD"); rule.see("My Page"); look("infini"); back(); rule.tap("Koofr"); look("koofr"); back()
        rule.tap("Another cloud"); fill(); rule.tap("Show the password"); rule.see(word); rule.tap("Hide the password"); rule.tap("Test it"); rule.see("It works"); rule.holds("the button is in sight") { rule.onNodeWithText("Use this cloud").isDisplayed() }; look("works")
        rule.tap("Use this cloud"); type("482915"); type("482915"); still(); rule.see("In your cloud since"); look("on")
    }
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun inTheDark() = looks("dark", dark = true)
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun onTheNarrowestPhone() = looks("narrow")
    @Config(qualifiers = "w892dp-h412dp-xhdpi") @Test fun lyingDown() = looks("flat")
    @Config(qualifiers = "w800dp-h1280dp-xhdpi") @Test fun onATablet() = looks("tablet")
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun withDoubleText() = looks("double", scale = 2f)
}
