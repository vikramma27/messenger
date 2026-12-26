package app.relay

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Asking
import app.relay.core.Bond
import app.relay.core.Contact
import app.relay.core.Kv
import app.relay.core.Member
import app.relay.core.MessageKind
import app.relay.core.Online
import app.relay.core.Phone
import app.relay.core.Receipt
import app.relay.core.Relay
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.json
import app.relay.core.until
import app.relay.ui.Page
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The pages of a group of a hundred people: finding somebody, their rights, who read a message, letting in, and what is said when an app is too old. */
@RunWith(RobolectricTestRunner::class)
class LargeGroupAppTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val nav get() = rule.activity.nav!!
    private lateinit var relay: Relay
    private lateinit var other: Phone
    private lateinit var g: String

    @Before fun setUp() { relay = Relay() }
    @After fun tearDown() { other.close(); app.phone.close(); relay.close() }

    private fun id(i: Int) = "guest-$i-".padEnd(26, 'x')
    /** This person's group with [n] people: the contact, and guests whom the service does not know. */
    private fun begin(n: Int, scale: Float = 1f) {
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true, backupNoted = true, theme = Theme.LIGHT, textScale = scale) } }
        other = rule.work { relay.join("Contact", "contact_one") }; rule.work { befriend(app.phone, other) }
        g = rule.work { e.chats.createGroup("Kites over the lake", listOf(other.id)) }
        rule.work { until("the group is there") { other.e.dao.chat(g) != null } }
        rule.work { e.tx { for (i in 1..n - 2) { put(Contact(id(i), "Guest $i", "guest_$i", bond = Bond.FRIEND)); put(Member(g, id(i), false)) } } }
        rule.see("Chats")
    }
    private fun go(p: Page) { rule.runOnUiThread { nav.home(); nav.go(p) }; rule.waitForIdle() }
    /** By day and by night; nothing on the page is without a name or too small. */
    private fun both(name: String) {
        for (t in listOf(Theme.LIGHT, Theme.DARK)) { rule.work { e.save { it.copy(theme = t) } }; rule.shot("hundred-$name-${if (t == Theme.LIGHT) "day" else "night"}") }
        assertEquals("on \"$name\"", emptyList<String>(), rule.stumbles())
        rule.work { e.save { it.copy(theme = Theme.LIGHT) } }
    }

    private fun pages(name: String, scale: Float = 1f) {
        begin(100, scale)
        // The page of the group shows a few and leads to all.
        go(Page.Info(g)); rule.see("100 MEMBERS"); rule.see("All 100 members"); rule.gone("Guest 57"); both("$name-group")
        rule.see("All 100 members").performScrollTo(); rule.shot("hundred-$name-few")
        // The small head: a title of two lines stands above the seam of the cloth, not on it.
        if (name != "lying") rule.onNode(androidx.compose.ui.test.hasText("Kites over the lake") and androidx.compose.ui.test.isHeading()).fetchSemanticsNode().let { n ->
            val top = n.boundsInRoot.top / n.layoutInfo.density.density; val end = n.boundsInRoot.bottom / n.layoutInfo.density.density
            assertTrue("the title stands from $top to $end", top >= 0f && end <= 50f)
        }
        rule.tap("All 100 members"); rule.see("You"); both("$name-members")
        rule.write("Search", "guest 57"); rule.see("Guest 57"); rule.gone("Guest 5"); both("$name-found")
        rule.tap("Guest 57"); rule.see("Remove from the group"); rule.shot("hundred-$name-member")
        rule.tap("Make admin"); rule.see("Admin")
        rule.holds("the right was given") { rule.work { e.tx { member(g, id(57))?.admin } } == true }
        rule.write("Search", "nobody at all"); rule.see("Nobody here has that name.")
        // Who read a message.
        val m = rule.work { e.chats.send(g, "The wind is right at five.") }
        rule.work { e.tx { for (i in 1..40) put(Receipt(m, id(i), 0, e.now())) } }
        go(Page.MessageInfo(m)); rule.see("READ: 40"); rule.see("Show all 40"); both("$name-read")
        rule.see("NOT READ YET: 59"); rule.see("Whoever has switched off read receipts").performScrollTo(); rule.shot("hundred-$name-unread")
        rule.tap("Show all 40"); rule.see("Guest 40")
        // Names while writing.
        rule.runOnUiThread { nav.talk(g) }; rule.see("Message"); rule.write("Message", "@guest 8"); rule.see("Guest 80"); rule.shot("hundred-$name-name")
        val room = name == "usual" || name == "lying" // where the second word would be cut it is not there
        rule.holds("the head is read to its end") { val w = rule.words(); "100 members" in w && ("100 members · Encrypted" in w) == room }
        // For whom a reminder is.
        go(Page.Nudge(g)); rule.tap("Choose people"); rule.write("Search", "guest 99"); rule.see("Nobody here has that name.")
        rule.write("Search", "guest 98"); rule.tap("Guest 98"); rule.shot("hundred-$name-reminder"); rule.tap("Done"); rule.see("Guest 98")
    }
    @Test fun aHundredOnAUsualPhone() = pages("usual")
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi") fun aHundredOnTheSmallestPhone() = pages("small")
    @Test @Config(qualifiers = "w360dp-h740dp-xhdpi") fun aHundredWithLargeLetters() = pages("letters", 1.6f)
    @Test @Config(qualifiers = "w740dp-h360dp-land-xhdpi") fun aHundredOnAPhoneLyingDown() = pages("lying")

    /** A small group is as it was: everybody on its page, and what came and what was read apart. */
    @Test fun aSmallGroupIsAsBefore() {
        begin(12)
        go(Page.Info(g)); rule.see("12 MEMBERS"); rule.see("Guest 10"); rule.gone("All 12 members")
        val m = rule.work { e.chats.send(g, "The wind is right at five.") }
        go(Page.MessageInfo(m)); rule.see("NOT DELIVERED YET"); rule.gone("NOT READ YET")
    }

    /** The fifty-first person: the contact's app is from before. It is said who has to update, and one touch tells them where. */
    private fun fiftyFirst(name: String, scale: Float = 1f) {
        begin(50, scale)
        rule.work { e.tx { put(Contact(id(99), "Player", "player_one", bond = Bond.FRIEND)) } }
        rule.work { val api = other.e.net(); other.down(); api.connect(knows = false).close() } // as an app does that knows nothing of this
        go(Page.Info(g)); rule.tap("Add"); rule.tap("Player"); rule.tap("Add 1")
        rule.see("Not everybody can come along yet"); rule.see("Contact still has an older one."); both("$name-old")
        assertEquals("nobody came in", 50, rule.work { e.tx { members(g) } }.size)
        rule.tap("Send them the link"); rule.see("Sent. Try again once they have updated the app and opened it.")
        val said = rule.work { e.dao.latest(g, 5) }.first { it.message.kind == MessageKind.TEXT }.message.body
        assertEquals("@Contact: your app is too old for a group of more than 50 people. Please get the newest one here and open it once: ${relay.door().url}", said)
        rule.work { other.up(); until("their app is new now") { other.e.online.value == Online.ON } }
        go(Page.Info(g)); rule.tap("Add"); rule.tap("Player"); rule.tap("Add 1"); rule.see("51 MEMBERS")
        assertFalse("nothing more is asked", "Not everybody can come along yet" in rule.words())
    }
    @Test fun theFiftyFirst() = fiftyFirst("usual")
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi") fun theFiftyFirstOnTheSmallestPhone() = fiftyFirst("small")
    @Test @Config(qualifiers = "w360dp-h740dp-xhdpi") fun theFiftyFirstWithLargeLetters() = fiftyFirst("letters", 1.6f)

    /** Many came with the link: they are let in together, and only some of them are shown at once. Whom to let in is read whole, name and handle. */
    private fun asking(name: String, scale: Float = 1f) {
        begin(3, scale)
        rule.work { e.joins.make(g) }
        rule.work { e.tx { for (i in 30..54) put(Kv("gask/$g/${id(i)}", json.encodeToString(Asking.serializer(), Asking(id(i), "Guest $i", "guest_$i", "", e.now() + i)).encodeToByteArray())) } }
        go(Page.Info(g)); rule.tap("Link"); rule.see("Let all 25 in"); rule.shot("hundred-$name-link"); rule.see("Let all 25 in").performScrollTo(); rule.shot("hundred-$name-asking")
        rule.see("5 more are waiting.").performScrollTo(); rule.shot("hundred-$name-asking-end")
        for (i in listOf(30, 49)) { assertTrue("the name is read to its end", rule.uncut("Guest $i")); assertEquals("the handle stands in one line", listOf(1), lines("@guest_$i")) }
        assertEquals(emptyList<String>(), rule.crooked()); assertEquals(emptyList<String>(), rule.stumbles())
        rule.tap("Let all 25 in"); rule.see("Nobody was found.") // the service knows none of these
        rule.gone("Let all 25 in")
    }
    private fun lines(text: String) = rule.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().map { n -> ArrayList<TextLayoutResult>().also { n.config[SemanticsActions.GetTextLayoutResult].action?.invoke(it) }.first().lineCount }
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi") fun manyWhoAskAreLetInAtOnce() = asking("small")
    @Test @Config(qualifiers = "w360dp-h740dp-xhdpi") fun manyWhoAskWithLargeLetters() = asking("letters", 1.6f)
}
