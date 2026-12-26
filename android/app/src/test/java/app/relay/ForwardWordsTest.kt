package app.relay

import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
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

/** A line of one's own with what is forwarded, to one chat and to several. */
@RunWith(RobolectricTestRunner::class)
class ForwardWordsTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private lateinit var relay: Relay
    private lateinit var one: Phone
    private lateinit var two: Phone

    @Before fun setUp() {
        relay = Relay()
        one = rule.work { relay.join("Contact", "contact_one") }
        two = rule.work { relay.join("Guest", "guest_one") }
        rule.work { e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) }; befriend(app.phone, one); befriend(app.phone, two) }
        rule.see("Chats")
    }
    @After fun tearDown() { one.close(); two.close(); app.phone.close(); relay.close() }

    private val line = "Add a line of your own"
    private fun page(): String { val g = rule.work { e.chats.send(one.id, "The boat goes at nine.") }; rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.go(Page.Forward(listOf(g))) }; rule.see("Forward to"); return g }

    @Test fun toTwoChats() {
        page(); rule.tap("Contact"); rule.tap("Guest"); rule.write(line, "Shall we?"); rule.shot("forward-words")
        assertEquals(emptyList<String>(), rule.stumbles())
        rule.tap("Forward to 2 chats")
        rule.work { until("both have both", why = { "${one.text(app.phone.id).map { it.body }} and ${two.text(app.phone.id).map { it.body }}" }) { listOf(one, two).all { it.text(app.phone.id).takeLast(2).map { x -> x.body } == listOf("Shall we?", "The boat goes at nine.") } } }
        rule.see("Forwarded to 2 chats")
    }

    /** As before: without a line only the message goes. */
    @Test fun withoutALine() {
        page(); rule.tap("Guest"); rule.tap("Forward")
        rule.work { until("it arrives") { two.text(app.phone.id).map { it.body } == listOf("The boat goes at nine.") } }
    }

    @Test fun theLineOutlivesTheLock() {
        page(); rule.write(line, "Shall we?")
        app.graph.lock.shown.value = true; rule.gone("Forward to")
        app.graph.lock.shown.value = false; rule.see("Forward to"); rule.see("Shall we?")
    }

    private fun looks(name: String) {
        page(); rule.write(line, "Shall we? I would take the early one and bring the baskets.")
        for ((n, t) in listOf("day" to Theme.LIGHT, "night" to Theme.DARK)) {
            rule.work { e.save { it.copy(theme = t) } }; rule.see("Shall we?"); rule.shot("forward-$name-$n")
            assertTrue("the chats can be seen", rule.whole("Contact")); assertEquals(emptyList<String>(), rule.stumbles())
        }
    }
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun onTheNarrowestPhone() = looks("small")
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun onTheNarrowestPhoneWithTheLargestText() = looks("small-large")
    @Config(qualifiers = "w780dp-h360dp-land-xhdpi") @Test fun lyingDown() = looks("lying")
    @Config(qualifiers = "w1000dp-h700dp-xhdpi") @Test fun onATablet() = looks("tablet")
}
