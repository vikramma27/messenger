package app.relay

import android.app.NotificationManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Attic
import app.relay.core.Engine
import app.relay.core.FileKind
import app.relay.core.FileState
import app.relay.core.Keep
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Shelf
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.Page
import app.relay.ui.lasts
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowStatFs

/** The page about room: what takes it, what may leave this phone, and that nothing goes without the person's word or a whole copy. */
@RunWith(RobolectricTestRunner::class)
class RoomPageTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val bench get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = bench.phone.e
    private val google get() = (bench.graph as BenchGraph).google
    private val cloud get() = (bench.graph as BenchGraph).cloud
    private val nav get() = rule.activity.nav!!
    private lateinit var relay: Relay
    private var other: Phone? = null

    @Before fun setUp() { relay = Relay(); google.possible = true; (bench.graph as BenchGraph).home = relay.door(); wifi() }
    @After fun tearDown() { other?.close(); bench.phone.close(); relay.close() }

    @Suppress("DEPRECATION")
    private fun wifi() { val m = bench.getSystemService(android.net.ConnectivityManager::class.java); shadowOf(m).setActiveNetworkInfo(m.getNetworkInfo(android.net.ConnectivityManager.TYPE_WIFI)) }
    private fun enter() { rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }; rule.see("Chats") }
    private fun page() { rule.runOnUiThread { nav.home(); nav.go(Page.Settings("storage")) }; rule.waitForIdle() }
    private fun bytes(n: Int, size: Int) = ByteArray(size) { i -> (i * n + i / 251).toByte() }
    /** A file sent [days] ago, by default in the notes. */
    private fun old(name: String, kind: Int = FileKind.VIDEO, days: Long = 60, size: Int = 90_000, chat: String? = null) = rule.work {
        val type = when (kind) { FileKind.VIDEO -> "video/mp4"; FileKind.IMAGE -> "image/jpeg"; FileKind.VOICE -> "audio/ogg"; else -> "application/pdf" }
        val g = e.chats.send(chat ?: e.me.value!!.id, "", listOf(e.media.prepare(kind, type, name) { it.write(bytes(name.length, size)) }))
        until("it has gone") { e.dao.message(g)!!.state != 0 }
        e.tx { update(message(g)!!.copy(at = e.now() - days * Engine.DAY)) }
        e.files.file(row(g).path!!).setLastModified(System.currentTimeMillis() - days * Engine.DAY)
        g
    }
    private fun row(g: String) = e.dao.files(g).single()
    private fun here(g: String) = row(g).state == FileState.READY
    private fun copied() = rule.work { e.attic.begin(cloud, "482915"); e.attic.save(cloud) }
    private fun friend(): Phone = rule.work { relay.join("Contact", "contact_one").also { other = it; befriend(bench.phone, it) } }

    @Test fun withoutADriveThePageSaysWhatItNeeds() {
        enter(); val g = old("holiday.mp4"); page()
        rule.see("Videos · 1"); rule.see("Keep a copy in your cloud"); rule.gone("Your Google Drive"); rule.gone("Free up now"); rule.shot("room-off")
        rule.tap("Keep a copy in your cloud"); rule.holds("the page of the copy") { nav.stack.last() == Page.Backup }
        assertTrue(here(g))
    }

    @Test fun aPhoneWithoutGoogleIsOfferedNothingItCannotDo() {
        google.possible = false; enter(); old("holiday.mp4"); page()
        rule.see("Large files"); rule.see("Keep a copy in your cloud"); rule.see("For this, your photos and files have to be in your cloud first."); rule.gone("Google")
    }

    @Test fun whatIsOldLeavesOnceThePersonSaysSo() {
        enter(); val g = old("holiday.mp4"); val new = old("today.mp4", days = 3); val photo = old("beach.jpg", FileKind.IMAGE); val voice = old("voice", FileKind.VOICE)
        cloud.room = Shelf.Room(6_000_000_000, 16_106_127_360); copied(); page()
        assertTrue("nothing without the choice", listOf(g, new, photo, voice).all(::here))
        rule.see("4 photos and files of this app"); rule.see("free of")
        rule.tap("Old videos and files leave this phone"); rule.holds("the old video goes at once") { !here(g) }
        assertTrue(here(new) && here(photo) && here(voice)); rule.see("180 days"); rule.shot("room-on")
        rule.tap("Photos, too"); rule.holds("then the photo") { !here(photo) }; assertTrue(here(new) && here(voice))
        rule.tap("90 days"); rule.holds("remembered") { e.settings.value.clearAfter == 90 }
        assertEquals(FileState.READY, rule.work { e.media.fetch(row(g).id) }); assertArrayEquals(bytes("holiday.mp4".length, 90_000), rule.work { e.media.open(row(g)).use { it.readBytes() } })
        rule.tap("Old videos and files leave this phone"); rule.holds("off again") { e.settings.value.clearAfter == 0 }
    }

    @Test fun freeUpNowShowsWhatCanGoAndTakesOnlyThat() {
        enter(); val g = old("holiday.mp4", size = 300_000); val keep = old("wedding.mp4"); val photo = old("beach.jpg", FileKind.IMAGE); copied(); val late = old("not-there-yet.pdf", FileKind.FILE)
        page(); rule.tap("Free up now")
        rule.see("holiday.mp4"); rule.see("wedding.mp4"); rule.gone("not-there-yet.pdf"); rule.gone("beach.jpg"); rule.shot("room-now")
        rule.tap("wedding.mp4"); rule.tap("Take 1 file off"); rule.holds("the chosen one has gone") { !here(g) }; rule.see("freed")
        assertTrue(here(keep) && here(photo) && here(late))
        // Somebody deletes it there while the list is open: it stays here, and the page says so.
        rule.tap("Free up now"); rule.see("wedding.mp4"); cloud.asked = { n -> cloud.files("f-").filter { it.name.endsWith(n) }.forEach { it.delete() } }
        rule.tap("Take 1 file off"); rule.see("1 file stayed, because the copy could not be confirmed"); assertTrue(here(keep))
        cloud.asked = {}; cloud.trouble = { java.net.SocketException("no network") }; rule.tap("Free up now"); rule.see("No connection"); rule.see("Try again")
        cloud.trouble = null; rule.tap("Try again"); rule.see("Nothing here can go")
    }

    @Test fun whatIsPickedByHandNeedsASecondWordWhenItIsNotInTheDrive() {
        enter(); val b = friend(); val safe = old("in-the-drive.mp4", size = 6_000_000, chat = b.id); copied(); val alone = old("elsewhere.mp4", size = 6_000_000, chat = b.id)
        page(); rule.tap("Large files"); rule.tap("in-the-drive.mp4"); rule.tap("elsewhere.mp4"); rule.tap("Take 2 files off this phone"); rule.see("What lies whole in your Google Drive comes back with a tap."); rule.tap("Take off")
        rule.see("1 file could not be confirmed in your Drive"); assertFalse(here(safe)); assertTrue(here(alone)); rule.shot("room-second-word")
        rule.tap("Keep"); rule.waitForIdle(); assertTrue(here(alone))
        rule.tap("elsewhere.mp4"); rule.tap("Take 1 file off this phone"); rule.tap("Take off"); rule.tap("Take off all the same"); rule.holds("the person said it twice") { !here(alone) }
    }

    @Test fun deletingTheCopyAsksAboutWhatLiesOnlyThere() {
        enter(); val g = old("holiday.mp4"); copied(); rule.work { e.save { it.copy(clearAfter = 30) }; e.space.byItself(cloud) }; assertFalse(here(g))
        rule.runOnUiThread { nav.home(); nav.go(Page.Backup) }
        rule.tap("Tap to use another account"); rule.see("1 file lies only in your Google Drive"); assertEquals("not asked yet", 0, google.chosen); rule.shot("room-other-account")
        rule.runOnUiThread { nav.home() }; rule.waitForIdle(); rule.runOnUiThread { nav.go(Page.Backup) }; rule.gone("1 file lies only in your Google Drive")
        rule.tap("Switch this copy off"); rule.tap("Delete it from my Drive"); rule.see("1 file would be lost"); rule.shot("room-would-be-lost")
        assertEquals("nothing is gone", 1, cloud.names("f-").size); assertTrue(e.settings.value.attic)
        // On a full phone nothing can come back, so nothing is deleted there.
        rule.tap("Bring back, then delete there"); rule.see("This phone has not enough room for"); assertEquals(1, cloud.names("f-").size); assertTrue(e.settings.value.attic)
        ShadowStatFs.registerStats(bench.filesDir.path, 1_000_000, 500_000, 500_000)
        rule.tap("Bring back, then delete there"); rule.holds("the copy is gone") { !e.settings.value.attic }
        assertTrue("and the video is here", here(g)); assertEquals(0, cloud.names("").size)
    }

    @Test fun aNearlyFullDriveIsSaidOnce() {
        enter(); val b = friend(); val got = rule.work { b.e.chats.send(e.me.value!!.id, "", listOf(b.e.media.prepare(FileKind.VIDEO, "video/mp4", "theirs.mp4") { it.write(bytes(3, 80_000)) })).also { g -> until("it came") { e.dao.files(g).singleOrNull()?.state == FileState.READY } } }
        old("mine.mp4", chat = b.id); copied(); val shade = shadowOf(bench.getSystemService(NotificationManager::class.java))
        fun said() = shade.allNotifications.count { it.extras.getCharSequence("android.title")?.contains("nearly full") == true }
        cloud.room = Shelf.Room(7_900, 10_000); rule.work { bench.graph.attics.now(e) }; assertEquals(0, said())
        cloud.room = Shelf.Room(8_100, 10_000); repeat(2) { rule.work { bench.graph.attics.now(e) } }; assertEquals("once", 1, said()); assertTrue(e.settings.value.atticFull)
        page(); rule.see("Your Google Drive is nearly full."); rule.shot("room-nearly-full"); assertEquals(2, cloud.names("f-").size)
        rule.tap("What to do"); rule.see("All photos and files"); rule.shot("room-what"); rule.tap("Only what I sent"); rule.holds("what others sent leaves the Drive") { cloud.names("f-").size == 1 && e.attic.now.value == null }
        assertEquals(Keep.MINE, e.settings.value.atticKeep); assertTrue("and stays here", here(got))
    }

    @Test fun theReasonIsSaidInPlainWords() {
        for (w in listOf(Attic.OFF, Attic.OLD, Attic.BUSY, Attic.MOVED, Attic.CODE)) assertTrue(app.relay.ui.explain(Attic.NoCopy(w)).endsWith("."))
        assertEquals("It is too early to say how long that lasts.", lasts(1_000, null))
        assertEquals("At your pace that lasts for more than ten years.", lasts(1_000_000, 0))
        assertEquals("At your pace that lasts for about 5 years.", lasts(5 * 365 * 100, 100))
        assertEquals("At your pace that lasts for about 6 months.", lasts(180 * 100, 100))
        assertEquals("At your pace that lasts for about 20 days.", lasts(20 * 100, 100)); assertEquals("At your pace it is full in a day or two.", lasts(0, 100))
    }

    /** Every word can be read, whatever the screen: small, with large letters, lying down, wide, by night. */
    private fun looks(name: String, scale: Float = 1f, dark: Boolean = false) {
        enter(); old("holiday.mp4", size = 500_000); old("beach.jpg", FileKind.IMAGE, size = 300_000); old("paper.pdf", FileKind.FILE, size = 200_000); old("voice", FileKind.VOICE, size = 100_000)
        bench.graph.recorded = { 250_000 }; cloud.room = Shelf.Room(13_500_000_000, 16_106_127_360); copied()
        rule.work { e.save { it.copy(clearAfter = 90, textScale = scale, theme = if (dark) Theme.DARK else Theme.LIGHT) } }; page()
        rule.see("Recorded calls"); rule.see("nearly full"); assertEquals(emptyList<String>(), rule.crooked()); assertEquals(emptyList<String>(), rule.stumbles())
        rule.shot("room-$name-1")
        for (t in listOf("180 days", "What goes there")) { scroll(t); assertEquals(emptyList<String>(), rule.crooked()); whole("30 days", "90 days", "180 days"); rule.shot("room-$name-${t.take(4).trim()}") }
        rule.tap("Free up now"); rule.see("Free up now"); rule.see("off: "); rule.onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(hasText("holiday.mp4", substring = true)); assertEquals(emptyList<String>(), rule.crooked()); rule.shot("room-$name-now")
    }
    /** Each of these words stands there to its last letter. */
    private fun whole(vararg words: String) = words.forEach { w ->
        val laid = ArrayList<TextLayoutResult>(); rule.onAllNodes(hasText(w), useUnmergedTree = true).onLast().performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(laid) }
        assertFalse("cut off: $w", laid.first().let { it.isLineEllipsized(it.lineCount - 1) })
    }
    private fun scroll(text: String) { rule.see(text).performScrollTo(); rule.waitForIdle() }

    /** The titles of the settings are read to their last letter, also on a narrow phone with the largest letters. */
    @Config(qualifiers = "w360dp-h740dp-xhdpi", fontScale = 2f) @Test fun everyTitleIsReadToItsEnd() {
        enter(); rule.work { e.save { it.copy(textScale = 1.3f) } }
        val cut = listOf("storage" to "Storage and data", "look" to "Text size and look", "recording" to "Recording calls", "notifications" to "Notifications").filter { (at, title) ->
            rule.runOnUiThread { nav.home(); nav.go(Page.Settings(at)) }; rule.waitForIdle(); rule.shot("title-$at"); !rule.uncut(title)
        }
        assertEquals(emptyList<Pair<String, String>>(), cut)
    }
    @Test fun byDay() = looks("day")
    @Test fun byNight() = looks("night", dark = true)
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun onASmallPhone() = looks("small")
    @Config(qualifiers = "w360dp-h740dp-xhdpi", fontScale = 2f) @Test fun withTheLargestLetters() = looks("large", 1.3f)
    @Config(qualifiers = "w780dp-h360dp-land-xhdpi") @Test fun lyingDown() = looks("lying")
    @Config(qualifiers = "w1000dp-h700dp-xhdpi") @Test fun onATablet() = looks("tablet", dark = true)
}
