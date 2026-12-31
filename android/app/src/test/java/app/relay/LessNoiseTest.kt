package app.relay

import android.Manifest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.online
import app.relay.ui.Rig
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The switch "Less noise" beside a recording. */
@RunWith(RobolectricTestRunner::class)
class LessNoiseTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private lateinit var relay: Relay
    private lateinit var other: Phone

    @Before fun setUp() {
        quietRig(); shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO); relay = Relay(); other = rule.work { relay.join("Contact", "contact_one") }
        rule.work { e.account.join(relay.door(), "local_user", "Local User"); app.phone.online(); befriend(app.phone, other); e.save { it.copy(introDone = true) } }; rule.see("Chats")
    }
    @After fun tearDown() { other.close(); app.phone.close(); relay.close(); quietRig() }
    private fun record() { rule.runOnUiThread { rule.activity.nav!!.talk(other.id) }; rule.see("Record a voice message"); rule.onNode(hasContentDescription("Record a voice message")).performSemanticsAction(SemanticsActions.OnClick); rule.see("Delete the recording") }
    private val mic get() = FakeMic.all.last()

    private fun switched(name: String) {
        Rig.quiet = { true }; record(); rule.see("Less noise"); assertTrue("off until somebody wants it", mic.calms.isEmpty()); rule.shot("noise-off-$name"); rule.tap("Less noise"); rule.holds("it filters, and that is kept") { mic.calms.toList() == listOf(true) && e.settings.value.lessNoise }; rule.shot("noise-on-$name")
        assertEquals(emptyList<String>(), rule.stumbles()); rule.see("Send"); rule.tap("Less noise"); rule.holds("off again") { mic.calms.toList() == listOf(true, false) && !e.settings.value.lessNoise }; rule.tap("Less noise"); rule.holds("on") { e.settings.value.lessNoise }
        rule.tap("Delete the recording"); record(); assertEquals("the next one begins with it", listOf(true), mic.calms.toList()); rule.tap("Delete the recording")
    }
    @Test fun theSwitchIsRemembered() = switched("phone")
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun theSwitchOnASmallPhoneInLargeText() = switched("small")

    @Test fun aPhoneWithoutAFilterShowsNone() { rule.work { e.save { it.copy(lessNoise = true) } }; record(); rule.see("Send"); assertFalse("Less noise" in rule.words()); assertTrue("nothing is asked of it", mic.calms.isEmpty()); rule.tap("Delete the recording") }

    @Test fun aFilterThatDoesNotStartIsSaidAndTheVoiceStays() { Rig.quiet = { true }; FakeMic.refuses = true; rule.work { e.save { it.copy(lessNoise = true) } }; record(); rule.see("filter against noise did not start"); rule.see("Stop and listen"); rule.tap("Stop and listen"); rule.see("Send the voice message") }
}
