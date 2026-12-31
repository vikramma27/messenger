package app.relay

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.provider.Settings
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Relay
import app.relay.core.Theme
import app.relay.core.join
import app.relay.ui.Maker
import app.relay.ui.Page
import app.relay.ui.open
import app.relay.ui.stepsOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBuild

/** The help against makers that stop apps: chosen by the phone itself, and each button opens a page that exists. */
@RunWith(RobolectricTestRunner::class)
class MakersTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val bench get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private lateinit var relay: Relay

    @Before fun setUp() {
        relay = Relay()
        rule.work { bench.phone.e.account.join(relay.door(), "local_user", "Local User"); bench.phone.e.save { it.copy(introDone = true) } }; rule.see("Chats")
    }
    @After fun tearDown() { bench.phone.close(); relay.close() }

    private fun made(brand: String, maker: String) { ShadowBuild.setBrand(brand); ShadowBuild.setManufacturer(maker) }
    private fun there(c: ComponentName, action: String? = null) {
        val p = shadowOf(bench.packageManager); p.addActivityIfNotPresent(c)
        if (action != null) p.addIntentFilterForActivity(c, IntentFilter(action).apply { addCategory(Intent.CATEGORY_DEFAULT) })
    }
    private fun strict() { shadowOf(bench).checkActivities(true) }
    private fun details() = there(ComponentName("com.android.settings", "com.android.settings.Details"), Settings.ACTION_APPLICATION_DETAILS_SETTINGS).also { shadowOf(bench.packageManager).addIntentFilterForActivity(ComponentName("com.android.settings", "com.android.settings.Details"), IntentFilter(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply { addCategory(Intent.CATEGORY_DEFAULT); addDataScheme("package") }) }
    private fun delivery() { rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.go(Page.Settings("delivery")) }; rule.waitForIdle() }

    @Test fun eachPhoneIsKnownByItsName() {
        val all = mapOf(("Redmi" to "Xiaomi") to Maker.XIAOMI, ("POCO" to "Xiaomi") to Maker.XIAOMI, ("samsung" to "samsung") to Maker.SAMSUNG, ("realme" to "realme") to Maker.OPPO, ("OPPO" to "OPPO") to Maker.OPPO, ("OnePlus" to "OnePlus") to Maker.ONEPLUS,
            ("iQOO" to "vivo") to Maker.VIVO, ("motorola" to "motorola") to Maker.MOTOROLA, ("Nokia" to "HMD Global") to Maker.NOKIA, ("Infinix" to "INFINIX MOBILITY LIMITED") to Maker.TECNO, ("TECNO" to "TECNO MOBILE LIMITED") to Maker.TECNO, ("google" to "Google") to null, ("" to "") to null)
        all.forEach { (p, m) -> assertEquals("$p", m, Maker.of(p.first, p.second)) }
        assertNull(Maker.of(null, null)); assertNull("a word inside another", Maker.of("notsamsungatall", "x"))
        Maker.entries.forEach { m -> val s = stepsOf(m); assertTrue("$m", s.size in 2..3 && s.map { it.title }.toSet().size == s.size && s.any { it.doors.isNotEmpty() }) }
    }

    @Test fun thePageOfTheMakerOpens() {
        val c = ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"); there(c); details(); strict()
        assertEquals(true, stepsOf(Maker.XIAOMI)[0].open(rule.activity)); assertEquals(c, shadowOf(bench).nextStartedActivity.component)
        there(ComponentName("com.samsung.android.lool", "com.samsung.android.sm.List"), "com.samsung.android.sm.ACTION_OPEN_CHECKABLE_LISTACTIVITY")
        assertEquals(true, stepsOf(Maker.SAMSUNG)[0].open(rule.activity)); shadowOf(bench).nextStartedActivity.let { assertEquals(2, it.getIntExtra("activity_type", -1)); assertEquals("com.samsung.android.lool", it.`package`) }
    }

    @Test fun withoutThatPageTheOneOfTheAppOpensAndItIsSaid() {
        made("Redmi", "Xiaomi"); details(); strict(); delivery(); rule.see("On phones of Xiaomi, Redmi and Poco".uppercase())
        rule.tap("Open the page: Allow autostart"); rule.see("This phone has no page of its own for it.")
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, shadowOf(bench).nextStartedActivity.action)
    }

    @Test fun withoutAnyPageNothingBreaks() { strict(); assertNull(stepsOf(Maker.TECNO)[0].open(rule.activity)); assertNull("only the hand", stepsOf(Maker.TECNO)[2].open(rule.activity)) }

    @Test fun otherPhonesSeeNothingOfIt() { made("google", "Google"); delivery(); rule.see("Test the connection"); rule.gone("The app cannot see whether these are set, so it does not remind you of them.") }

    private fun looks(name: String, brand: String, maker: String, scale: Float, theme: Int) {
        made(brand, maker); rule.work { bench.phone.e.save { it.copy(textScale = scale, theme = theme) } }; delivery()
        rule.see("so it does not remind you").let { runCatching { it.performScrollTo() } }; rule.shot("points-6-$name"); assertEquals(emptyList<String>(), rule.stumbles()); assertEquals(emptyList<String>(), rule.crooked())
    }
    @Test fun byDay() = looks("day", "samsung", "samsung", 1f, Theme.LIGHT)
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun onTheNarrowestPhone() = looks("narrow", "Redmi", "Xiaomi", 2f, Theme.LIGHT)
    @Config(qualifiers = "w800dp-h1280dp-xhdpi") @Test fun onATabletAtNight() = looks("tablet", "vivo", "vivo", 1f, Theme.DARK)
}
