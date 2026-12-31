package app.relay

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import app.relay.core.FileKind
import app.relay.core.FileState
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.StickerName
import app.relay.core.Theme
import app.relay.core.Webp
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.Page
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The page of the packs as a person uses it, with the real packs of site/stickers. Pictures in build/shots/packs-*. */
@RunWith(RobolectricTestRunner::class)
class PacksTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val nav get() = rule.activity.nav!!
    private val sets get() = app.graph.freeSets
    private lateinit var relay: Relay
    private lateinit var contact: Phone
    private lateinit var site: HttpServer
    /** The website stops after a part of a file as long as this is set. */
    @Volatile private var holds = false
    @Volatile private var gone = false

    @Before fun setUp() {
        site = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            executor = java.util.concurrent.Executors.newCachedThreadPool { r -> Thread(r).also { it.isDaemon = true } }
            createContext("/stickers/") { x -> val f = File("../../site/stickers", x.requestURI.path.substringAfterLast('/')); runCatching { if (gone || !f.isFile) x.sendResponseHeaders(404, -1) else f.readBytes().let { b -> x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.use { o -> val part = b.size * 2 / 5; o.write(b, 0, part); o.flush(); while (holds) Thread.sleep(20); o.write(b, part, b.size - part) } } }; x.close() }; start()
        }
        packSite = "http://127.0.0.1:${site.address.port}/"; relay = Relay()
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true, backupNoted = true, theme = Theme.LIGHT) } }
        contact = rule.work { relay.join("Contact", "contact_one") }; rule.work { befriend(app.phone, contact) }; rule.see("Chats"); e.media.metered = { false }
    }
    @After fun tearDown() { holds = false; packSite = "http://127.0.0.1:9/"; site.stop(0); contact.close(); app.phone.close(); relay.close() }

    private val size: String get() { val c = rule.activity.resources.configuration; return (if (c.screenWidthDp < 340) "-320" else if (c.screenWidthDp > 700) "-tablet" else "") + if (c.fontScale > 1.5f) "-large" else "" }
    private fun look(page: String) { for ((t, n) in listOf(Theme.LIGHT to "day", Theme.DARK to "night")) { rule.work { e.save { it.copy(theme = t) } }; rule.waitForIdle(); Thread.sleep(500); rule.shot("packs-$page$size-$n") }; assertEquals("on $page$size", emptyList<String>(), rule.stumbles()); assertEquals("on $page$size", emptyList<String>(), rule.crooked()) }
    private val list = SemanticsMatcher("what scrolls") { n -> n.config.getOrNull(SemanticsActions.ScrollToIndex) != null && n.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null }
    private fun to(what: String) { rule.onAllNodes(list).onLast().performScrollToNode(hasContentDescription(what) or hasText(what)); rule.waitForIdle() }
    private fun page(at: String = "") { rule.runOnUiThread { nav.go(Page.Packs(at)) }; rule.see("Sticker packs") }
    /** It opens where it was left. */
    private fun shelf() { rule.runOnUiThread { nav.home(); nav.talk(contact.id) }; rule.see("Message"); rule.tap("Attach"); rule.tap("Sticker"); rule.see("Search stickers"); rule.holds("it is filled") { rule.onAllNodes(hasContentDescription("Sticker: ", substring = true)).fetchSemanticsNodes(false).isNotEmpty() } }

    private fun looks() {
        page(); rule.see("Load the pack More faces"); Thread.sleep(600); look("away"); holds = true; rule.tap("Load the pack More faces"); rule.see("Stop loading More faces"); rule.holds("a part has come") { (sets.going.value["faces"] ?: 0f) > 0.2f }; look("coming")
        holds = false; rule.see("Remove the pack More faces"); look("here"); to("Signs"); look("end")
    }
    @Test @Config(qualifiers = "w360dp-h740dp-xhdpi") fun thePacksLookGood() = looks()
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) fun thePacksLookGoodSmallAndLarge() = looks()
    @Test @Config(qualifiers = "w1000dp-h700dp-land-xhdpi") fun thePacksLookGoodOnATablet() = looks()

    /** From the shelf to the pack, one of it sent, seen by the other person who has no pack, and the pack removed: the chat keeps what was sent. */
    @Test fun aPackIsLoadedUsedAndRemoved() {
        shelf(); to("More packs"); rule.tap("More packs"); to("Load the pack Animals"); rule.tap("Load the pack Animals"); rule.see("Loaded: Animals"); assertEquals(setOf("animals"), sets.here.value)
        shelf(); val x = sets.packs.first { it.id == "animals" }.all.first { it.file == "1f43c" }; val says = "Sticker: ${x.means}"; to(says); rule.tap(says)
        val f = rule.work { var f: app.relay.core.FileRow? = null; until("it arrives") { f = contact.e.tx { latest(e.me.value!!.id, 50) }.flatMap { it.files }.firstOrNull { it.kind == FileKind.STICKER && it.state == FileState.READY }; f != null }; f!! }
        assertEquals("image/webp", f.mime); assertEquals(x.id, StickerName.read(f.name)!!.id); assertTrue(Webp.look(contact.e.media.open(f).use { it.readBytes() }).moves); assertEquals(listOf("free:${x.id}"), rule.work { e.stickers.used.first() })
        shelf(); to("Remove the pack Animals"); rule.tap("Remove the pack Animals"); rule.see("You can load it again at any time."); rule.tap("Remove"); rule.holds("it is gone") { sets.here.value.isEmpty() }; rule.gone("Remove the pack Animals"); rule.see(says)
    }

    @Test fun loadingIsStoppedByTouch() {
        page("animals"); holds = true; rule.see("Load the pack Animals"); rule.tap("Load the pack Animals"); rule.holds("a part has come") { (sets.going.value["animals"] ?: 0f) > 0.2f }
        rule.tap("Stop loading Animals"); rule.see("Load the pack Animals"); assertTrue(sets.here.value.isEmpty()); rule.gone("No connection")
    }

    @Test fun aPackThatIsNotThereSaysSo() { gone = true; page("signs"); rule.see("Load the pack Signs"); rule.tap("Load the pack Signs"); rule.see("Our website does not have this pack at the moment."); rule.see("Load the pack Signs") }

    @Test fun overMobileDataItIsAskedFirst() {
        e.media.metered = { true }; page("signs"); rule.see("Load the pack Signs"); rule.tap("Load the pack Signs"); rule.see("Use mobile data for it?"); rule.tap("Cancel"); assertTrue(sets.going.value.isEmpty() && sets.here.value.isEmpty())
        rule.tap("Load the pack Signs"); rule.tap("Load it"); rule.see("Remove the pack Signs")
    }

    /** What is not on this phone yet is found too, and leads to its pack. */
    @Test fun theSearchKnowsThePacksThatAreNotHere() {
        shelf(); rule.tap("Search stickers"); rule.write("A word or an emoji", "kutta"); rule.see("in this pack, which is not on this phone yet"); rule.shot("packs-found"); rule.tap("Animals"); rule.see("Sticker packs"); rule.see("Load the pack Animals")
    }
}
