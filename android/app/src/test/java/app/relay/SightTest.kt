package app.relay

import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.ui.Page
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Who sees when this person is online: chosen for all in the settings, and for one on their page. */
@RunWith(RobolectricTestRunner::class)
class SightTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val bench get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = bench.phone.e
    private lateinit var relay: Relay
    private lateinit var other: Phone

    @Before fun setUp() {
        relay = Relay(); other = rule.work { relay.join("Contact", "contact_one") }
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) }; befriend(bench.phone, other) }
        rule.see("Chats")
    }
    @After fun tearDown() { other.close(); bench.phone.close(); relay.close() }
    private fun go(p: Page) { rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.go(p) }; rule.waitForIdle() }
    private fun sound() { assertEquals(emptyList<String>(), rule.stumbles()); assertEquals(emptyList<String>(), rule.crooked()) }

    @Test fun forAllAndForOne() {
        go(Page.Settings("privacy")); rule.see("My contacts."); rule.tap("Online and last seen"); rule.see("SOMETHING ELSE FOR SINGLE PEOPLE"); rule.shot("points-5-all"); sound()
        rule.tap("Nobody"); rule.holds("nobody") { !e.settings.value.presence }
        rule.tap("My contacts"); rule.holds("contacts") { e.settings.value.presence }
        rule.tap("Nobody"); rule.holds("nobody again") { !e.settings.value.presence }
        rule.tap("They always see it"); rule.see("Always see it"); rule.tap("Contact"); rule.tap("Add 1"); rule.holds("one exception") { e.settings.value.presenceOf == mapOf(other.id to true) }
        rule.see("Always"); rule.shot("points-5-exception"); sound()
        rule.tap("Always"); rule.holds("turned round") { e.settings.value.presenceOf == mapOf(other.id to false) }
        rule.tap("No exception for Contact"); rule.holds("none") { e.settings.value.presenceOf.isEmpty() }
    }

    @Test fun onTheirPage() {
        go(Page.Info(other.id)); rule.see("Yes, like your other contacts"); rule.tap("Sees when you are online"); rule.see("Like your other contacts"); rule.shot("points-5-one"); sound()
        rule.tap("Never"); rule.holds("never") { e.settings.value.presenceOf == mapOf(other.id to false) }; rule.see("Never. You do not see it of them either.")
        rule.work { other.e.look(true); other.e.chats.hereIAm(listOf(e.me.value!!.id)) }
        rule.runOnUiThread { rule.activity.nav!!.talk(other.id) }; rule.see("Encrypted"); rule.gone("Online")
        go(Page.Info(other.id)); rule.tap("Sees when you are online"); rule.tap("Like your other contacts"); rule.holds("as before") { e.settings.value.presenceOf.isEmpty() }
    }

    private fun looks(name: String, scale: Float, theme: Int) {
        rule.work { e.save { it.copy(textScale = scale, theme = theme, presenceOf = mapOf(other.id to false)) } }
        go(Page.Settings("privacy")); rule.see("never for 1 person"); rule.tap("Online and last seen"); rule.see("Contact"); rule.shot("points-5-$name"); sound()
    }
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun onTheNarrowestPhone() = looks("narrow", 1.5f, Theme.LIGHT)
    @Config(qualifiers = "w800dp-h1280dp-xhdpi") @Test fun onATabletAtNight() = looks("tablet", 1f, Theme.DARK)
}
