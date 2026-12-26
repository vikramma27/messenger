package app.relay

import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Bond
import app.relay.core.Contact
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.Page
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The question before leaving a group: quietly or not, and what the others then read. */
@RunWith(RobolectricTestRunner::class)
class LeaveAppTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private lateinit var relay: Relay
    private lateinit var other: Phone
    private lateinit var third: Phone

    @Before fun setUp() {
        relay = Relay()
        other = rule.work { relay.join("Contact", "contact_one") }
        third = rule.work { relay.join("Guest", "guest_one") }
        rule.work { e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) }; befriend(app.phone, other); befriend(app.phone, third); befriend(other, third) }
        rule.see("Chats")
    }
    @After fun tearDown() { other.close(); third.close(); app.phone.close(); relay.close() }

    /** A group somebody else made, so that this person is a member like others. */
    private fun theirs() = rule.work { val g = other.e.chats.createGroup("Rope makers", listOf(app.phone.id, third.id)); until("here") { e.dao.members(g).size == 3 && third.e.dao.members(g).size == 3 }; g }
    private fun ask(g: String) { rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.go(Page.Info(g)) }; rule.see("Rope makers"); rule.tap("Leave the group"); rule.see("Leave Rope makers?") }
    private fun Phone.notices(g: String) = e.dao.latest(g, 100).count { """"left"""" in it.message.extra }

    @Test fun quietlyIsWhatIsOffered() {
        val g = theirs(); ask(g); rule.see("Leave quietly"); rule.see("Only admins see a line"); rule.shot("leave-ask"); assertEquals(emptyList<String>(), rule.stumbles())
        rule.tap("Leave")
        rule.work { until("the others know") { listOf(other, third).all { app.phone.id !in it.e.dao.members(g) } } }
        assertEquals("the admin has a line, the member has none", 1 to 0, other.notices(g) to third.notices(g))
        rule.runOnUiThread { rule.activity.nav!!.talk(g) }; rule.see("You left the group quietly. Only admins see this."); rule.shot("leave-line")
    }

    /** Who is out hears nothing more of the group: how many are in it now, nobody told this phone. */
    @Test fun whoIsOutIsNotToldHowManyAreInIt() {
        val g = theirs(); rule.runOnUiThread { rule.activity.nav!!.talk(g) }; rule.see("3 members · Encrypted")
        rule.work { other.e.chats.removePerson(g, app.phone.id); until("out") { e.dao.chat(g)?.left == true } }
        rule.see("Not a member any more"); rule.shot("out-chat")
        assertTrue("the chat: ${rule.words()}", rule.words().let { "2 members" !in it && "3 members" !in it })
        rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.go(Page.Info(g)) }; rule.see("Not a member any more"); rule.shot("out-info")
        assertTrue("its page: ${rule.words()}", rule.words().lowercase().let { "2 members" !in it && "3 members" !in it })
    }

    @Test fun toldToEverybody() {
        val g = theirs(); ask(g); rule.tap("Leave quietly"); rule.see("Everybody sees a line in the chat."); rule.shot("leave-ask-loud"); rule.tap("Leave")
        rule.work { until("both have a line") { listOf(other, third).all { it.notices(g) == 1 } } }
    }

    /** What an admin reads when somebody left quietly. */
    @Test fun theAdminReadsIt() {
        val g = rule.work { val g = e.chats.createGroup("Rope makers", listOf(other.id, third.id)); until("there") { listOf(other, third).all { it.e.dao.members(g).size == 3 } }; other.e.chats.leave(g, true); until("gone") { other.id !in e.dao.members(g) }; g }
        rule.runOnUiThread { rule.activity.nav!!.talk(g) }; rule.see("Contact left the group quietly. Only admins see this."); rule.shot("leave-admin")
    }

    /** With admins alone there is nobody to keep it from: no choice. */
    @Test fun amongAdminsThereIsNoChoice() {
        val g = rule.work { val g = other.e.chats.createGroup("Rope makers", listOf(app.phone.id)); until("here") { e.dao.members(g).size == 2 }; g }
        ask(g); rule.see("The others see that you left."); assertTrue("Leave quietly" !in rule.words())
    }

    private fun looks(name: String) {
        val g = theirs()
        for ((n, t) in listOf("day" to Theme.LIGHT, "night" to Theme.DARK)) {
            rule.work { e.save { it.copy(theme = t) } }; ask(g); rule.shot("leave-$name-$n"); assertEquals(emptyList<String>(), rule.stumbles())
            // The words themselves, not the empty edge below the switch. With the largest letters on the smallest phone one scrolls: [QuestionsTest].
            val words = rule.onAllNodes(hasText("older apps may tell everybody", substring = true), useUnmergedTree = true).fetchSemanticsNodes()
            if (name != "small-large") assertTrue("what it means is in sight without scrolling", words.any { it.size.height > 0 && it.boundsInRoot.height >= it.size.height - 1 }); rule.tap("Cancel")
        }
    }
    /** The line under a name says since when somebody was not here: read to its end, also with the largest letters. */
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun theLineUnderANameIsReadToItsEnd() {
        val id = "guest-9".padEnd(26, 'x')
        rule.work { e.tx { put(Contact(id, "Player", "player_one", bond = Bond.FRIEND, seenAt = e.now() - 60_000)) } }
        rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.go(Page.Info(id)) }; rule.see("last here"); rule.shot("under-a-name")
        assertTrue("the line is cut: ${rule.words()}", rule.uncut("last here"))
    }
    /** The small head: a title of one line stands in line with the arrow beside it, and above the seam. */
    private fun folded(name: String) {
        rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.go(Page.Settings()) }; rule.see("Text size and look")
        rule.onAllNodes(isRoot()).onLast().performTouchInput { swipeUp() }; rule.waitForIdle(); rule.shot("folded-$name")
        fun at(n: SemanticsNodeInteraction) = n.fetchSemanticsNode().let { val d = it.layoutInfo.density.density; it.boundsInRoot.top / d to it.boundsInRoot.bottom / d }
        val (top, end) = at(rule.onNode(hasText("Settings") and isHeading())); val (a, b) = at(rule.onAllNodes(hasContentDescription("Back")).onLast())
        assertEquals("the middle of the title and of the arrow", (a + b) / 2, (top + end) / 2, 1f)
        assertTrue("the title ends ${end - (a + b) / 2} dp below the middle", end - (a + b) / 2 <= 19.5f)
    }
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun aFoldedTitleStandsInLineWithTheArrow() = folded("small")
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun aFoldedTitleStandsInLineWithTheLargestLetters() = folded("small-large")
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun onTheNarrowestPhone() = looks("small")
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun onTheNarrowestPhoneWithTheLargestText() = looks("small-large")
    @Config(qualifiers = "w780dp-h360dp-land-xhdpi") @Test fun lyingDown() = looks("lying")
    @Config(qualifiers = "w1000dp-h700dp-xhdpi") @Test fun onATablet() = looks("tablet")
}
