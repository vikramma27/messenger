package app.relay

import android.app.Notification
import android.os.Build
import android.view.View
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import app.relay.calls.Call
import app.relay.calls.CallService
import app.relay.calls.PhoneOutside
import app.relay.calls.Place
import app.relay.calls.Seat
import app.relay.calls.Stage
import app.relay.core.Phone
import app.relay.core.Preview
import app.relay.core.Relay
import app.relay.core.befriend
import app.relay.core.join
import app.relay.ui.Day
import app.relay.work.Notifier
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * A call outside the app. From Android 12 on its look is what keeps it at the top, from being swiped away and in the line of the clock, and Android takes no
 * other content for it: there the app gives colours, face, signs and words. Up to Android 11 nothing of that hangs on the look, and the whole content is the app's.
 */
@Suppress("DEPRECATION")
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h892dp-xhdpi")
class CallLookTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val bench get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = bench.phone.e
    private lateinit var relay: Relay
    private lateinit var b: Phone

    @Before fun setUp() {
        relay = Relay()
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true, preview = Preview.ALL) } }
        b = rule.work { relay.join("Host", "host_one") }
        rule.work { befriend(bench.phone, b) }
        rule.see("Chats")
    }
    @After fun tearDown() { b.close(); bench.phone.close(); relay.close() }

    private val out get() = PhoneOutside(bench.graph)
    private fun call(stage: Stage, video: Boolean = false, name: String = "Host") = Call("one", b.id, false, false, b.id, name, null, e.now(), video).also {
        it.seats += Seat(b.id, name, null); it.stage = stage; if (stage == Stage.ON) { it.seats[0].place = Place.ON; it.answeredAt = System.currentTimeMillis() - 65_000 }
    }
    private fun note(c: Call, seen: Boolean = false) = rule.work { out.notification(c, seen) }

    private fun every(): List<Pair<String, Notification>> = listOf(
        "rings" to note(call(Stage.ASKING)), "rings with a picture" to note(call(Stage.ASKING, true)), "a long name" to note(call(Stage.ASKING, name = "Everybody who wants to walk around the lake on Sunday")),
        "rings, locked" to note(call(Stage.ASKING)).publicVersion, "runs" to note(call(Stage.ON)), "on hold" to note(call(Stage.ON).also { it.held = true }), "shares the screen" to note(call(Stage.ON).also { it.sharing = true }),
        "a second one" to rule.work { val c = call(Stage.ASKING); val hidden = PhoneOutside.Look(); out.beside(c, "Host", hidden, false) },
    )

    /** What rings, stays and fills the screen hangs on these: they are the same on every Android, whatever the look. */
    private fun rings() {
        val n = note(call(Stage.ASKING))
        assertEquals(Notifier.CALLS, n.channelId); assertEquals(Notification.CATEGORY_CALL, n.category); assertEquals(Notification.PRIORITY_MAX, n.priority)
        assertNotNull("lights up a dark phone", n.fullScreenIntent); assertTrue("not wiped away", n.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertTrue("${n.extras.getString(Notification.EXTRA_TEMPLATE) ?: n.extras.getString("androidx.core.app.extra.COMPAT_TEMPLATE")}", listOf(Notification.EXTRA_TEMPLATE, "androidx.core.app.extra.COMPAT_TEMPLATE").any { "CallStyle" in n.extras.getString(it).orEmpty() })
        assertEquals("quiet once its page is seen", Notifier.ONGOING, note(call(Stage.ASKING), true).channelId)
    }

    @Test fun fromAndroid12OnAndroidKeepsItsHandOnACall() {
        rings()
        val n = note(call(Stage.ASKING)); val runs = note(call(Stage.ON))
        for (x in listOf(n, runs)) { assertNull("Android would not show it", x.contentView); assertNull(x.bigContentView); assertNull(x.headsUpContentView) }
        for (x in listOf(n, n.publicVersion, out.build(call(Stage.ON), ""))) assertNotNull("a sign of the app, not a letter from Android", x.extras.getParcelable<android.app.Person>(Notification.EXTRA_CALL_PERSON)?.icon)
        assertFalse("nobody is named on a locked screen", n.publicVersion.drawn(bench).any { "Host" in it } || n.publicVersion.extras.getParcelable<android.app.Person>(Notification.EXTRA_CALL_PERSON)?.name != "Contact")
        assertEquals(Day.success.toArgb(), n.extras.getInt(Notification.EXTRA_ANSWER_COLOR)); assertEquals(Day.danger.toArgb(), n.extras.getInt(Notification.EXTRA_DECLINE_COLOR))
        assertTrue("the running call wears the colour of its caller", runs.extras.getBoolean(Notification.EXTRA_COLORIZED)); assertFalse("not the one that rings: Android allows it to a service only", n.extras.getBoolean(Notification.EXTRA_COLORIZED))
        val sharing = note(call(Stage.ON).also { it.sharing = true })
        assertTrue("sharing can be stopped from outside", sharing.actions.orEmpty().any { it.title.toString() == "Stop sharing" })
    }

    @Config(sdk = [30], qualifiers = "w412dp-h892dp-xhdpi") @Test fun upToAndroid11TheWholeCallIsTheApps() {
        rings()
        val n = note(call(Stage.ASKING))
        for (v in listOf(n.contentView, n.bigContentView, n.headsUpContentView)) assertEquals(listOf("Host", "Incoming voice call", "Decline", "Answer"), v.open(bench).said())
        assertEquals("nobody is named on a locked screen", listOf("Contact", "Incoming voice call", "Decline", "Answer"), n.publicVersion.contentView.open(bench).said())
        n.headsUpContentView.open(bench).press("Decline"); org.robolectric.shadows.ShadowLooper.idleMainLooper()
        rule.holds("Decline reaches the call") { shadowOf(bench).nextStartedService?.action == CallService.DECLINE }
        n.headsUpContentView.open(bench).press("Answer"); org.robolectric.shadows.ShadowLooper.idleMainLooper()
        rule.holds("Answer opens its page") { shadowOf(bench).nextStartedActivity?.component?.className?.endsWith("CallActivity") == true }
        val runs = note(call(Stage.ON)).bigContentView.open(bench)
        assertEquals(listOf("End"), runs.presses()); runs.all().filterIsInstance<android.widget.Chronometer>().single().let { assertEquals("Call in progress · %s", it.format); assertTrue(it.text.toString(), Regex("\\d+:\\d\\d").containsMatchIn(it.text)) }
        assertEquals(listOf("Host", "On hold", "End"), note(call(Stage.ON).also { it.held = true }).bigContentView.open(bench).said())
        assertEquals(listOf("Stop sharing", "End"), note(call(Stage.ON).also { it.sharing = true }).bigContentView.open(bench).presses())
        fits(); sheet(bench, every(), "calls", false); sheet(bench, every(), "calls", true)
    }

    @Config(sdk = [30], qualifiers = "w320dp-h568dp-xhdpi") @Test fun onASmallPhoneWithLargeLetters() {
        val r = bench.resources; r.configuration.fontScale = 2f; r.updateConfiguration(r.configuration, r.displayMetrics)
        fits(); sheet(bench, every(), "calls-small-largest-letters", false, 2f, 304)
        assertEquals("the small one says it too", listOf("Host", "On hold", "End"), note(call(Stage.ON).also { it.held = true }).contentView.open(bench).said())
    }

    /** A watch, or a reader that speaks what comes down, takes the data of a note and not what it shows: both say the same. */
    @Config(sdk = [30, 31, 36]) @Test fun theDataSaysWhatTheNoteShows() {
        fun Notification.data() = extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        assertEquals("Incoming voice call", note(call(Stage.ASKING)).data()); assertEquals("Call in progress", note(call(Stage.ON)).data())
        assertEquals("On hold", note(call(Stage.ON).also { it.held = true }).data()); assertEquals("Sharing your screen", note(call(Stage.ON).also { it.sharing = true }).data())
        assertEquals("Calling while you are in a call", every().toMap()["a second one"]!!.data())
    }

    /** Android 15 folds notes that name no group into one line: the running call had no clock and no way to end it there. */
    @Test fun aNoteOfACallIsNeverFoldedAway() {
        for ((what, n) in every()) { assertNotNull(what, n.group); assertEquals(what, 0, n.flags and Notification.FLAG_GROUP_SUMMARY) }
        val all = every().toMap(); assertNotEquals("each stands by itself", all["runs"]!!.group, all["a second one"]!!.group)
    }

    /** Every note of a call, on every Android from 11 to 16 but 12L, as Android itself builds it: its buttons are there and can be touched, large and while it comes down. */
    @Config(sdk = [30, 31, 33, 34, 35, 36], qualifiers = "w412dp-h892dp-xhdpi") @Test fun noCallLosesItsButtons() {
        val theirs = Build.VERSION.SDK_INT >= 31 // there the words are Android's
        val rings = setOf("decline", "answer"); val runs = setOf(if (theirs) "hang up" else "end")
        val want = mapOf("rings" to rings, "rings with a picture" to if (theirs) setOf("decline", "video") else rings, "a long name" to rings, "rings, locked" to rings, "a second one" to rings,
            "runs" to runs, "on hold" to runs, "shares the screen" to runs + "stop sharing")
        val all = every(); assertEquals(want.keys, all.map { it.first }.toSet())
        val bad = all.flatMap { (what, n) -> n.offers(bench).mapNotNull { (size, got) -> if (got.toSet() == want[what] && got.size == want[what]!!.size) null else "$what, $size: $got, not ${want[what]}" } }
        assertEquals("Android ${Build.VERSION.SDK_INT}", emptyList<String>(), bad)
    }

    /** The page opens right after the note, before the database has answered it: it showed a stranger's face and colour for that moment. */
    @Test fun thePageBeginsWithTheFaceOfTheNote() {
        val other = (app.relay.ui.Looks.natural(b.id) + 3) % 8
        rule.work { e.chats.change(b.id) { it.copy(dye = other) } }
        note(call(Stage.ASKING)); assertEquals(other, PhoneOutside.known.dye(b.id))
    }

    /** 92 dp are all that Android 8 gives a small notification, 148 dp one that comes down. */
    private fun fits() {
        val d = bench.resources.displayMetrics.density; val w = (minOf(bench.resources.configuration.screenWidthDp, 412) - 16) * d
        fun high(v: android.widget.RemoteViews) = v.open(bench).let { it.measure(View.MeasureSpec.makeMeasureSpec(w.toInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED); it.measuredHeight / d }
        for ((what, n) in every()) { assertTrue("$what, small: ${high(n.contentView)}", high(n.contentView) <= 92.5f); assertTrue("$what, coming down: ${high(n.headsUpContentView)}", high(n.headsUpContentView) <= 148.5f) }
    }

    @Test fun picturesByDayAndNight() { sheet(bench, every(), "calls", false); sheet(bench, every(), "calls", true) }
}
