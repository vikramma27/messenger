package app.relay

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Relay
import app.relay.core.Theme
import app.relay.ui.pass
import app.relay.work.ShareProvider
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

/** What goes to another app: asked in our own sheet, and handed over exactly as Android's window did. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h892dp-xhdpi")
class PassingTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private lateinit var relay: Relay

    @Before fun setUp() {
        relay = Relay()
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
        rule.see("No threads yet")
        while (shadowOf(rule.activity).nextStartedActivity != null) Unit
    }
    @After fun tearDown() { app.graph.passing.value = null; app.phone.close(); relay.close() }

    private fun words() = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "A thread")
    private fun send() { rule.runOnUiThread { rule.activity.pass(words()) }; rule.see("Share with") }
    private fun view(out: (Boolean) -> Unit = {}) = rule.runOnUiThread { ShareProvider.view(rule.activity, "notes.pdf", "application/pdf", out) { "paper".byteInputStream() } }
    private fun started(): Intent { var i: Intent? = null; rule.holds("an app is opened") { i = shadowOf(rule.activity).nextStartedActivity ?: i; i != null }; return i!! }
    private fun nobody() { rule.waitForIdle(); assertNull(shadowOf(rule.activity).nextStartedActivity) }
    private fun shown() = rule.onAllNodes(SemanticsMatcher("a door") { n -> n.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text in NAMES }).fetchSemanticsNodes(false).map { it.config[SemanticsProperties.Text].first().text }

    @Test fun theAppsAreShownByNameAndTheChosenOneGetsIt() {
        neighbour(app, "org.wool", "Wool", Intent.ACTION_SEND); neighbour(app, "org.cork", "Cork", Intent.ACTION_SEND)
        neighbour(app, "org.cork", "Barn", Intent.ACTION_SEND, app = "Cork"); neighbour(app, "org.shut", "Flax", Intent.ACTION_SEND, exported = false)
        neighbour(app, app.packageName, "Myself", Intent.ACTION_SEND); neighbour(app, "org.pictures", "Reed", Intent.ACTION_SEND, type = "image/*")
        send(); assertEquals("without this app, a door that is shut, and one that takes only pictures", listOf("Barn", "Cork", "Wool"), shown())
        nobody(); assertEquals(emptyList<String>(), rule.stumbles())
        rule.tap("Wool"); val i = started()
        assertEquals("org.wool", i.component!!.packageName); assertEquals(Intent.ACTION_SEND, i.action); assertEquals("A thread", i.getStringExtra(Intent.EXTRA_TEXT))
        rule.gone("Share with")
        send(); assertEquals("the one used last comes first", listOf("Wool", "Barn", "Cork"), shown())
    }

    @Test fun closingPassesNothingOn() {
        neighbour(app, "org.wool", "Wool", Intent.ACTION_SEND)
        send(); rule.tap("Close"); rule.gone("Share with"); nobody()
    }

    @Test fun nobodyThereIsSaid() {
        rule.runOnUiThread { rule.activity.pass(words()) }; rule.see("No app on this phone takes this.")
        view(); rule.see("No app on this phone opens this kind of file."); nobody()
    }

    @Test fun oneAppForAFileOpensAtOnceAndTwoAreAsked() {
        neighbour(app, "org.wool", "Wool", Intent.ACTION_VIEW, type = "application/pdf")
        val out = ArrayList<Boolean>(); view { out += it }
        val i = started(); assertEquals("org.wool", i.component!!.packageName); assertEquals("application/pdf", i.type); assertEquals(listOf(true), out)
        assertTrue("it may read the file", i.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertEquals("paper", app.contentResolver.openInputStream(i.data!!)!!.use { it.readBytes().decodeToString() })
        neighbour(app, "org.cork", "Cork", Intent.ACTION_VIEW, type = "application/pdf")
        view { out += it }; rule.see("Open with"); nobody(); assertEquals("nobody has left yet", listOf(true), out)
        rule.tap("Close"); rule.gone("Open with"); nobody(); assertEquals(listOf(true), out)
        view { out += it }; rule.see("Open with"); rule.tap("Cork"); assertEquals("org.cork", started().component!!.packageName); assertEquals(listOf(true, true), out)
    }

    @Test fun severalFilesGoTogether() {
        neighbour(app, "org.wool", "Wool", Intent.ACTION_SEND_MULTIPLE)
        rule.runOnUiThread { ShareProvider.send(rule.activity, listOf(Triple("a.jpg", "image/jpeg") { "a".byteInputStream() }, Triple("b.pdf", "application/pdf") { "b".byteInputStream() })) }
        rule.see("Share with"); rule.tap("Wool"); val i = started()
        assertEquals(2, i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)!!.size); assertEquals(2, i.clipData!!.itemCount); assertEquals("*/*", i.type)
    }

    /** What was to be passed on may come from a hidden chat: with the app gone, or its lock shut, the question is gone too. */
    @Test fun itDoesNotWaitWhileTheAppIsAway() {
        neighbour(app, "org.wool", "Wool", Intent.ACTION_SEND)
        send(); rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED); rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.gone("Share with"); assertNull(app.graph.passing.value)
        send(); rule.runOnUiThread { app.graph.lock.shown.value = true }; rule.gone("Share with"); assertNull(app.graph.passing.value)
    }

    private fun look(name: String, theme: Theme) {
        for (n in NAMES) neighbour(app, "org." + n.filter(Char::isLetter).lowercase(), n, Intent.ACTION_SEND)
        neighbour(app, "org.cork", "Save to a drawer", Intent.ACTION_SEND, app = "Cork")
        rule.work { e.save { it.copy(theme = theme) } }
        send(); rule.see("Barn"); rule.shot("passing/$name")
        assertEquals(emptyList<String>(), rule.stumbles()); assertEquals(emptyList<String>(), rule.crooked())
    }
    @Test fun looksByDay() = look("day", Theme.LIGHT)
    @Test fun looksByNight() = look("night", Theme.DARK)
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun looksOnASmallPhone() = look("small", Theme.LIGHT)
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun looksSmallWithLargeText() = look("small-large", Theme.DARK)
    @Config(qualifiers = "w892dp-h412dp-land-xhdpi") @Test fun looksLyingDown() = look("lying", Theme.LIGHT)
    @Config(qualifiers = "w1280dp-h800dp-land-mdpi") @Test fun looksOnATablet() = look("tablet", Theme.DARK)

    private companion object { val NAMES = listOf("Wool", "Cork", "Barn", "Flax", "Myself", "Reed", "Messages", "Letters and parcels", "Print", "Notebook", "Drawer") }
}
