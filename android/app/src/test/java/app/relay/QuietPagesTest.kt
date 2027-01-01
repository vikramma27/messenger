package app.relay

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.core.view.WindowCompat
import androidx.test.core.app.ApplicationProvider
import app.relay.core.CallEnd
import app.relay.core.CallRow
import app.relay.core.ListItem
import app.relay.core.Missed
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Reminder
import app.relay.core.Shared
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.newId
import app.relay.core.until
import app.relay.ui.Page
import app.relay.ui.Spot
import app.relay.work.Notifier
import app.relay.work.Rings
import kotlinx.coroutines.flow.first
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

/** The pages nobody praises: empty ones, lists, reminders, one's own page, settings. Each by day and by night, with everything on it to be touched and read out. */
@RunWith(RobolectricTestRunner::class)
class QuietPagesTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val nav get() = rule.activity.nav!!
    private lateinit var relay: Relay
    private var other: Phone? = null

    @Before fun setUp() { relay = Relay() }
    @After fun tearDown() { other?.close(); app.phone.close(); relay.close() }

    private fun begin(friend: Boolean = true) {
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true, backupNoted = true, theme = Theme.LIGHT) } }
        if (friend) { other = rule.work { relay.join("Contact", "contact_one") }; rule.work { befriend(app.phone, other!!) } }
        rule.see("Chats")
    }
    private fun go(p: Page) { rule.runOnUiThread { nav.home(); nav.go(p) }; rule.waitForIdle() }
    /** By day and by night; nothing on the page is without a name or too small. */
    private fun both(name: String, vararg says: String) {
        for (t in listOf(Theme.LIGHT, Theme.DARK)) {
            rule.work { e.save { it.copy(theme = t) } }; says.forEach { rule.see(it) }; rule.shot("quiet-$name-${if (t == Theme.LIGHT) "day" else "night"}")
        }
        assertEquals("on \"$name\"", emptyList<String>(), rule.stumbles())
    }
    /** Whether the clock and the battery are drawn dark, for light ground. */
    private fun darkSigns(): Boolean { var x = false; rule.runOnUiThread { val w = rule.activity.window; x = WindowCompat.getInsetsController(w, w.decorView).isAppearanceLightStatusBars }; return x }

    /** The start and the places stand under dyed cloth: the clock is light there, and dark again on a page of paper. */
    @Test @Config(qualifiers = "+notnight") fun theClockCanBeReadOnTheClothOfTheStart() {
        rule.see("Begin"); rule.waitForIdle()
        assertFalse("light signs on the cloth", darkSigns())
        rule.shot("quiet-start-day")
        begin(friend = false)
        rule.holds("light signs on the cloth of the list") { !darkSigns() }
        rule.runOnUiThread { rule.activity.nav!!.go(Page.NewChat) }; rule.holds("dark signs on paper") { darkSigns() }
        rule.runOnUiThread { rule.activity.nav!!.back() }; rule.holds("light again") { !darkSigns() }
    }

    /** "Black" is a night as well: a touch on "Night", which is marked already, does not take it away. */
    @Test fun nightLeavesBlackAlone() {
        begin(friend = false); rule.work { e.save { it.copy(theme = Theme.BLACK) } }; go(Page.Settings()); rule.tap("Night")
        repeat(30) { rule.waitForIdle(); Thread.sleep(50) }
        assertEquals(Theme.BLACK, e.settings.value.theme)
        rule.tap("Day"); rule.holds("day") { e.settings.value.theme == Theme.LIGHT }; rule.tap("Night"); rule.holds("night") { e.settings.value.theme == Theme.DARK }
    }

    /** What people in the chats remind of has a channel of its own, and it can be set as well. */
    @Test fun remindersFromChatsCanBeSetInAndroid() {
        begin(friend = false); go(Page.Settings("notifications")); rule.tap("Reminders from chats")
        assertTrue("Android knows it", app.getSystemService(android.app.NotificationManager::class.java).getNotificationChannel(Notifier.channel(Rings.CHANNEL, e.settings.value)) != null)
    }

    /** One's own row in a group leads nowhere, so it does not answer to the finger either. */
    @Test fun onesOwnRowInAGroupIsNoButton() {
        begin(); val g = rule.work { e.chats.createGroup("Rope makers", listOf(other!!.id)) }; go(Page.Members(g)); rule.see("You")
        fun buttons(name: String) = rule.onAllNodes(hasText(name) and hasClickAction()).fetchSemanticsNodes(false).size
        rule.holds("the other one is a button") { buttons("Contact") == 1 }
        assertEquals("one's own row is none", 0, buttons("You"))
    }

    /** More than 500 calls ago somebody was missed: the choice "Missed" finds it. */
    @Test fun aMissedCallIsFoundHoweverManyCameAfterIt() {
        begin(); val o = other!!.id
        rule.work { e.tx {
            put(CallRow("old", o, o, false, false, 1_000_000L, 0, 1_030_000L, CallEnd.MISSED))
            repeat(501) { i -> put(CallRow("c$i", o, o, false, false, 3_000_000L + i * 60_000, 3_000_000L + i * 60_000, 3_005_000L + i * 60_000, CallEnd.DONE)) }
        } }
        rule.runOnUiThread { nav.home(); nav.tab = Spot.CALLS }; rule.tap("Missed")
        rule.holds("the old one") { rule.words().let { "Contact" in it && "Nothing missed" !in it } }; rule.gone("Show more")
        rule.work { e.tx { dropCalls(); put(CallRow("c", o, o, false, false, 3_000_000L, 3_000_000L, 3_005_000L, CallEnd.DONE)) } }
        rule.see("Nothing missed"); rule.tap("All"); rule.gone("Nothing missed")
    }

    /** On a small phone the first thing to do, inviting somebody, lay under the bar of places and had to be found by scrolling. */
    private fun firstSteps(name: String) {
        begin(friend = false); rule.see("No threads yet"); rule.shot("quiet-first-$name")
        val dp = rule.activity.resources.displayMetrics.density; val bar = rule.activity.window.decorView.height - 80 * dp
        val ask = rule.onNodeWithText("Invite someone").fetchSemanticsNode().boundsInRoot
        assertTrue("$name: the button ends at ${ask.bottom}, the bar begins at $bar", ask.height > 40 * dp && ask.bottom <= bar)
    }
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi") fun theFirstStepIsSeenOnTheSmallestPhone() = firstSteps("small")
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") fun theFirstStepIsSeenOnALowPhone() = firstSteps("low")
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 2f) fun theFirstStepIsSeenWithTheLargestLetters() = firstSteps("large-letters")
    @Test fun theFirstStepIsSeenOnAUsualPhone() = firstSteps("usual")

    @Test fun theEmptyPagesShowWhatBelongsThere() {
        begin()
        go(Page.Starred); both("starred", "No stars yet")
        go(Page.Lists); both("lists", "No lists yet")
        go(Page.Reminders); both("reminders", "Nothing to remember")
        go(Page.Waiting(null)); both("waiting", "Scheduled messages", "Nothing waiting")
        go(Page.Asked); both("asked", "No requests")
        go(Page.Archive()); both("archive", "Nothing archived")
        go(Page.Gallery(null)); rule.see("from your chats"); go(Page.Gallery(other!!.id)); both("gallery-photos", "Photos and videos from this chat")
        rule.tap("Documents"); both("gallery-documents", "Documents from this chat")
        rule.tap("Voice"); both("gallery-voice", "Voice messages from this chat")
        rule.tap("Links"); both("gallery-links", "Links from this chat")
        go(Page.Together(other!!.id)); both("together", "Nothing kept here yet")
    }

    @Test fun theEmptyPlacesOfTheBar() {
        begin(friend = false)
        both("chats", "No threads yet")
        rule.tap("Groups"); both("groups", "No groups yet"); rule.tap("All")
        for ((s, n, w) in listOf(Triple(Spot.CALLS, "calls", "No calls yet"), Triple(Spot.ASSISTANT, "assistant", "An assistant of your own"), Triple(Spot.STATUS, "status", "Nothing from your contacts yet"))) {
            rule.runOnUiThread { nav.home(); nav.tab = s }; both(n, w)
        }
        go(Page.NewChat); both("new-chat", "Nobody here yet")
        go(Page.Vault); rule.tap("Choose a PIN")
        rule.work { app.graph.vault.create("258025") }; both("vault", "Nothing here yet")
        rule.work { app.graph.vault.close() }; both("vault-locked", "Tie the knot with your PIN")
    }

    @Test fun oneselfAndTheSettings() {
        begin()
        go(Page.You); both("you", "Local User", "@local_user", "thread")
        for ((name, page) in listOf("Lists" to Page.Lists, "Starred messages" to Page.Starred, "Reminders" to Page.Reminders, "Scheduled messages" to Page.Waiting(null))) {
            rule.tap(name); rule.holds("\"$name\" leads there") { nav.stack.last() == page }; rule.runOnUiThread { nav.back() }; rule.waitForIdle()
        }
        go(Page.Settings()); both("settings", "Local User", "@local_user")
        go(Page.Settings("assistant")); both("settings-assistant", "Your chats run together into one answer.", "Sum up a long chat")
        go(Page.Devices); both("devices", "This phone", "Room for 4 more", "Link a device")
        go(Page.Settings("storage")); both("storage", "Free on this phone", "Large files")
        go(Page.NewGroup(temporary = true)); both("temporary", "Temporary group")
    }

    /** What keeps the app from working stands in the same margin as the cards below it, not from edge to edge. */
    @Test fun aNoticeHasTheMarginOfTheCards() {
        begin(friend = false); go(Page.Settings("notifications")); both("notice", "Android is not showing notifications of this app.")
        val way = rule.onAllNodes(hasText("Open settings")).onFirst().fetchSemanticsNode().boundsInRoot
        val free = (rule.activity.window.decorView.width - way.right) / rule.density.density
        assertTrue("the notice ends $free dp before the edge of the screen; 16 of margin and 8 of its own were expected", free >= 23f)
    }

    /** Letters 1.6 times as large on a small phone: every tab of the gallery can be reached, and no word of the assistant's tasks is broken in two. */
    @Test @Config(qualifiers = "w360dp-h740dp-xhdpi") fun largeLettersBreakNothing() {
        begin(); rule.work { e.save { it.copy(textScale = 1.6f, ai = true) } }
        go(Page.Gallery(null)); rule.tap("Links"); rule.see("Links from your chats appear here."); rule.shot("quiet-large-gallery")
        rule.runOnUiThread { nav.home(); nav.tab = Spot.ASSISTANT }; rule.see("Translate a text"); rule.shot("quiet-large-assistant")
        for (w in listOf("Sum up a chat", "Translate a text", "Rewrite my text", "Draft a reply")) {
            rule.see(w)
            for (n in rule.onAllNodes(hasText(w), useUnmergedTree = true).fetchSemanticsNodes()) {
                val out = ArrayList<androidx.compose.ui.text.TextLayoutResult>(); n.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult)?.action?.invoke(out); val l = out.firstOrNull() ?: continue
                for (i in 0 until l.lineCount - 1) { val end = l.getLineEnd(i); assertTrue("\"$w\" is broken after \"${w.take(end)}\"", end >= w.length || w[end - 1] == ' ' || w[end] == ' ') }
            }
        }
        go(Page.You); rule.see("KEPT FOR YOU"); rule.shot("quiet-large-you")
        rule.runOnUiThread { nav.home(); nav.tab = Spot.CHATS }; rule.see("Chats"); rule.shot("quiet-large-chats")
    }

    /** A list and its card: what is done is tied, on the page and at the foot of the card. */
    @Test fun aListIsAThreadWithKnots() {
        begin()
        val id = rule.work {
            val l = e.together.create(other!!.id, Shared.LIST, "Picnic"); val row = e.dao.listFlow(l).first()!!
            listOf("Bread" to true, "Fruit and a knife" to true, "A blanket" to false, "Cups" to false).forEachIndexed { i, (t, d) -> e.chats.putItem(row, ListItem(newId(), l, t, d, i + 1.0, e.now(), e.me.value!!.id)) }
            l
        }
        go(Page.OneList(id)); rule.see("A blanket"); both("list", "Picnic", "Cups")
        fun state(w: String) = rule.onAllNodes(hasText(w)).onFirst().fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)
        assertEquals("To do", state("A blanket")); rule.tap("A blanket"); rule.holds("it is tied") { state("A blanket") == "Done" }
        go(Page.Lists); both("lists-one", "Picnic", "3 of 4")
    }

    /** Reminders hang on the thread of what is to come: day by day, with words on what can be done; one that was missed stands first. */
    @Test fun remindersHangOnTheThreadOfWhatIsToCome() {
        begin()
        val now = System.currentTimeMillis(); val day = 86_400_000L
        rule.work { e.tx { put(Reminder(text = "Call the Host", at = now - 3_600_000, missed = Missed.TOLD)); put(Reminder(text = "Water the plants", at = now + day)); put(Reminder(text = "Bring the blanket back to the lake house before the others arrive", at = now + day + 60_000)); put(Reminder(text = "Pick up the parcel", at = now + 3 * day)) } }
        go(Page.Reminders); both("reminders-some", "EARLIER", "Missed", "TOMORROW", "Water the plants")
        assertEquals("each with words, not only signs", 4, rule.onAllNodes(hasText("Another time")).fetchSemanticsNodes().size)
        val top = rule.see("Call the Host").fetchSemanticsNode().boundsInRoot.top
        assertTrue("the missed one stands first", top < rule.see("Water the plants").fetchSemanticsNode().boundsInRoot.top)
        rule.tap("Done")
        rule.holds("one is done and gone") { rule.onAllNodes(hasText("Another time")).fetchSemanticsNodes().size == 3 }
    }
}
