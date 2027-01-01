package app.relay

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Relay
import app.relay.core.Settings
import app.relay.ui.Page
import app.relay.ui.SettingsIndex
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Everything in the settings is found by its name and by what people call it. */
@RunWith(RobolectricTestRunner::class)
class SettingsSearchTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private lateinit var relay: Relay

    @Before fun setUp() { quietRig(); relay = Relay(); rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }; rule.see("Chats") }
    @After fun tearDown() { runCatching { relay.close() } }
    private fun go(p: Page) { rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.go(p) }; rule.waitForIdle() }

    @Test fun aSettingIsFoundByWhatPeopleCallIt() {
        fun first(q: String) = SettingsIndex.find(q, false).map { it.title }
        assertTrue("Read receipts" in first("blue ticks")); assertTrue("Lock after" in first("fingerprint")); assertEquals("Ringtone", first("ringtone").first()); assertTrue("Atlas of history" in first("globe")); assertTrue("Colours" in first("dark")); assertTrue(first("qqq").isEmpty()); assertTrue(first("  ").isEmpty())
    }
    @Test fun aHiddenVaultIsNotFound() { assertTrue(SettingsIndex.find("vault", false).isNotEmpty()); assertTrue(SettingsIndex.find("vault", true).isEmpty()); assertTrue(SettingsIndex.find("pin", true).none { it.title == "Vault" }) }
    @Test fun oneWritesAndLandsThere() {
        go(Page.Settings("")); rule.write("Search the settings", "ringtone"); rule.see("Ringtone"); rule.shot("settings-search"); assertEquals(emptyList<String>(), rule.stumbles()); rule.write("Search the settings", "zzzz"); rule.see("Nothing in the settings is called so"); rule.tap("Clear the search"); rule.see("Text size and look")
        rule.write("Search the settings", "atlas"); rule.tap("Atlas of history"); rule.see("Time wheel")
    }
    @Test fun theSearchAboveTheChatsKnowsTheAppToo() {
        for (q in listOf("garden", "gravity", "dark", "lock", "backup", "sticker", "ludo", "carrom")) assertTrue(q, SettingsIndex.among(q, false).isNotEmpty())
        assertTrue("two letters are somebody's name", SettingsIndex.among("ga", false).isEmpty()); assertTrue(SettingsIndex.among("vault", true).isEmpty())
        rule.runOnUiThread { rule.activity.nav!!.home() }; rule.tap("Search"); rule.write("Search chats and messages", "ludo"); rule.see("IN THIS APP"); rule.shot("search-in-app"); rule.gone("Nothing found"); rule.tap("Homeward"); rule.gone("IN THIS APP")
    }
    /** The index is written by hand: each name must stand on the page it leads to. */
    @Test fun whatTheIndexPromisesStandsOnItsPage() {
        rule.work { e.save { s: Settings -> s.copy(lock = true) } }; val lost = ArrayList<String>()
        for ((p, all) in SettingsIndex.all.filter { it.page is Page.Settings && it.title != "Without Google" /* only on a phone that Google can wake */ }.groupBy { it.page }) { go(p); for (x in all) if (runCatching { rule.holds(x.title) { x.title.lowercase() in rule.words().lowercase() } }.isFailure) lost += "${x.title} on ${x.where}" }
        assertTrue(lost.joinToString(), lost.isEmpty())
    }
}
