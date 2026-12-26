package app.relay

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.text.TextRange
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.Dress
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The beads over the keyboard: they come when words are chosen, change them before the eyes, and the message looks like the field did. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
class FormBarTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private lateinit var relay: Relay
    private lateinit var other: Phone

    @Before fun setUp() {
        relay = Relay()
        other = rule.work { relay.join("Contact", "contact_one") }
        rule.work { e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) }; befriend(app.phone, other) }
        rule.see("Chats")
    }
    @After fun tearDown() { other.close(); app.phone.close(); relay.close() }

    private fun open() { rule.runOnUiThread { rule.activity.nav!!.talk(other.id) }; rule.see("Message") }
    private val field: SemanticsNodeInteraction get() = rule.onNode(hasSetTextAction() and hasContentDescription("Message"))
    private val text get() = field.fetchSemanticsNode().config[SemanticsProperties.EditableText].text
    private fun choose(what: String) { val a = text.indexOf(what); check(a >= 0) { text }; field.performTextInputSelection(TextRange(a, a + what.length)); rule.waitForIdle() }
    private fun beads() = Dress.entries.count { d -> rule.onAllNodes(hasContentDescription(d.label)).fetchSemanticsNodes(false).size == 1 }
    private fun ticked(d: Dress) = rule.onAllNodes(hasContentDescription(d.label)).fetchSemanticsNodes(false).any { it.config.getOrNull(SemanticsProperties.ToggleableState) == ToggleableState.On }

    private val long = "Dear all,\nthe boat goes at nine from the old pier.\nBring salt\nBring oil\nand the blue rope."

    /** From nothing chosen to a message that looks like it was written. */
    private fun written(name: String) {
        open(); rule.write("Message", long); assertEquals("nothing is chosen, no beads", 0, beads())
        choose("at nine"); rule.holds("six beads") { beads() == 6 }; rule.shot("forms-$name-chosen")
        rule.tap("Bold"); assertTrue(text, "goes *at nine* from" in text); assertTrue("the bead shows it", ticked(Dress.BOLD))
        choose("old pier"); rule.tap("Italic"); choose("blue"); rule.tap("Struck through"); choose("rope"); rule.tap("Fixed width")
        choose("the boat goes"); rule.tap("Quote"); choose("Bring salt\nBring oil"); rule.tap("List"); rule.shot("forms-$name-worn")
        assertEquals("Dear all,\n> the boat goes *at nine* from the _old pier_.\n- Bring salt\n- Bring oil\nand the ~blue~ `rope`.", text)
        assertEquals("each bead is large enough, and named", emptyList<String>(), rule.stumbles())
        rule.tap("Send"); rule.gone("Bold")
        val g = rule.work { until("it arrives") { other.text(app.phone.id).isNotEmpty() }; other.text(app.phone.id).single() }
        assertTrue("an app without looks shows it readable: ${g.body}", g.body.startsWith("Dear all,\n> the boat goes *at nine* from"))
        rule.see("the boat goes at nine from the old pier"); rule.shot("forms-$name-sent")
    }

    @Test fun wordsAreChosenAndDressed() = written("usual")
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun onTheNarrowestPhone() = written("small")
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun onTheNarrowestPhoneWithTheLargestText() = written("small-large")
    @Config(qualifiers = "w1000dp-h700dp-xhdpi") @Test fun onATablet() = written("tablet")
    @Test fun atNight() { rule.work { e.save { it.copy(theme = Theme.DARK) } }; written("night") }

    /** A phone that lies down has little room over its keyboard: the beads and the field are both whole. */
    @Config(qualifiers = "w780dp-h360dp-land-xhdpi") @Test fun lyingDownOverTheKeyboard() {
        open(); rule.write("Message", "The boat goes at nine."); rule.keyboard(170); choose("at nine"); rule.holds("six beads") { beads() == 6 }; rule.shot("forms-lying")
        val b = rule.onNode(hasContentDescription("Bold")).fetchSemanticsNode(); assertEquals("the beads are whole", b.size.height.toFloat(), b.boundsInRoot.height, 1f)
        assertEquals("and the field", field.fetchSemanticsNode().size.height.toFloat(), field.fetchSemanticsNode().boundsInRoot.height, 1f)
        rule.tap("Bold"); assertEquals("The boat goes *at nine*.", text)
    }

    @Test fun offAgainAndWhatCannotBe() {
        open(); rule.write("Message", "The *boat* goes at 2 * 3."); choose("boat"); rule.holds("on") { ticked(Dress.BOLD) }
        rule.tap("Bold"); assertEquals("The boat goes at 2 * 3.", text); assertTrue(!ticked(Dress.BOLD))
        choose("2 * 3"); rule.tap("Bold"); rule.see("stands in these words already"); assertEquals("The boat goes at 2 * 3.", text)
        field.performTextInputSelection(TextRange(3)); rule.holds("nothing chosen, no beads") { beads() == 0 }
    }

    /** What arrives with signs is read without them: in the list of chats and aloud. */
    @Test fun theListOfChatsShowsTheWordsAlone() {
        rule.work { other.e.chats.send(app.phone.id, "> at *nine*\nor _later_"); until("here") { app.phone.text(other.id).isNotEmpty() } }
        rule.see("at nine or later"); rule.shot("forms-list-of-chats")
        open(); rule.see("at nine or later")
    }

    /** Written from the right to the left, the thread hangs at the right. */
    @Test fun fromTheRight() {
        rule.work { other.e.chats.send(app.phone.id, "> السفينة في التاسعة\n- ملح\n- زيت"); e.chats.send(other.id, "> السفينة في التاسعة\nنعم"); until("here") { app.phone.text(other.id).size == 2 } }
        open(); rule.see("ملح"); rule.see("نعم"); rule.shot("forms-from-the-right")
    }
}
