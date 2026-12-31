package app.relay

import android.content.ComponentName
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.relay.calls.Call
import app.relay.calls.CallActivity
import app.relay.calls.CallScreen
import app.relay.calls.Effort
import app.relay.calls.FEWER
import app.relay.calls.LocalFilm
import app.relay.calls.ON_WIFI
import app.relay.calls.VOICES_ONLY
import app.relay.calls.unseenWords
import app.relay.calls.Place
import app.relay.calls.QUICK
import app.relay.calls.Seat
import app.relay.calls.Stage
import app.relay.calls.floats
import app.relay.calls.stays
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.Acts
import app.relay.ui.AppTheme
import app.relay.ui.LocalActs
import app.relay.ui.LocalHaptics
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

/** One speaks and the other cannot: what is written during a call, and who is seen to be speaking. */
@RunWith(RobolectricTestRunner::class)
class CallWordsTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val bench get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = bench.phone.e
    private val me get() = e.me.value!!.id
    private lateinit var relay: Relay
    private lateinit var b: Phone

    @Before fun setUp() {
        relay = Relay()
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
        b = rule.work { relay.join("Contact", "contact_one") }
        rule.work { befriend(bench.phone, b) }
        rule.see("Chats")
    }
    @After fun tearDown() { bench.graph.calls.now.value = null; b.close(); bench.phone.close(); relay.close() }

    private fun call(video: Boolean = true, group: Boolean = false, more: Int = 0) = Call("c1", b.id, group, false, b.id, if (group) "Weekend circle" else "Contact", null, e.now(), video).also { c ->
        c.seats += Seat(b.id, "Contact", null)
        repeat(more) { c.seats += Seat("guest$it", if (it == 0) "Guest" else "Host", null) }
        c.stage = Stage.ON
        c.seats.forEach { it.device = 1; it.place = Place.ON; if (video) { it.camera = true; it.picture = "picture of ${it.name}" } }
        if (video) c.camera = true
        bench.graph.calls.now.value = c
    }

    private var shows = 0
    /** Drawn people in the place of the live pictures. */
    private val film: @Composable (Any?, Boolean, Modifier) -> Unit = { who, _, m -> Canvas(m) {
        val k = (who.hashCode() and 7) / 7f
        drawRect(Brush.linearGradient(listOf(Color(0xFF3B4A50 + (k * 0x20).toLong()), Color(0xFF9A7F62)), Offset.Zero, Offset(size.width, size.height)))
        val r = size.minDimension * 0.22f
        drawCircle(Color(0xFF7A4F3A), r, Offset(size.width / 2, size.height * 0.40f)); drawCircle(Color(0xFF26343B), r * 2.1f, Offset(size.width / 2, size.height * 0.40f + r * 3.05f))
    } }
    private fun show(c: Call, theme: Int = Theme.LIGHT, scale: Float = 1f, still: Boolean = true, small: Boolean = false) {
        val n = ++shows
        val acts = Acts(bench.graph, bench.graph.scope)
        rule.runOnUiThread { rule.activity.setContent { AppTheme(theme, scale, still) { CompositionLocalProvider(LocalActs provides acts, LocalHaptics provides false, LocalFilm provides film) { androidx.compose.runtime.key(n) {
            if (small) Box(Modifier.size(180.dp, 320.dp)) { CallScreen(c, true, false, {}, {}) } else CallScreen(c, false, false, {}, {})
        } } } } }
        rule.waitForIdle()
        if (!small) rule.waitUntil(10_000) { rule.waitForIdle(); c.from >= 0 }
    }
    private fun says(text: String) = rule.work { b.e.chats.send(me, text).also { g -> until("it arrives") { e.dao.message(g) != null } } }
    private fun speak(v: app.relay.calls.Voice, times: Int = 60) = rule.runOnUiThread { repeat(times) { i -> v.add(0.45f + 0.5f * kotlin.math.abs(kotlin.math.sin(i * 0.55f) * kotlin.math.cos(i * 0.13f))) } }
    private fun shown(tag: String) = rule.onAllNodes(hasTestTag(tag), true).fetchSemanticsNodes(false).isNotEmpty()

    /** The owner's case: they speak, I cannot; I write, they answer with their voice or in writing. All of it is in the chat afterwards. */
    @Test fun oneSpeaksAndTheOtherWrites() {
        val c = call()
        show(c)
        rule.tap("Write to Contact"); rule.see("Back to the buttons")
        rule.shot("words-write")
        rule.tap(QUICK[0])
        rule.work { until("they have it") { b.text(me).any { it.body == QUICK[0] } } }
        rule.write("Message", "The train is loud"); rule.tap("Send")
        rule.work { until("they have it too") { b.text(me).any { it.body == "The train is loud" } } }
        val g = says("Then I will talk and you write")
        rule.see("Then I will talk and you write"); rule.see("The train is loud")
        rule.shot("words-both")
        rule.work { until("seen on the page, so it is read") { b.e.dao.message(g)?.state == app.relay.core.SendState.READ } }
        rule.tap("Back to the buttons"); rule.see("End")
        assertEquals("the call went on", Stage.ON, c.stage)
        assertEquals(3, e.let { rule.work { bench.phone.text(b.id).size } })
    }

    /** Without this word Android pushes the page up for the keyboard while the page makes room for it too: an empty strip as high as half the keyboard. */
    @Test fun everyPageMakesRoomForTheKeyboardItself() {
        for (page in listOf(MainActivity::class.java, CallActivity::class.java)) {
            val mode = bench.packageManager.getActivityInfo(ComponentName(bench, page), 0).softInputMode
            assertEquals(page.simpleName, WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE, mode and WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST)
        }
    }

    @Test fun whatComesStandsAsLongAsItTakesToReadAndGoes() {
        val c = call(); show(c)
        val t = "Can you hear me? I will come a little later."
        says(t); rule.see(t); rule.shot("words-come")
        rule.mainClock.advanceTimeBy(stays(t) - 2_500); rule.waitForIdle(); assertTrue("too soon: ${rule.words()}", t in rule.words())
        rule.mainClock.advanceTimeBy(4_000); rule.waitForIdle(); rule.gone(t)
        // it is still there for whoever wants to answer; the buttons have stepped aside meanwhile
        rule.onAllNodes(isRoot()).onFirst().performTouchInput { click(center) }
        rule.tap("Write to Contact"); rule.see(t)
        assertTrue(stays("Yes") >= 6_000 && stays("a".repeat(5_000)) <= 25_000)
    }

    /** The owner's case: a photo came during the call and was seen in the chat. Back on the page of the call it came up as new, and so did what was sent from the chat. */
    @Test fun whatWasSeenInTheChatIsNotNewOnTheCallPage() {
        fun leave() { rule.runOnUiThread { rule.activity.setContent { } }; rule.waitForIdle() }
        val c = call(); show(c); leave()
        rule.work {
            val g = b.e.chats.send(me, "", listOf(b.e.media.prepare(app.relay.core.FileKind.IMAGE, "image/jpeg") { it.write(ByteArray(4_000) { i -> (i * 7).toByte() }) }))
            until("the photo arrives") { e.dao.message(g) != null }; e.chats.read(b.id); e.chats.send(b.id, "Lovely colours")
        }
        show(c); rule.mainClock.advanceTimeBy(800); rule.waitForIdle()
        for (x in listOf("Photo", "Lovely colours")) assertTrue("$x is no news: ${rule.words()}", rule.onAllNodes(androidx.compose.ui.test.hasText(x)).fetchSemanticsNodes(false).isEmpty())
        rule.shot("words-seen-in-chat")
        // The owner's evening: the own photo went long before, the others saw it while theirs came. Looked at, answered, reacted to: the own one came up with its "seen".
        leave()
        rule.work {
            fun photo(p: Phone) = p.e.media
            val own = e.chats.send(b.id, "", listOf(photo(bench.phone).prepare(app.relay.core.FileKind.IMAGE, "image/jpeg") { it.write(ByteArray(4_000) { i -> (i * 5).toByte() }) }))
            until("they have it") { b.e.dao.message(own) != null }
            val theirs = (1..2).map { n -> b.e.chats.send(me, "", listOf(photo(b).prepare(app.relay.core.FileKind.IMAGE, "image/jpeg") { it.write(ByteArray(4_000) { i -> (i * (n + 10)).toByte() }) })) }
            b.e.chats.read(me); until("theirs are here, and mine is seen") { theirs.all { e.dao.message(it) != null } && e.dao.message(own)?.state == app.relay.core.SendState.READ }
            e.chats.read(b.id); e.chats.send(b.id, "So bright")
        }
        show(c); rule.mainClock.advanceTimeBy(800); rule.waitForIdle()
        for (x in listOf("Photo", "So bright")) assertTrue("$x is no news: ${rule.words()}", rule.onAllNodes(androidx.compose.ui.test.hasText(x)).fetchSemanticsNodes(false).isEmpty())
        // What came while the page was away and nobody has seen does come up.
        leave(); says("Are you still there?"); show(c); rule.see("Are you still there?")
        rule.tap("Write to Contact"); rule.see("Lovely colours") // all of it still stands in the exchange
    }

    /** Seen on two phones: the picture of this one rested on a weak line, and the words about it stood on buttons that had stepped aside. */
    @Test fun somethingNewAboutTheCallBringsTheButtonsBack() {
        val c = call(); show(c)
        rule.see("End"); rule.mainClock.advanceTimeBy(6_000); rule.waitForIdle(); rule.gone("End")
        val said = "Weak connection. Contact hears you, but your picture is paused."
        rule.runOnUiThread { c.note = said }
        rule.see(said); rule.see("End")
        rule.mainClock.advanceTimeBy(6_000); rule.waitForIdle(); assertTrue("long enough to read: ${rule.words()}", said in rule.words())
        rule.mainClock.advanceTimeBy(4_000); rule.waitForIdle(); rule.gone(said); rule.gone("End")
        rule.runOnUiThread { c.note = "" }; rule.mainClock.advanceTimeBy(500); rule.waitForIdle(); rule.gone("End")
    }

    /** One's own small picture, pulled down to the buttons, would stand where the words are. */
    @Test fun onesOwnPictureLeavesTheRoomToTheWords() {
        val c = call(); show(c)
        fun own() = rule.onAllNodes(hasContentDescription("Your own video")).onFirst()
        fun at() = own().fetchSemanticsNode().boundsInRoot
        val start = at()
        own().performTouchInput { down(center); repeat(20) { moveBy(Offset(-150f, 150f)) }; up() }; rule.waitForIdle()
        val low = at(); assertTrue("pulled down: $low", low.top > start.bottom && low.left < start.left)
        rule.tap("Write to Contact"); rule.see("Back to the buttons"); rule.keyboard(300); rule.shot("words-own-picture")
        assertEquals("at the top while one writes", start.top, at().top, 1f)
        rule.keyboard(0); rule.tap("Back to the buttons"); rule.see("End")
        assertEquals("and back at its corner", low, at())
    }

    @Test fun aTouchOnTheWordsLeadsToTheAnswer() {
        val c = call(); show(c)
        says("Tea or coffee?"); rule.tap("Tea or coffee?"); rule.see("Back to the buttons")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.see("End")
        assertFalse("Back closed the line, not the call page", c.writing)
    }

    @Test fun wordsBegunWaitInTheChatWhenTheCallEnds() {
        val c = call(); show(c)
        rule.work { e.chats.change(b.id) { it.copy(draft = "From before") } }
        rule.tap("Write to Contact"); rule.write("Message", "I will be there at")
        show(c); assertEquals("turned round, they are still there", "I will be there at", c.draft); rule.see("I will be there at")
        rule.runOnUiThread { bench.graph.calls.hangUp() }
        rule.work { until("they wait in the chat") { e.dao.chat(b.id)?.draft == "From before\nI will be there at" } }
        rule.see("What you wrote waits in the chat.")
    }

    @Test fun nothingWrittenIsShownOverALockedPhone() {
        val c = call().also { it.shut = true }
        show(c)
        val g = says("The code is 2580"); rule.see("Something was written to you"); rule.see("Unlock")
        assertFalse("${rule.words()}", "2580" in rule.words())
        rule.shot("words-locked")
        rule.tap("Write to Contact"); assertFalse("also not in the whole exchange", "2580" in rule.words())
        rule.tap("Yes"); rule.work { until("an answer is possible") { b.text(me).any { it.body == "Yes" } } }
        assertTrue("it is not said to be read", rule.work { b.e.dao.message(g)!!.state } != app.relay.core.SendState.READ)
        rule.runOnUiThread { c.shut = false }
        rule.see("The code is 2580")
    }

    @Test fun aHiddenChatAndTheAppsOwnLockKeepTheWords() {
        rule.work { bench.graph.code.set("2580"); e.chats.change(b.id) { it.copy(locked = true) } }
        val c = call(); show(c)
        says("Only for you"); rule.see("Something was written to you"); rule.see("Open the chat")
        assertFalse("Only for you" in rule.words())
        rule.work { e.chats.change(b.id) { it.copy(locked = false) } }; rule.see("Only for you")
        rule.runOnUiThread { bench.graph.lock.shown.value = true }; rule.gone("Only for you")
        rule.runOnUiThread { bench.graph.lock.shown.value = false }
    }

    @Test fun whatWaitedUnreadBeforeTheCallIsNotSaidToBeRead() {
        val before = says("Before the call")
        val c = call(); show(c)
        val g = says("During the call"); rule.see("During the call")
        assertFalse("only what belongs to the call", "Before the call" in rule.words())
        rule.mainClock.advanceTimeBy(2_000); rule.waitForIdle()
        rule.work { kotlinx.coroutines.delay(1_500) }
        assertTrue(rule.work { listOf(before, g).none { b.e.dao.message(it)!!.state == app.relay.core.SendState.READ } })
    }

    @Test fun whoWasAddedDoesNotGetTheWordsAndThatIsSaid() {
        val c = call(more = 1); show(c)
        rule.tap("Write to Contact"); rule.see("Only Contact reads this. The others in the call do not.")
        rule.shot("words-added")
    }

    @Test fun whoCannotWriteIsNotOfferedIt() {
        rule.work { e.tx { put(contact(b.id)!!.copy(bond = app.relay.core.Bond.STRANGER)) } } // whoever is blocked is out of the call altogether
        val c = call(); show(c); rule.see("End"); rule.gone("Write to Contact")
        assertFalse("Write" in rule.words().split(" | "))
    }

    @Test fun theSpeakerIsSeen() {
        android.provider.Settings.Global.putFloat(bench.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) // with movement, as on most phones
        for ((name, theme) in listOf("light" to Theme.LIGHT, "dark" to Theme.DARK)) {
            val c = call(); show(c, theme, still = false)
            assertFalse("nobody speaks", shown("call-voice"))
            speak(c.seats[0].voice); rule.mainClock.advanceTimeBy(400); assertTrue(shown("call-voice")); rule.see("Contact is speaking"); rule.shot("voice-one-$name")
            says("Yes, I hear you well"); rule.see("Yes, I hear you well"); speak(c.voice); rule.mainClock.advanceTimeBy(300); assertTrue(shown("own-voice")); rule.shot("voice-one-words-$name")
            rule.runOnUiThread { c.seats[0].voice.rest() }; rule.mainClock.advanceTimeBy(1_000); rule.waitForIdle(); assertFalse("silent again", shown("call-voice"))

            val g = call(group = false, more = 2); show(g, theme, still = false)
            speak(g.seats[1].voice); rule.mainClock.advanceTimeBy(400); assertTrue(shown("voice-guest0")); assertFalse(shown("voice-${b.id}")); rule.see("Guest is speaking"); rule.shot("voice-group-$name")

            val v = call(video = false); show(v, theme, still = false)
            speak(v.seats[0].voice); rule.mainClock.advanceTimeBy(400); rule.shot("voice-only-$name")
            val m = call(video = false, more = 2); show(m, theme, still = false)
            speak(m.seats[2].voice); rule.mainClock.advanceTimeBy(400); rule.shot("voice-only-group-$name")
        }
    }

    /** Without a picture of somebody the small window would lie over the field of a chat, only to say what the line at the top says. */
    @Test fun onlyAPictureOfSomebodyFloatsOverOtherPages() {
        val c = call(); assertTrue(floats(c))
        c.seats[0].picture = null; assertFalse("the camera is on, but nothing is there yet", floats(c))
        c.seats[0].picture = "picture of Contact"; c.seats[0].camera = false; assertFalse("their camera is off", floats(c))
        c.seats[0].camera = true; c.stage = Stage.OVER; assertFalse("the call is over", floats(c))
        assertFalse("a voice call", floats(call(video = false)))
    }

    /** They have no camera on: the page is theirs, and one's own picture is the small one, not a whole page with their sign on one's face. */
    @Test fun whoHasNoCameraOnIsStillWhoIsCalled() {
        for ((name, theme) in listOf("light" to Theme.LIGHT, "dark" to Theme.DARK)) {
            val c = call().also { it.seats[0].camera = false }; show(c, theme); rule.see("Camera off"); rule.shot("call-own-only-$name")
            val own = rule.onAllNodes(hasContentDescription("Your own video")).onFirst().fetchSemanticsNode().size
            assertTrue("one's own picture is small: $own", own.width < rule.activity.window.decorView.width / 2)
            rule.runOnUiThread { c.seats[0].camera = true }; rule.see("Video of Contact"); rule.gone("Camera off")
        }
    }

    /** They have no camera on and I write: the panel with the keyboard lay over the lower half of their face. */
    private fun faceIsWhole(name: String, high: Int, scale: Float = 1f) {
        val c = call().also { it.seats[0].camera = false }; show(c, scale = scale)
        fun face() = rule.onNode(hasTestTag("film-face"), true).fetchSemanticsNode()
        fun whole(below: String) {
            rule.waitForIdle(); rule.mainClock.advanceTimeBy(800); rule.waitForIdle()
            val f = face(); val b = f.boundsInRoot; val panel = rule.onAllNodes(hasContentDescription(below) or androidx.compose.ui.test.hasText(below)).onFirst().fetchSemanticsNode().boundsInRoot.top
            assertTrue("$name: the face at $b stands above the panel at $panel", b.bottom < panel && b.height >= f.size.height - 1)
            assertTrue("$name: below the name", b.top >= box("Contact").bottom)
            val own = rule.onAllNodes(hasContentDescription("Your own video")).onFirst().fetchSemanticsNode().boundsInRoot
            assertFalse("$name: the face at $b touches one's own picture at $own", b.overlaps(own))
        }
        whole("Mute"); rule.shot("face-$name")
        rule.tap("Write to Contact"); rule.see("Back to the buttons"); rule.keyboard(high); whole("Back to the buttons"); rule.shot("face-$name-write")
        rule.keyboard(0); rule.tap("Back to the buttons"); rule.see("End"); whole("Mute")
    }
    @Test fun theirFaceIsWholeWhileOneWrites() = faceIsWhole("phone", 300)
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun theirFaceIsWholeOnTheSmallestPhone() = faceIsWhole("small", 230)
    @Config(qualifiers = "w840dp-h1000dp-xhdpi") @Test fun theirFaceIsWholeOnATablet() = faceIsWhole("tablet", 340)

    private fun box(t: String) = rule.onAllNodes(androidx.compose.ui.test.hasTextExactly(t), useUnmergedTree = true).onFirst().fetchSemanticsNode().boundsInRoot

    /** Four people: who is in the lower two pictures was written under the buttons. */
    @Test fun theLowestNamesStandAboveTheButtons() {
        val c = call(more = 2); show(c); rule.see("Host"); rule.shot("call-four")
        val buttons = box("Write to Contact").top
        for (n in listOf("Host", "You")) assertTrue("$n at ${box(n)} is above the buttons at $buttons", box(n).bottom < buttons)
        assertTrue("and stays in its own picture", box("Host").top > box("Guest").bottom)
    }

    @Test fun ownPictureHangsBelowTheNameWithLargeText() {
        val c = call(); show(c, scale = 2f); rule.shot("call-own-large")
        val own = rule.onAllNodes(hasContentDescription("Your own video")).onFirst().fetchSemanticsNode().boundsInRoot
        assertTrue("the picture at $own, the time at ${box("00:00")}", own.top > box("00:00").bottom)
    }

    @Test fun theEndOfACallIsSeen() {
        for ((name, theme) in listOf("light" to Theme.LIGHT, "dark" to Theme.DARK)) {
            val c = call(video = false).also { it.from = 0; it.stage = Stage.OVER; it.note = "No answer" }; show(c, theme); rule.see("No answer"); rule.see("Call again"); rule.see("Close"); rule.shot("call-over-$name")
            assertTrue("the cord has let go", shown("call-ends"))
        }
    }

    @Test fun theSmallWindowShowsWhoSpeaks() {
        val c = call(more = 2); show(c, small = true)
        speak(c.seats[2].voice); rule.waitForIdle(); rule.shot("voice-small")
    }

    private fun fits(name: String, scale: Float = 1f) {
        val c = call(); show(c, scale = scale)
        val t = "Shall we take the longer way along the river, or are you already on the train? I can wait at the corner."
        says(t); rule.see(t)
        speak(c.seats[0].voice, 20); rule.shot("words-$name")
        rule.tap("Write to Contact"); rule.see("Send"); rule.shot("words-$name-write")
        rule.tap("Back to the buttons"); rule.see("End")
    }
    /** A picture that rests is said on both sides, in one line that is whole, and the call page keeps its buttons. */
    private fun paused(name: String, scale: Float = 1f) {
        for ((look, theme) in listOf("light" to Theme.LIGHT, "dark" to Theme.DARK)) {
            // their line is weak: my camera goes on, their face stands where their picture was
            val c = call().also { it.seats[0].camera = false; it.seats[0].rests = true }
            show(c, theme, scale); rule.see("Weak connection, picture paused"); rule.shot("paused-theirs-$name-$look"); good("$name $look theirs")
            // my line is weak
            val d = call().also { it.seats[0].unsent = true; it.note = unseenWords(it) }
            show(d, theme, scale); val said = rule.see("Weak connection. Contact hears you, but your picture is paused.").fetchSemanticsNode().boundsInRoot.top; rule.see("End")
            clear("own-small", said, name)
            assertTrue("my own picture says it too", shown("own-paused")); rule.shot("paused-mine-$name-$look"); good("$name $look mine")
            // both on mobile data: no camera at all
            val w = call().also { it.camera = false; it.offWifi = true; it.note = ON_WIFI; it.seats[0].camera = false }
            show(w, theme, scale); rule.see(ON_WIFI); rule.see("End"); rule.shot("paused-wifi-$name-$look"); good("$name $look Wi-Fi")
            // only the small relay is left: voices, and why
            val v = call().also { it.camera = false; it.seats[0].voices = true; it.note = VOICES_ONLY; it.seats[0].camera = false }
            show(v, theme, scale); rule.see(VOICES_ONLY); rule.see("End"); rule.shot("paused-voices-$name-$look"); good("$name $look voices")
            val g = call(group = true, more = 2).also { it.seats[1].camera = false; it.seats[1].rests = true; it.seats[2].unsent = true; it.note = unseenWords(it) }
            show(g, theme, scale); val note = rule.see("Weak connection. Host hears you, but your picture is paused.").fetchSemanticsNode().boundsInRoot.top; rule.shot("paused-group-$name-$look"); good("$name $look group")
            for (who in listOf("Host", "You")) rule.onAllNodes(hasText(who), true).fetchSemanticsNodes().let { all -> assertTrue("$who stands whole above the buttons, $name: ${all.map { it.boundsInRoot }}, the notice at $note", all.isNotEmpty() && all.all { it.boundsInRoot.bottom <= note - 20 }) }
            clear("face-guest0", note, name)
        }
    }
    /** A call of many: [n] others, all of them with today's app. */
    private fun many(n: Int, video: Boolean) = Call("c2", b.id, true, false, b.id, "Weekend circle", null, e.now(), video).also { c ->
        repeat(n) { i -> c.seats += Seat("player$i", "Player$i", null).also { it.device = 1; it.place = Place.ON; it.can = 1; it.muted = i % 5 == 4; if (video && i != 1) { it.camera = true; it.picture = "picture of ${it.name}" } } }
        c.stage = Stage.ON; c.camera = video
        bench.graph.calls.now.value = c
    }
    /** What has the one tag does not touch what has the other, where both are there. */
    private fun aside(what: String, one: String, two: String) {
        val a = rule.onAllNodes(hasTestTag(one), true).fetchSemanticsNodes(false).map { it.boundsInRoot }; val b = rule.onAllNodes(hasTestTag(two), true).fetchSemanticsNodes(false).map { it.boundsInRoot }
        for (x in a) for (y in b) assertFalse("$what: $x and $y", x.overlaps(y))
    }

    /** A phone that does not keep up shows four pictures at a time: the others have their face and their name instead of a picture that stands still. */
    @Test fun whosePictureRestsHereHasAFace() {
        for ((look, theme) in listOf("light" to Theme.LIGHT, "dark" to Theme.DARK)) {
            val c = many(7, true).also { it.note = FEWER; var t = 0L; while (it.effort.step < Effort.FEW) { t += 2_000; it.effort.look(t, 6, 6, false) } }
            show(c, theme); rule.see(FEWER)
            rule.waitUntil(10_000) { c.seats.count { it.shown } == 4 }; rule.waitForIdle()
            assertEquals("two rest here, and one has no camera on", 3, c.seats.count { !it.shown })
            for (s in c.seats) assertEquals("a face for ${s.name}", !s.shown, rule.onAllNodes(hasTestTag("face-${s.who}"), true).fetchSemanticsNodes(false).isNotEmpty())
            for (who in (0 until 7).map { "Player$it" } + "You") assertTrue("$who is there", shownText(who))
            rule.shot("many-8-fewer-$look"); good("fewer $look")
        }
    }
    /** Up to 32 voices: a few names, whoever speaks among them, and all of them one touch away. Up to eight pictures: every part whole between the name and the buttons. */
    private fun crowd(name: String, scale: Float = 1f) {
        for ((look, theme) in listOf("light" to Theme.LIGHT, "dark" to Theme.DARK)) {
            val v = many(31, false).also { it.seats[30].place = Place.RINGING }
            show(v, theme, scale); rule.see("End")
            assertFalse("not everybody has room", shownText("Player25"))
            speak(v.seats[25].voice, 20); rule.mainClock.advanceTimeBy(400); rule.waitForIdle()
            assertTrue("whoever speaks stands in front: ${rule.words()}", rule.words().contains("Player25")); rule.shot("many-voices-$name-$look"); good("$name $look voices")
            val knob = rule.onAllNodes(hasText(" more", true) and hasClickAction()).onFirst()
            val low = knob.fetchSemanticsNode().boundsInRoot.bottom; val end = rule.see("End").fetchSemanticsNode().boundsInRoot.top
            assertTrue("$name: the names end at $low, the buttons begin at $end", low < end)
            aside("$name: the face stands on the names", "people", "call-face")
            knob.performClick(); rule.see("In the call"); rule.see("31 in this call, you included. Up to 32 can talk."); rule.shot("many-all-$name-$look"); good("$name $look everybody")
            for (n in listOf(5, 8)) {
                val p = many(n - 1, true).also { it.note = "Somebody joined." }
                show(p, theme, scale); val note = rule.see("Somebody joined.").fetchSemanticsNode().boundsInRoot.top
                rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
                for (who in (0 until n - 1).map { "Player$it" } + "You") rule.onAllNodes(hasText(who), true).fetchSemanticsNodes(false).map { it.boundsInRoot }.let { all -> assertTrue("$n people, $name: $who stands whole above the buttons: $all, the notice at $note", all.isNotEmpty() && all.all { it.height > 0 && it.bottom <= note }) }
                aside("$n people, $name: a face stands on a name", "name-player1", "face-player1")
                if (n == 8) assertTrue("$name: a muted person's name is whole", rule.uncut("Player4"))
                rule.shot("many-$n-$name-$look"); good("$name $look $n pictures")
                rule.runOnUiThread { p.note = "" }; rule.mainClock.advanceTimeBy(9_000); rule.waitForIdle(); rule.gone("End")
                for (who in (0 until n - 1).map { "Player$it" } + "You") assertTrue("$who is there without the buttons", shownText(who))
                rule.shot("many-$n-bare-$name-$look")
            }
        }
    }
    private fun shownText(text: String) = rule.onAllNodes(hasText(text), true).fetchSemanticsNodes(false).isNotEmpty()

    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun manyPeopleHaveRoom() = crowd("phone")
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun manyPeopleHaveRoomOnTheNarrowestPhone() = crowd("narrow")
    @Config(qualifiers = "w892dp-h412dp-xhdpi") @Test fun manyPeopleHaveRoomLyingDown() = crowd("flat")
    @Config(qualifiers = "w360dp-h780dp-xhdpi") @Test fun manyPeopleHaveRoomInLargeText() = crowd("large", 1.6f)
    @Config(qualifiers = "w840dp-h1000dp-xhdpi") @Test fun manyPeopleHaveRoomOnATablet() = crowd("tablet")

    /** The page says how large each picture is, and that none is seen while it is covered. */
    @Test fun thePageSaysWhatItShows() {
        val c = many(3, true); val out = java.util.concurrent.CopyOnWriteArrayList<String>()
        (bench.graph as BenchGraph).outside.post = { to, x -> if (x.what == "seen") out += to.single() + " " + x.sdp }
        show(c)
        rule.waitUntil(10_000) { rule.waitForIdle(); out.size >= 2 }
        assertEquals("one films nothing", setOf("player0", "player2"), out.map { it.substringBefore(' ') }.toSet())
        assertTrue("$out", out.all { it.substringAfter(' ').toInt() in 120..1_920 })
        val n = out.size
        rule.mainClock.advanceTimeBy(6_000); rule.waitForIdle()
        assertEquals("the buttons step aside, and nothing is said again", n, out.size)
    }

    /** What carries this [tag] is there, and ends above the panel whose first words stand at [note]. */
    private fun clear(tag: String, note: Float, name: String) = rule.onAllNodes(hasTestTag(tag), true).fetchSemanticsNodes(false).map { it.boundsInRoot }.let { all -> assertTrue("$tag stands whole above the buttons, $name: $all, the notice at $note", all.isNotEmpty() && all.all { it.bottom <= note - 20 }) }
    private fun good(at: String) = assertEquals(at, emptyList<String>(), rule.stumbles())

    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun aPausedPictureIsSaid() = paused("phone")
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun aPausedPictureIsSaidOnTheNarrowestPhone() = paused("narrow")
    @Config(qualifiers = "w892dp-h412dp-xhdpi") @Test fun aPausedPictureIsSaidLyingDown() = paused("flat")
    @Config(qualifiers = "w360dp-h780dp-xhdpi") @Test fun aPausedPictureIsSaidInLargeText() = paused("large", 1.6f)
    @Config(qualifiers = "w840dp-h1000dp-xhdpi") @Test fun aPausedPictureIsSaidOnATablet() = paused("tablet")

    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun onTheNarrowestPhone() = fits("narrow")
    @Config(qualifiers = "w892dp-h412dp-xhdpi") @Test fun lyingDown() = fits("flat")
    @Config(qualifiers = "w360dp-h780dp-xhdpi") @Test fun withLargeText() = fits("large", 1.6f)
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun withDoubleText() = fits("double", 2f)
    @Config(qualifiers = "w840dp-h1000dp-xhdpi") @Test fun onATablet() = fits("tablet")
}
