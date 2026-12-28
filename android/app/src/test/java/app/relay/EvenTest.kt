package app.relay

import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasScrollToNodeAction
import android.graphics.Bitmap
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyChild
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import app.relay.core.CallEnd
import app.relay.core.CallNote
import app.relay.core.CallRow
import app.relay.core.Content
import app.relay.core.GameInvite
import app.relay.core.SendState
import app.relay.games.action
import app.relay.core.FileKind
import app.relay.core.LinkCard
import app.relay.core.Meet
import app.relay.core.Message
import app.relay.core.MessageKind
import app.relay.core.PersonCard
import app.relay.core.Phone
import app.relay.core.Place
import app.relay.core.Poll
import app.relay.core.Relay
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.json
import app.relay.core.until
import app.relay.ui.Page
import app.relay.ui.Spot
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import kotlin.math.abs

/** What belongs together stands evenly: the cards of a chat end at one edge, the time stands at the edge of each of them, a heading stands in line with what it is over. */
@RunWith(RobolectricTestRunner::class)
class EvenTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val bench get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = bench.phone.e
    private val me get() = e.me.value!!.id
    private lateinit var relay: Relay
    private lateinit var other: Phone

    @Before fun setUp() {
        relay = Relay()
        other = rule.work { relay.join("Contact", "contact_one") }
        rule.work { e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) }; befriend(bench.phone, other) }
        rule.see("Chats")
    }
    @After fun tearDown() { other.close(); bench.phone.close(); relay.close() }

    private fun go(p: Page) { rule.runOnUiThread { rule.activity.nav!!.go(p) }; rule.waitForIdle() }
    private val dense get() = rule.activity.resources.displayMetrics.density
    private fun Rect.inDp() = Rect(left / dense, top / dense, right / dense, bottom / dense)
    private fun box(t: String): Rect = rule.see(t).let { rule.onAllNodes(hasText(t, substring = true), useUnmergedTree = true).onFirst().fetchSemanticsNode().boundsInRoot.inDp() }
    private fun even(what: String, a: Float, b: Float) = assertTrue("$what: $a and $b", abs(a - b) <= 1f)

    private fun picture() = ByteArrayOutputStream().also { o ->
        Bitmap.createBitmap(640, 420, Bitmap.Config.ARGB_8888).apply {
            val c = android.graphics.Canvas(this); val p = android.graphics.Paint(1)
            c.drawColor(0xFFB8CBC4.toInt()); p.color = 0xFF4A6A8A.toInt(); c.drawCircle(310f, 240f, 130f, p); p.color = 0xFF3A4A3A.toInt(); c.drawRect(0f, 330f, 640f, 420f, p)
        }.compress(Bitmap.CompressFormat.JPEG, 85, o)
    }.toByteArray()

    /** One of everything that can stand in a chat, the plain words between them. */
    private fun everything() = rule.work {
        val asked = other.e.chats.send(me, "Nine at the gate"); until("it arrives") { e.dao.message(asked) != null }
        val sent = ArrayList<String>(); val to = other.id; val chats = e.chats; val media = e.media
        suspend fun photo(kind: Int = FileKind.IMAGE) = media.prepare(kind, "image/jpeg", "lake.jpg") { it.write(picture()) }
        suspend fun sound(kind: Int, name: String) = media.prepare(kind, "audio/ogg", name, millis = 14_000, wave = "adgkmpsvyvspmkgdadgkorux") { it.write(ByteArray(3_000) { b -> b.toByte() }) }
        sent += chats.send(to, "Yes", reply = e.dao.message(asked))
        sent += chats.send(to, "The lake", listOf(photo()))
        sent += chats.send(to, "", listOf(photo()))
        sent += chats.send(to, "", listOf(photo().copy(once = true)))
        sent += chats.send(to, "", listOf(media.prepare(FileKind.FILE, "application/pdf", "Plan of the flat.pdf") { it.write(ByteArray(48_000)) }))
        sent += chats.send(to, "Read it", listOf(media.prepare(FileKind.FILE, "text/plain", "Notes.txt") { it.write(ByteArray(900)) })) // a file with words under it
        sent += chats.send(to, "", listOf(sound(FileKind.VOICE, "")))
        sent += chats.send(to, "", listOf(sound(FileKind.AUDIO, "Morning tune.ogg")))
        sent += chats.send(to, "", listOf(photo(FileKind.STICKER)))
        chats.sendPlace(to, Place(48.2, 16.37, label = "The fountain"))
        chats.sendPoll(to, Poll("Where on Sunday?", listOf("The hills", "The lake")))
        chats.sendMeet(to, Meet("Picnic by the lake", e.now() + 24 * 3_600_000L))
        chats.sendCard(to, PersonCard("Guest", listOf("+1 555 0100")))
        sent += chats.send(to, "Look: https://example.org/", link = LinkCard("https://example.org/", "An example", "A page that stands for others"))
        until("everything has gone: until then a file waits, and moves down when it goes") { sent.all { g -> e.dao.message(g)!!.state != SendState.WAITING } }
        e.tx { add(Message(guid = "a-call", chat = to, sender = to, mine = false, at = e.now(), kind = MessageKind.CALL, extra = json.encodeToString(CallNote.serializer(), CallNote(false, 0, 45_000)))) }
    }

    /** The chat and the list of calls say the length of a call in the same way; one of less than a second has none. */
    @Test fun aCallIsAsLongInTheChatAsInTheList() {
        val long = listOf(400L, 45_000L, 391_000L, 3_990_000L)
        rule.work { val to = other.id; e.tx { long.forEachIndexed { i, ms -> add(Message(guid = "a-call-$i", chat = to, sender = me, mine = true, at = e.now() - 60_000L * (9 - i), kind = MessageKind.CALL, extra = json.encodeToString(CallNote.serializer(), CallNote(i % 2 == 1, CallEnd.DONE, ms)))) } } }
        rule.runOnUiThread { rule.activity.nav!!.talk(other.id) }
        for (t in listOf("Tap to call", "45 s", "6 min", "1 h 6 min")) rule.see(t); rule.waitForIdle(); rule.shot("even-call-lengths")
    }

    /** Every message on the page: what it is, and where it stands. */
    private fun messages() = rule.onAllNodes(SemanticsMatcher("a message") { n -> n.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it.startsWith("You: ") || it.startsWith("Contact: ") } == true }, useUnmergedTree = true)
        .fetchSemanticsNodes().map { it.config[SemanticsProperties.ContentDescription].first() to it.boundsInRoot.inDp() }

    private fun looks(name: String, theme: Int = Theme.LIGHT, scale: Float = 1f, wide: Float = 288f) {
        everything(); rule.work { e.save { it.copy(theme = theme, textScale = scale) } }
        rule.runOnUiThread { rule.activity.nav!!.talk(other.id) }; rule.see("Nine at the gate"); rule.see("Where on Sunday?"); rule.waitForIdle(); rule.shot("even-$name")
        val all = messages(); assertTrue("all of them are on the page: ${all.map { it.first }}", all.size >= 16)
        val times = rule.onAllNodes(hasTestTag("time"), useUnmergedTree = true).fetchSemanticsNodes().map { it.boundsInRoot.inDp() }
        val plain = all.filter { (said, _) -> listOf("Nine at the gate", ": Yes", "Look: https").any { it in said } }
        val sticker = all.filter { (_, at) -> at.width < 200f }
        for ((said, at) in all) {
            val own = times.filter { it.center.y in at.top..at.bottom && it.center.x in at.left..at.right }
            assertEquals("$name: one time in \"$said\" at $at, there is $own", 1, own.size)
            assertTrue("$name: the time of \"$said\" stands at the edge of its card: $at, $own", at.right - own[0].right in 4f..22f)
        }
        val cards = all - plain.toSet() - sticker.toSet()
        assertTrue("$name: enough kinds of cards: ${cards.map { it.first }}", cards.size >= 12)
        for ((said, at) in cards) assertEquals("$name: \"$said\" is as wide as every card: ${cards.map { (s, r) -> s.take(24) to r.width }}", wide, at.width, 1.5f)
        // The quote fills the card it stands in.
        val answer = all.first { ": Yes" in it.first }.second
        val quote = rule.onAllNodes(hasText("Nine at the gate", substring = true) and hasClickAction()).fetchSemanticsNodes().map { it.boundsInRoot.inDp() }.first { it.center.y in answer.top..answer.bottom }
        even("$name: the quote begins and ends with its card", quote.left - answer.left, answer.right - quote.right)
        assertEquals(name, emptyList<String>(), rule.stumbles())
    }

    @Config(qualifiers = "w412dp-h4200dp-xhdpi") @Test fun everyCardOfAChatEndsAtOneEdge() = looks("light")
    @Config(qualifiers = "w412dp-h4200dp-xhdpi") @Test fun alsoInTheDark() = looks("dark", Theme.DARK)
    @Config(qualifiers = "w412dp-h6000dp-hdpi") @Test fun alsoWithDoubleText() = looks("double", scale = 2f)
    @Config(qualifiers = "w320dp-h4200dp-xhdpi") @Test fun alsoOnTheNarrowestPhone() = looks("narrow", wide = (320f - 32f - 14f) * 0.86f)

    /** In a real picture the drawing and the button of a game stood 5 dp from the edge of their card, the words 5 dp from the other one, and the time 12. */
    private fun games(name: String, theme: Int = Theme.LIGHT, scale: Float = 1f, wide: Float = 288f) {
        rule.work {
            val t = bench.graph.tables; val net = other.e.net()
            val open = t.create("words", 0); val full = t.create("beads", 0); net.joinRoom(full.id, full.secret); t.load(full.id)
            val done = t.create("words", 0); net.joinRoom(done.id, done.secret); t.op(done.id, "start"); net.play(done.id, action("stop")); e.net().play(done.id, action("stop")); t.load(done.id)
            fun of(n: Int, room: String, kind: String, secret: String, mine: Boolean = true) = Message(guid = "a-game-$n", chat = other.id, sender = if (mine) me else other.id, mine = mine, at = e.now() + n, kind = MessageKind.GAME, state = SendState.SENT, extra = json.encodeToString(Content.serializer(), GameInvite(room, kind, secret, 0)))
            e.tx { add(of(1, open.id, "words", open.secret)); add(of(2, full.id, "beads", full.secret)); add(of(3, done.id, "words", done.secret)); add(of(4, "a room not known here", "carrom", "secret", false)) }
            e.save { it.copy(theme = theme, textScale = scale) }
        }
        rule.runOnUiThread { rule.activity.nav!!.talk(other.id) }; rule.see("Finished"); rule.see("2 of 2 players"); rule.see("1 of 6 players"); rule.see("Rosewood"); rule.shot("even-games-$name")
        fun all(m: SemanticsMatcher) = rule.onAllNodes(m, useUnmergedTree = true).fetchSemanticsNodes().map { it.boundsInRoot.inDp() }
        val cards = messages(); assertEquals("${cards.map { it.first }}", 4, cards.size)
        val signs = all(hasTestTag("game-sign")); val times = all(hasTestTag("time")); val keys = all(hasClickAction() and hasAnyChild(hasText("Open") or hasText("Join")))
        val words = all(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text))
        for ((said, at) in cards) {
            fun List<Rect>.here() = filter { it.center.y in at.top..at.bottom && it.center.x in at.left..at.right }
            val sign = signs.here().single(); val time = times.here().single(); val key = keys.here().single(); val text = words.here()
            val where = "$name: \"$said\" at $at, sign $sign, key $key, time $time"
            assertEquals("$where: as wide as every card", wide, at.width, 1.5f)
            assertEquals("$where: the drawing", 12f, sign.left - at.left, 1f); assertEquals("$where: the button", 12f, key.left - at.left, 1f)
            assertEquals("$where: the time", 12f, at.right - time.right, 1.5f)
            assertTrue("$where: the words $text", text.all { at.right - it.right >= 11f && it.left - at.left >= 11f })
            assertEquals("$where: above", 12f, minOf(sign.top, text.minOf { it.top }) - at.top, 1.5f)
            assertTrue("$where: below", at.bottom - maxOf(key.bottom, time.bottom) in 10.5f..14f)
        }
        assertEquals(name, emptyList<String>(), rule.stumbles())
    }

    @Config(qualifiers = "w412dp-h1200dp-xhdpi") @Test fun theCardOfAGameHasTheMarginOfEveryCard() = games("light")
    @Config(qualifiers = "w412dp-h1200dp-xhdpi") @Test fun theCardOfAGameInTheDark() = games("dark", Theme.DARK)
    @Config(qualifiers = "w320dp-h1900dp-xhdpi") @Test fun theCardOfAGameWithDoubleTextOnTheNarrowestPhone() = games("double-narrow", scale = 2f, wide = (320f - 32f - 14f) * 0.86f)

    @Test fun whatBringsSomebodyInStandsInLineWithTheNames() {
        rule.see("Bring somebody in"); rule.shot("even-list")
        even("the name of a chat and the row below", box("Contact").left, box("Bring somebody in").left)
    }

    @Test fun headingsStandInLineWithWhatTheyAreOver() {
        go(Page.NewGroup(temporary = true)); rule.see("ENDS AFTER"); rule.shot("even-group")
        even("Name and Ends after", box("Name").left, box("ENDS AFTER").left); even("Name and Members", box("Name").left, box("MEMBERS").left)
        rule.see("Then the group and its messages are erased on every phone")
        rule.runOnUiThread { rule.activity.nav!!.back() }
        go(Page.Settings("privacy")); rule.tap("Lock the app"); rule.see("What opens the app?"); rule.shot("even-lock")
        even("the question and its answers", box("What opens the app?").left, box("A code of your own").left)
    }

    /** Somebody who sets larger letters in the app has them in every window: the pages grew, but the menus, the questions and the sheets kept the size of the phone. */
    @Config(qualifiers = "w412dp-h2000dp-xhdpi") @Test fun theChosenLettersAreAlsoInMenusQuestionsAndSheets() {
        fun letters(t: String): Pair<String, Float> {
            rule.see(t); val laid = ArrayList<TextLayoutResult>()
            rule.onAllNodes(hasText(t), useUnmergedTree = true).onFirst().fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!.invoke(laid)
            return t to laid.first().layoutInput.let { i -> with(i.density) { i.style.fontSize.toPx() } } / dense
        }
        fun all(name: String): List<Pair<String, Float>> {
            val out = ArrayList<Pair<String, Float>>()
            rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.talk(other.id) }; rule.tap("More"); out += letters("Scheduled messages"); rule.shot("even-letters-menu-$name")
            fun row(t: String) = rule.onAllNodes(hasText(t), useUnmergedTree = true).onFirst().fetchSemanticsNode().boundsInRoot
            assertTrue("two entries of the menu stand together like one", row("Scheduled messages").top - row("Lists, notes and reminders").bottom >= 10 * dense)
            rule.tap("Chat details"); rule.tap("Block Contact"); out += letters("Block Contact?"); out += letters("Messages and calls from them no longer reach you. You stay in shared groups."); out += letters("Cancel"); rule.shot("even-letters-question-$name"); rule.tap("Cancel")
            rule.runOnUiThread { rule.activity.nav!!.home() }; go(Page.Settings("privacy")); rule.tap("Lock the app"); out += letters("What opens the app?"); out += letters("A code of your own"); rule.shot("even-letters-sheet-$name")
            rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle()
            return out
        }
        rule.work { e.save { it.copy(textScale = 1.5f) } }; val large = all("large"); assertEquals("nothing is broken by it", emptyList<String>(), rule.stumbles())
        rule.work { e.save { it.copy(textScale = 1f) } }; val usual = all("usual")
        val page = Density(dense, 1.5f) // as on the pages: Android lets a title grow less than small words
        for ((a, b) in usual zip large) assertEquals("${a.first}: ${a.second} and ${b.second}", with(page) { a.second.sp.toPx() } / dense, b.second, 0.3f)
    }

    /** A big button over the whole pane of a tablet is a bar, not a button: it keeps the width of a hand, and the words over it begin where it begins. */
    @Config(qualifiers = "w1280dp-h800dp-mdpi")
    @Test fun aBigButtonKeepsItsSizeOnATablet() {
        go(Page.Backup); rule.see("Backup"); rule.shot("even-tablet-backup")
        rule.onNode(hasText("Use a folder") and hasClickAction()).performScrollTo(); rule.waitForIdle()
        val all = rule.onAllNodes(hasText("Use a folder") and hasClickAction()).fetchSemanticsNodes().map { it.boundsInRoot.inDp() }
        assertTrue("the button is there: ${rule.words()}", all.isNotEmpty())
        for (at in all) assertTrue("$at", at.width in 280f..480.5f)
        val words = rule.see("The same, as one encrypted file").fetchSemanticsNode().boundsInRoot.inDp()
        assertTrue("one column: $words over $all", all.all { abs(it.left - words.left) <= 5f } && words.right <= all.maxOf { it.right } + 1f)
        rule.tap("Use a folder"); rule.see("Your recovery key"); rule.shot("even-tablet-key")
        val copy = rule.onAllNodes((hasText("Copy") or hasText("I have written it down")) and hasClickAction()).fetchSemanticsNodes().map { it.boundsInRoot.inDp() }; val told = rule.see("Write this down").fetchSemanticsNode().boundsInRoot.inDp()
        assertTrue("one column: $told over $copy", copy.isNotEmpty() && copy.all { abs(it.left - told.left) <= 1f })
        go(Page.Vault); val place = rule.see("Photos, documents and notes in the vault").fetchSemanticsNode().boundsInRoot.inDp(); rule.shot("even-tablet-vault")
        val pin = rule.onAllNodes(hasText("Choose a PIN") and hasClickAction()).fetchSemanticsNodes().single().boundsInRoot.inDp()
        assertTrue("one column: $place over $pin", abs(place.left - pin.left) <= 1f && place.right <= pin.right + 1f)
    }

    /** The length of a call stands at the end of its thread, whole on every phone: in the line of words "Outgoing video call · 06:30" once ended in dots. */
    private fun aCallIsReadToItsEnd(name: String) {
        rule.work { val t = e.now() - 7_200_000; e.chats.saveCall(CallRow("a", other.id, me, true, true, t, t + 1_000, t + 391_000, CallEnd.DONE, true)); e.chats.saveCall(CallRow("b", other.id, me, true, true, t - 9_000_000, t - 8_999_000, t - 5_009_000, CallEnd.DONE, true)) }
        rule.runOnUiThread { rule.activity.nav!!.tab = Spot.CALLS }; rule.waitUntil(20_000) { runCatching { rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("6 min", substring = true)) }.isSuccess }; rule.shot("even-calls-$name")
        // With the largest letters the calls lie below the edge of the screen, in the first two hours of a day even the first one (above it stands "Yesterday", not "Today"): the cloth and the hint about locked phones are above them.
        for (t in listOf("6 min", "1 h 6 min")) { rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(t, substring = true)); rule.see(t); assertTrue("$t is read to its end", rule.uncut(t)) }
        assertEquals("nothing is broken by it", emptyList<String>(), rule.stumbles())
    }
    @Config(qualifiers = "w360dp-h780dp-xhdpi") @Test fun theLengthOfACallIsWholeOnANarrowPhone() = aCallIsReadToItsEnd("narrow")
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun theLengthOfACallIsWholeOnTheNarrowestPhone() = aCallIsReadToItsEnd("small")
    @Config(qualifiers = "w360dp-h780dp-xhdpi", fontScale = 2f) @Test fun theLengthOfACallIsWholeWithDoubleText() = aCallIsReadToItsEnd("double")

    /** Found chats, messages and files are one list: a face or a picture in the first column, names and titles in the second. */
    @Test fun whatIsFoundStandsInTheSameColumns() {
        val sent = rule.work {
            val doc = e.media.prepare(FileKind.FILE, "application/pdf", "Contact sheet.pdf") { it.write(ByteArray(900)) }
            val file = e.chats.send(other.id, "", listOf(doc)); until("the file has gone: until then it waits, and moves down when it goes") { e.dao.message(file)!!.state != SendState.WAITING }
            e.chats.send(other.id, "Who has the contact of the bakery?")
        }
        rule.see("Who has the contact"); rule.tap("Search"); rule.write("Search chats and messages", "contact"); rule.see("MESSAGES"); rule.see("FILES"); rule.see("Contact sheet.pdf"); rule.shot("even-search-all")
        val hit = box("Contact · You").left
        even("a message and a file", hit, box("Contact sheet.pdf").left)
        val name = rule.onAllNodes(hasText("Contact"), useUnmergedTree = true).fetchSemanticsNodes().map { it.boundsInRoot.inDp().left }
        assertTrue("a chat and a message: $name and $hit", name.any { abs(it - hit) <= 1f })
        go(Page.MessageInfo(sent)); rule.see("Details"); rule.see("Delivered"); rule.shot("even-details")
    }

    /** Eight lines of three words beside the switch of the maps: a longer explanation goes below, over the whole card. */
    @Test fun aLongExplanationIsNotSqueezedBesideItsSwitch() {
        go(Page.Settings("privacy")); val words = "Pictures of streets and the search for places"
        rule.onAllNodes(hasText(words, substring = true)).onFirst().performScrollTo(); rule.shot("even-explained")
        val wide = rule.activity.window.decorView.width / dense; val at = box(words)
        assertTrue("$at of $wide", at.width > wide * 0.68f); assertTrue("it is read to its end", rule.uncut(words))
    }

    /** The arrow to an older find was one with a stem, the other one without. A field with a button inside stands as high as its neighbour. */
    @Test fun pairsArePairs() {
        rule.work { e.chats.send(other.id, "Bread and salt") }
        rule.runOnUiThread { rule.activity.nav!!.talk(other.id) }; rule.see("Bread and salt")
        rule.tap("More"); rule.tap("Search in this chat"); rule.write("Search in this chat", "bread"); rule.see("1 of 1"); rule.shot("even-search")
        fun key(n: String) = rule.onAllNodes(hasContentDescription(n)).onFirst().fetchSemanticsNode().boundsInRoot.inDp()
        even("older and newer", key("Older").center.y, key("Newer").center.y); even("their size", key("Older").height, key("Newer").height)
        rule.runOnUiThread { rule.activity.nav!!.home() }
        go(Page.GiveCard(other.id)); rule.see("From your address book"); rule.see("Type it in"); rule.shot("even-give-card")
        even("both ways to give a card", box("From your address book").left, box("Type it in").left)
    }

    /** With large letters on a narrow phone the last name touched the edge of the screen. All five have one size and air on both sides. */
    private fun air(scale: Float) {
        rule.work { e.save { it.copy(textScale = scale) } }; rule.waitForIdle(); rule.shot("even-bar-$scale")
        val wide = rule.activity.window.decorView.width / dense
        val names = rule.onAllNodes(hasTestTag("place"), useUnmergedTree = true).fetchSemanticsNodes().map { it.boundsInRoot.inDp() }.sortedBy { it.left }
        assertEquals("$names", 5, names.size)
        assertTrue("the edges, $scale: $names", names.first().left >= 3f && names.last().right <= wide - 3f)
        names.zipWithNext { a, b -> assertTrue("$scale: $a beside $b", b.left - a.right >= 4f); even("one size", a.height, b.height) }
    }
    /** With double text "Play" stood alone in a second row under Message, Call and Video. A group has five such ways. */
    private fun ways(name: String) {
        val g = rule.work { e.chats.createGroup("Circle", listOf(other.id)) }
        for ((page, count) in listOf(Page.Info(other.id) to 4, Page.Info(g) to 5)) {
            go(page); rule.see("Message"); rule.shot("even-ways-$name-$count")
            val all = rule.onAllNodes(hasTestTag("way"), useUnmergedTree = true).fetchSemanticsNodes()
            assertEquals(name, count, all.size)
            val at = all.map { it.boundsInRoot.inDp() }.sortedBy { it.left }
            at.zipWithNext { a, b -> even("$name: one row", a.top, b.top); even("$name: one size", a.height, b.height); assertTrue("$name: $a beside $b", b.left - a.right >= 4f) }
            all.forEach { n -> val l = mutableListOf<TextLayoutResult>(); n.config[SemanticsActions.GetTextLayoutResult].action!!(l); assertTrue("$name: a name is cut", l[0].lineCount == 1 && !l[0].isLineEllipsized(0) && l[0].getLineRight(0) <= l[0].size.width + 1f) }
            val wide = rule.activity.window.decorView.width / dense
            assertTrue("$name: air to the edge: $at", at.first().left >= 12f && at.last().right <= wide - 12f)
        }
    }
    @Test fun theWaysToAPersonStandInOneRow() = ways("usual")
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun theWaysToAPersonStandInOneRowWithDoubleText() = ways("double")
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun theNamesInTheBarKeepAirToTheEdge() { air(1f); air(2f); rule.runOnUiThread { rule.activity.nav!!.tab = Spot.ASSISTANT }; air(2f) }
}
