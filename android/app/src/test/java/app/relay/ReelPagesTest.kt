package app.relay

import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.relay.calls.Call
import app.relay.calls.CallScreen
import app.relay.calls.CallStrip
import app.relay.calls.Place
import app.relay.calls.RoomActs
import app.relay.calls.Seat
import app.relay.calls.Stage
import app.relay.calls.TableStrip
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
import app.relay.record.Now
import app.relay.record.Reel
import app.relay.record.ReelWriter
import app.relay.record.Taping
import app.relay.record.Track
import app.relay.record.Who
import app.relay.record.fileName
import app.relay.record.hex
import app.relay.record.of
import app.relay.ui.Acts
import app.relay.ui.AppTheme
import app.relay.ui.DevicePlayback
import app.relay.ui.LocalActs
import app.relay.ui.LocalHaptics
import app.relay.ui.Page
import app.relay.ui.outside
import app.relay.ui.taping
import kotlin.math.sin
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
import org.robolectric.shadows.ShadowMediaPlayer
import java.io.File
import java.nio.channels.FileChannel
import java.util.Base64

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

    /** What plays outside the app: name and buttons in the app's own content up to Android 11, and no name where nothing may be said. */
    @Config(sdk = [30], qualifiers = "w412dp-h892dp-xhdpi") @Test fun outsideTheAppARecordedCallPlaysInTheAppsLook() {
        play(call(guest, "Guest", 2 * 3_600_000L, 47))
        val s = org.robolectric.Robolectric.buildService(app.relay.work.ReelService::class.java, android.content.Intent(bench, app.relay.work.ReelService::class.java)).create()
        rule.runOnUiThread { s.startCommand(0, 1) }
        val shade = org.robolectric.Shadows.shadowOf(bench.getSystemService(android.app.NotificationManager::class.java))
        fun said() = shade.getNotification(app.relay.work.ReelService.ID)?.contentView?.open(bench)?.said().orEmpty()
        rule.holds("name and buttons") { said().let { "Guest" in it && "Stop" in it && ("Pause" in it || "Play" in it) } }
        rule.work { e.save { it.copy(preview = app.relay.core.Preview.NOTHING) } }
        rule.holds("no name") { said().let { it.isNotEmpty() && it.first() == "Recorded call" && "Guest" !in it } }
        rule.runOnUiThread { s.destroy() }
    }

    @Test fun theListAndWhatOneCanDoInIt() {
        fill(); list(); rule.see("Plans for the garden"); rule.see("5 recordings"); rule.see("Only this installation can open them"); both("reel-list"); assertEquals(emptyList<String>(), rule.stumbles())
        rule.tap("By person"); rule.shot("reel-people"); rule.tap("By month")
        rule.tap("With a star"); rule.gone("Host"); rule.see("Plans for the garden"); rule.tap("With a star")
        rule.tap("Search recordings"); rule.write("A name or a note", "bench"); rule.see("Plans for the garden"); rule.gone("Host"); rule.shot("reel-search"); rule.write("A name or a note", "zzz"); rule.see("Nothing found"); rule.shot("reel-nothing")
    }

    /** Two people whose names differ only in capitals are two people. */
    @Test fun byPersonNobodyIsLost() {
        call(guest, "Guest", 2 * day, 47); call(host, "GUEST", 3 * day, 47); list(); rule.see("2 recordings"); rule.tap("By person")
        rule.holds("both with their recording") { rule.words().split(" | ").count { it.equals("Guest", true) } >= 4 }
    }

    @Test fun severalAreChosenAndDeleted() {
        fill(); list(); rule.see("Plans for the garden")
        rule.onAllNodes(hasText("Host", substring = true)).onLast().performTouchInput { longClick() }; rule.see("1 chosen"); rule.tap("Plans for the garden"); rule.see("2 chosen"); rule.shot("reel-chosen")
        val before = rows(); rule.tap("Delete"); rule.see("Delete 2 recordings?"); rule.see("There is no other copy"); rule.shot("reel-delete"); rule.tap("Delete"); rule.holds("three are left") { rows().size == 3 }
        (before - rows().toSet()).forEach { assertFalse(File(it.uri).exists()) }
    }

    @Test fun nothingLeavesTheEncryptionWithoutAWord() { val r = fill()[1]; play(r); rule.tap("More"); rule.tap("Save as ordinary file"); rule.see("everybody who has it, or this phone, can open it"); rule.shot("reel-leave"); rule.tap("Cancel"); rule.gone("Leave the encryption?") }

    /** The question where to is our own; the ordinary file is whole and can be read without the key. */
    @Test fun aRecordingIsSavedToTheDownloads() {
        org.robolectric.Robolectric.setupContentProvider(Drawer::class.java, android.provider.MediaStore.AUTHORITY); Drawer.files.clear(); Drawer.broken = false
        val r = fill()[1]; play(r); rule.tap("More"); rule.tap("Save as ordinary file"); rule.see("Leave the encryption?"); rule.tap("Go on"); rule.see("Where should it be saved?")
        assertTrue("nothing is made before the answer", Drawer.files.isEmpty()); rule.tap("In Downloads"); rule.see("Saved in Downloads")
        val (v, f) = Drawer.files.values.single(); assertEquals(r.outside(), v.getAsString(android.provider.MediaStore.MediaColumns.DISPLAY_NAME))
        assertEquals("an ordinary film or sound begins with these letters", "ftyp", f.readBytes().copyOfRange(4, 8).decodeToString())
    }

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
    /** What is asked of Android's player before it knows how long the recording is was lost: it began at the beginning, and its picture stayed black. */
    @Test fun aRecordingGoesOnWhereItWasLeft() {
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(60_000, 0) }
        try {
            val f = File(bench.cacheDir, "left.mp4").apply { writeBytes(ByteArray(4_000)) }
            val p = rule.runOnUiThread { DevicePlayback({ FileChannel.open(f.toPath()) }).apply { seek(42_000) } }
            rule.holds("it is ready") { p.ready }; rule.waitForIdle()
            assertEquals("the place", 42_000L, p.at)
            rule.runOnUiThread { p.play(); p.pause() }
            assertTrue("Android's player is there as well: ${p.at}", p.at in 42_000L..50_000L)
            rule.runOnUiThread { p.release() }
        } finally { ShadowMediaPlayer.resetStaticState() }
    }

    /** As Film.kt draws them, a name is a 22nd of the short side high and begins a third of that from the edges: the round corner cut its first letters. */
    @Test fun theCornersLeaveTheNamesInTheFilmWhole() {
        play(fill()[0]); rule.shot("reel-corner")
        val b = rule.onNode(hasContentDescription("The picture of the call")).fetchSemanticsNode().boundsInWindow; val p = BitmapFactory.decodeFile("build/shots/reel-corner.png")
        assertEquals("the whole window", rule.activity.window.decorView.width, p.width); val near = minOf(b.width, b.height) / 22 / 3
        for (x in listOf(b.left + near, b.right - near)) { val c = p.getPixel(x.toInt(), (b.bottom - near).toInt()); assertTrue("cut off at $x: ${Integer.toHexString(c)}", Color.red(c) < 60) }
    }

    @Test fun oneThatWasCutOffSaysSo() { val r = fill()[3]; play(r); rule.see("The app ended during this call"); rule.shot("reel-torn") }
    @Test fun aFileThatIsGoneSaysSo() { val r = fill()[1]; File(r.uri).delete(); rule.runOnUiThread { nav.go(Page.Recorded(r.id)) }; rule.see("no longer in its folder"); rule.shot("reel-gone"); rule.see("Take it off the list"); assertEquals(RecordingState.GONE, rows().single { it.id == r.id }.state) }

    @Test fun whoeverSwitchesItOnReadsTheCardOnce() {
        rule.runOnUiThread { nav.go(Page.Settings("recording")) }; rule.see("VOICE CALLS"); both("reel-choices"); rule.tap("Every call"); rule.shot("reel-card"); assertEquals("not before the card was read", Recorded.NEVER, e.settings.value.recordVoice)
    }

    /** The sign of a running recording, where the person who records sees it: on the call's page, over a video, at a table, on the line at the top. Without a recording there is none. */
    @Test fun theSignWhereverTheCallIsSeen() {
        val w = ReelWriter(graph.reels.make("sign").disk, Reel.newKey(), null, Meta("c1", guest.id, "Guest", startedAt = e.now()), Reel.newId())
        val taping = Taping(w, PlainCoder())
        fun call(film: Boolean) = Call("c1", guest.id, false, film, guest.id, "Guest", null, e.now(), false).also { it.seats += Seat(guest.id, "Guest", null); it.stage = Stage.ON; it.seats[0].place = Place.ON; if (film) { it.camera = true; it.seats[0].device = 1; it.seats[0].camera = true; it.seats[0].picture = "picture of Guest" } }
        fun signs() = rule.onAllNodes(hasContentDescription("Recording on this phone") or hasContentDescription("The recording rests")).fetchSemanticsNodes(false).map { it.boundsInRoot }
        var n = 0
        fun show(theme: Int, scale: Float, c: Call, content: @Composable () -> Unit) {
            val k = ++n; val acts = Acts(graph, graph.scope); graph.calls.now.value = c
            rule.runOnUiThread { rule.activity.setContent { AppTheme(theme, scale, true) { CompositionLocalProvider(LocalActs provides acts, LocalHaptics provides false) { androidx.compose.runtime.key(k) { content() } } } } }; rule.waitForIdle()
        }
        try {
            show(Theme.LIGHT, 1f, call(false)) { CallScreen(graph.calls.now.value!!, false, false, {}, {}) }; assertEquals("no recording, no sign", 0, signs().size)
            for ((name, theme, scale) in listOf(Triple("day", Theme.LIGHT, 1f), Triple("night", Theme.DARK, 1f), Triple("large", Theme.LIGHT, 1.6f))) {
                val voice = call(false); val film = call(true); graph.tape.now.value = Now("c1", taping)
                show(theme, scale, voice) { CallScreen(voice, false, false, {}, {}) }; assertEquals(name, 1, signs().size); rule.shot("sign-call-$name")
                show(theme, scale, film) { CallScreen(film, false, false, {}, {}) }; assertEquals(name, 1, signs().size); rule.shot("sign-film-$name")
                val with = signs().single(); rule.mainClock.advanceTimeBy(10_000); rule.waitForIdle(); val alone = signs().single(); rule.shot("sign-film-alone-$name")
                assertTrue("it is small and at the edge: $with $alone", listOf(with, alone).all { it.top < 200 && it.width < 120 })
                show(theme, scale, voice) { Box(Modifier.width(360.dp).height(40.dp)) { TableStrip(voice, RoomActs(route = {}, reel = taping(voice))) } }; assertEquals(name, 1, signs().size); rule.shot("sign-table-$name"); assertTrue("the time stands whole, $name", rule.uncut(":"))
                show(theme, scale, voice) { Box(Modifier.width(230.dp).height(40.dp)) { TableStrip(voice, RoomActs(route = {}, reel = taping(voice))) } }; assertEquals(name, 1, signs().size); rule.shot("sign-table-narrow-$name")
                assertTrue("the time stands whole beside the sign, $name", rule.uncut(":"))
                voice.sharing = true; rule.waitForIdle(); assertEquals(name, 1, signs().size); assertTrue("with one more button: whole or not at all, $name", rule.uncut(":") || rule.onAllNodes(hasText(":", substring = true)).fetchSemanticsNodes(false).isEmpty()); rule.shot("sign-table-sharing-$name"); voice.sharing = false; rule.waitForIdle()
                show(theme, scale, voice) { Column { CallStrip(graph) } }; assertEquals(name, 1, signs().size); rule.shot("sign-line-$name")
                voice.held = true; rule.waitForIdle(); assertEquals("on hold it says that it rests", 1, rule.onAllNodes(hasContentDescription("The recording rests")).fetchSemanticsNodes(false).size); rule.shot("sign-held-$name")
            }
        } finally { graph.tape.now.value = null; graph.calls.now.value = null }
    }

    @Test fun whomToRecordOnTheirOwnPage() {
        rule.runOnUiThread { nav.go(Page.Info(guest.id)) }; rule.see("Guest"); rule.onAllNodes(hasText("Record calls")).onLast().performScrollTo(); rule.shot("reel-person"); rule.tap("Record calls"); rule.see("VOICE CALLS"); rule.shot("reel-person-choice")
        rule.onAllNodes(hasText("Never") and hasClickAction()).onFirst().performScrollTo().performClick(); rule.holds("only the voice calls with this person") { e.settings.value.let { it.recordVoiceOf[guest.id] == false && guest.id !in it.recordVideoOf && host.id !in it.recordVoiceOf } }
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
