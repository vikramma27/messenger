package app.relay

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Phone
import app.relay.core.Recorded
import app.relay.core.Recording
import app.relay.core.RecordingState
import app.relay.core.Relay
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.record.Meta
import app.relay.record.Mp4
import app.relay.record.Reel
import app.relay.record.ReelWriter
import app.relay.record.Track
import app.relay.record.Who
import app.relay.record.fileName
import app.relay.record.hex
import app.relay.record.of
import app.relay.ui.Page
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
import java.io.File
import java.util.Base64
import kotlin.math.sin

/** The place "Recordings", its player, and where one chooses what is recorded. Pictures in build/shots/reel-*. */
@RunWith(RobolectricTestRunner::class)
class ReelPagesTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val bench get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val graph get() = bench.graph as BenchGraph
    private val e get() = bench.phone.e
    private val nav get() = rule.activity.nav!!
    private lateinit var relay: Relay
    private lateinit var guest: Phone
    private lateinit var host: Phone

    @Before fun setUp() {
        relay = Relay()
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
        rule.see("Chats"); guest = rule.work { relay.join("Guest", "guest_one") }; host = rule.work { relay.join("Host", "host_one") }
        rule.work { befriend(bench.phone, guest); befriend(bench.phone, host) }
    }
    @After fun tearDown() { guest.close(); host.close(); bench.phone.close(); relay.close() }

    private val day = 24 * 3_600_000L

    /** A recorded call as the app makes it: a talk back and forth, sealed in a file, and its line in the list. */
    private fun call(who: Phone, name: String, ago: Long, seconds: Int, video: Boolean = false, torn: Boolean = false, change: (Meta) -> Meta = { it }) = rule.work {
        val key = Reel.newKey(); val id = Reel.newId(); val at = e.now() - ago; val m = Meta("call-$ago", who.id, name, startedAt = at, people = listOf(Who("me", "Local User"), Who(who.id, name)), torn = torn).let(change)
        val spot = graph.reels.make(fileName(at)); val w = ReelWriter(spot.disk, key, null, m, id); w.track(Track(Track.SOUND, Mp4.AAC, listOf("EYg=")))
        if (video) w.track(Track(Track.PICTURE, Mp4.AVC, listOf("Z0IAHw==", "aM48gA=="), 720, 1280))
        for (s in 0 until seconds) {
            repeat(47) { w.sound(ByteArray(80)) }; if (video) w.look(s * 1000L, true, ByteArray(300))
            val turn = (sin(s / 5.0) + sin(s / 2.3 + ago) * 0.7); val v = { k: Int -> (78 + 30 * sin(s * 1.7 + k * 2.1)).toInt().toByte() }
            repeat(4) { k -> w.loud(m.people.indices.associateWith { i -> if (kotlin.math.abs(turn) < 0.18) 0 else if ((turn > 0) == (i == 0)) v(k) else if (i > 1 && s % 9 < 3) v(k) else 4 }) }
            if (s % 10 == 9) w.piece()
        }
        check(w.end())
        val r = Reel.open(spot.disk, key)!!.let { Recording(id.hex(), m.call, who.id, name, false, spot.uri, spot.name, Base64.getEncoder().encodeToString(key), at).of(it) }; spot.disk.close()
        e.tx { put(r) }; r
    }

    private fun fill(): List<Recording> = listOf(
        call(guest, "Guest", 2 * 3_600_000L, 754, video = true), call(host, "Host", 1 * day, 47), call(guest, "Guest", 3 * day, 3_100) { it.copy(star = true, name = "Plans for the garden", note = "The bench goes under the tree, herbs near the door") },
        call(host, "Host", 34 * day, 260, torn = true), call(guest, "Guest", 36 * day, 1_250),
    )
    private fun rows() = rule.work { e.tx { recordings() } }
    private fun list() { rule.runOnUiThread { nav.go(Page.Recordings()) }; rule.waitForIdle() }
    private fun play(r: Recording, at: Long = r.millis / 3): ReelPlayback { rule.runOnUiThread { nav.go(Page.Recorded(r.id)) }; rule.holds("it is open") { graph.tape.listen.now.value?.r?.id == r.id }; val p = graph.tape.listen.now.value!!.play as ReelPlayback; rule.runOnUiThread { p.long(r.millis); p.to(at) }; rule.waitForIdle(); return p }
    private fun theme(t: Int) { rule.work { e.save { it.copy(theme = t) } }; rule.waitForIdle() }
    private fun both(name: String) { theme(Theme.LIGHT); rule.shot("$name-day"); theme(Theme.DARK); rule.shot("$name-night"); theme(Theme.LIGHT) }

    @Test fun anEmptyPlaceSaysWhatItIsFor() { list(); rule.see("No recordings yet"); assertEquals(emptyList<String>(), rule.stumbles()); both("reel-empty"); rule.tap("Choose what to record"); rule.see("VIDEO CALLS") }

    @Test fun theListAndWhatOneCanDoInIt() {
        fill(); list(); rule.see("Plans for the garden"); rule.see("5 recordings"); rule.see("Only this installation can open them"); both("reel-list"); assertEquals(emptyList<String>(), rule.stumbles())
        rule.tap("By person"); rule.shot("reel-people"); rule.tap("By month")
        rule.tap("With a star"); rule.gone("Host"); rule.see("Plans for the garden"); rule.tap("With a star")
        rule.tap("Search recordings"); rule.write("A name or a note", "bench"); rule.see("Plans for the garden"); rule.gone("Host"); rule.shot("reel-search"); rule.write("A name or a note", "zzz"); rule.see("Nothing found"); rule.shot("reel-nothing")
    }

    @Test fun severalAreChosenAndDeleted() {
        fill(); list(); rule.see("Plans for the garden")
        rule.onAllNodes(hasText("Host", substring = true)).onLast().performTouchInput { longClick() }; rule.see("1 chosen"); rule.tap("Plans for the garden"); rule.see("2 chosen"); rule.shot("reel-chosen")
        val before = rows(); rule.tap("Delete"); rule.see("Delete 2 recordings?"); rule.see("There is no other copy"); rule.shot("reel-delete"); rule.tap("Delete"); rule.holds("three are left") { rows().size == 3 }
        (before - rows().toSet()).forEach { assertFalse(File(it.uri).exists()) }
    }

    @Test fun nothingLeavesTheEncryptionWithoutAWord() { val r = fill()[1]; play(r); rule.tap("More"); rule.tap("Save as ordinary file"); rule.see("everybody who has it, or this phone, can open it"); rule.shot("reel-leave"); rule.tap("Cancel"); rule.gone("Leave the encryption?") }

    @Test fun thePlayerOfAVoiceCall() {
        val r = fill()[2]; val p = play(r); rule.see("Plans for the garden"); rule.see("The bench goes under the tree"); both("reel-play"); assertEquals(emptyList<String>(), rule.stumbles())
        rule.tap("Forward 10 seconds"); assertEquals(r.millis / 3 + 10_000, p.at); rule.tap("Back 10 seconds"); assertEquals(r.millis / 3, p.at)
        rule.tap("2\u00d7"); assertEquals(2f, p.speed); rule.onNode(hasContentDescription("Place in the recording")).performSemanticsAction(SemanticsActions.SetProgress) { it(0.5f) }; assertEquals(r.millis / 2, p.at)
        rule.onNode(hasContentDescription("Place in the recording")).performTouchInput { down(center.copy(x = width * 0.25f)); up() }; assertEquals(r.millis * 0.25f, p.at.toFloat(), r.millis * 0.02f)
        assertTrue(rule.onNode(hasContentDescription("Place in the recording")).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)!!.contains(" of "))
        rule.runOnUiThread { nav.back() }; rule.waitForIdle(); assertFalse("it goes on when the page is left", p.released)
    }

    @Test fun nameNoteAndStar() {
        val r = fill()[1]; play(r); rule.tap("Star"); rule.holds("starred") { rows().single { it.id == r.id }.star }; rule.tap("More"); rule.tap("Name and note"); rule.write("Name", "Tickets"); rule.write("Note", "Friday, two seats"); rule.shot("reel-name"); rule.tap("Save")
        rule.see("Tickets"); rule.see("Friday, two seats"); val now = rows().single { it.id == r.id }; rule.work { graph.tape.open(now)!!.use { x -> assertEquals("Tickets", x.meta!!.name); assertEquals("Friday, two seats", x.meta!!.note); assertTrue(x.meta!!.star) } }
    }

    @Test fun thePlayerOfAVideoCall() { val r = fill()[0]; play(r); rule.see("Large picture"); both("reel-film"); rule.tap("Large picture"); rule.see("Back"); rule.shot("reel-large"); assertEquals(emptyList<String>(), rule.stumbles()) }
    @Test fun oneThatWasCutOffSaysSo() { val r = fill()[3]; play(r); rule.see("The app ended during this call"); rule.shot("reel-torn") }
    @Test fun aFileThatIsGoneSaysSo() { val r = fill()[1]; File(r.uri).delete(); rule.runOnUiThread { nav.go(Page.Recorded(r.id)) }; rule.see("no longer in its folder"); rule.shot("reel-gone"); rule.see("Take it off the list"); assertEquals(RecordingState.GONE, rows().single { it.id == r.id }.state) }

    @Test fun whoeverSwitchesItOnReadsTheCardOnce() {
        rule.runOnUiThread { nav.go(Page.Settings("recording")) }; rule.see("VOICE CALLS"); both("reel-choices"); rule.tap("Every call"); rule.shot("reel-card"); assertEquals("not before the card was read", Recorded.NEVER, e.settings.value.recordVoice)
    }

    /** While it plays, sixty times a second, the thread is only moved: what is sewn stays sewn, and nothing heavy is given to the phone. */
    @Test fun theRunningThreadIsSewnOnce() {
        val r = fill()[2]; val p = play(r, 600_000)
        fun look(at: Long): Watcher { rule.runOnUiThread { p.to(at) }; rule.waitForIdle(); val v = rule.activity.window.decorView; return Watcher(v.width, v.height).also { w -> rule.runOnUiThread { v.draw(w) } } }
        look(600_000); val once = look(600_016); val again = look(600_016); val frames = (2..12).map { look(600_000L + it * 16) }
        assertTrue("the thread is not among what is drawn: ${once.pictures.values}", once.pictures.values.any { it.startsWith("Reel") })
        assertEquals(emptySet<String>(), (listOf(once, again) + frames).flatMap { it.heavy }.toSet()); assertEquals(emptySet<String>(), Watcher.madeAnew(once, again, frames))
    }

    private fun everything(name: String) { val all = fill(); list(); rule.see("Guest"); rule.shot("reel-$name-list"); assertEquals(emptyList<String>(), rule.stumbles()); play(all[2]); rule.shot("reel-$name-play"); assertEquals(emptyList<String>(), rule.stumbles()); play(all[0]); rule.shot("reel-$name-film"); rule.runOnUiThread { nav.go(Page.Settings("recording")) }; rule.waitForIdle(); rule.shot("reel-$name-choices") }
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun small() = everything("small")
    @Config(qualifiers = "w360dp-h780dp-xhdpi", fontScale = 2f) @Test fun largeText() = everything("large-text")
    @Config(qualifiers = "w892dp-h412dp-land-xhdpi") @Test fun lyingDown() = everything("lying")
    @Config(qualifiers = "w1280dp-h800dp-mdpi") @Test fun tablet() = everything("tablet")
}
