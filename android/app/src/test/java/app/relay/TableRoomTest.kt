package app.relay

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import app.relay.calls.Call
import app.relay.calls.CallRoom
import app.relay.calls.LocalFilm
import app.relay.calls.Me
import app.relay.calls.Place
import app.relay.calls.Rates
import app.relay.calls.RoomActs
import app.relay.calls.Stage
import app.relay.calls.TableAsk
import app.relay.calls.fitted
import app.relay.calls.openAsk
import app.relay.calls.rates
import app.relay.calls.wantOf
import app.relay.core.Theme
import app.relay.games.CallRoomUi
import app.relay.games.ClockNow
import app.relay.games.Beadfall
import app.relay.games.Homeward
import app.relay.games.Hushword
import app.relay.games.LocalCallRoom
import app.relay.games.LocalCallStrip
import app.relay.games.LocalRoomCards
import app.relay.games.LocalTurnClock
import app.relay.games.Lobby
import app.relay.games.SeatChip
import app.relay.games.Rosewood
import app.relay.games.Shades
import app.relay.games.TableWithRoom
import app.relay.games.TurnNews
import app.relay.games.absentWords
import app.relay.games.roomCardsOf
import app.relay.games.rose
import app.relay.ui.AppTheme
import app.relay.ui.LocalHaptics
import app.relay.ui.TopBar
import app.relay.ui.Ui
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import app.relay.calls.Seat as CallSeat
import app.relay.core.Room as Table

/**
 * In a call the table is a room with both people in it: large pictures above the board (beside it on a wide screen), from
 * the lobby to the finale, whose turn told by the thread round the picture, every state of the call in the same place.
 * Pictures of the real page parts in build/shots/faces; the live pictures are drawn stand-ins of two people.
 */
@RunWith(RobolectricTestRunner::class)
class TableRoomTest {
    @get:Rule val rule = createComposeRule()

    private val fx = BoardLooksTest()
    private val names = listOf("You", "Contact", "Guest", "Computer 4")

    // ---- the plumbing

    @Test fun theOthersSendNoMoreThanTheTableShows() {
        assertEquals("the call page asks for everything", 0, wantOf(""))
        assertEquals("an older app's small", 480, wantOf("yes"))
        assertEquals(360, wantOf("360"))
        val full = rates(1, false)
        assertEquals("nothing measured: as it comes", full.scale, fitted(full, 0, 720).scale, 0.0)
        val small = fitted(full, 360, 720)
        assertEquals("a picture 360 pixels long from a 720 camera: half", 2.0, small.scale, 0.01)
        assertTrue("fewer bits for the smaller picture", small.video < full.video / 3)
        assertEquals("the voice is never touched", full.sound, small.sound)
        assertEquals("large pictures get all of it", full.video, fitted(full, 1400, 720).video)
        val saving = rates(1, true)
        assertTrue("less data never gets more", fitted(saving, 600, 360).video <= saving.video)
    }

    @Test fun anAskIsAnsweredOnceThisPhoneSits() {
        val c = Call("c", "chat", false, false, "a1", "Contact", null, 0, true)
        c.table = TableAsk("t1", "s", "ludo", "Contact", false, false)
        assertEquals("t1", openAsk(c)?.room)
        c.sat = "t1"
        assertNull("sat down: the call page no longer asks", openAsk(c))
        c.table = TableAsk("t2", "s", "beads", "Contact", false, false)
        assertEquals("a new table is a new ask", "t2", openAsk(c)?.room)
    }

    @Test fun inACallNobodyIsCalledBack() {
        assertEquals("Contact is in the call, not at the table yet.", absentWords("Contact", true, true))
        assertEquals("Contact is not at the table.", absentWords("Contact", true, false))
        assertEquals("Contact has no connection.", absentWords("Contact", false, true))
    }

    @Test fun theRoomKnowsScoresTurnsAndTheWinner() {
        val start = fx.homeward().toMap().getValue("ludo-start").let { it.copy(status = "lobby") }.human()
        val lobby = roomCardsOf(start, names, emptyList(), false)
        assertEquals(listOf("Host", "Guest"), lobby.map { it.note })
        val won = fx.homeward().toMap().getValue("ludo-won").human()
        val cards = roomCardsOf(won, names, listOf(SeatChip(0, "You", "4 home", false), SeatChip(1, "Contact", "2 home", false)), false)
        assertEquals(listOf(true, false), cards.map { it.won })
        assertFalse("not before the board has played the last move", roomCardsOf(won, names, listOf(SeatChip(0, "You", "", false)), true).any { it.won })
    }

    // ---- the room on screen

    private fun Table.human() = copy(seats = seats.orEmpty().mapIndexed { i, s -> s.copy(account = "a$i", bot = i > 1, online = true) })

    private var shown by mutableStateOf<Table?>(null)
    private var dark by mutableStateOf(false)
    private var call by mutableStateOf(newCall(true))
    private var clock by mutableStateOf<ClockNow?>(null)
    private val grown = mutableStateOf<String?>(null)
    private var films = 0
    private var acts = RoomActs()

    /** [people] in the call, this person among them. */
    private fun newCall(video: Boolean, contactCamera: Boolean = video, myCamera: Boolean = video, people: Int = 2) =
        Call("c", "chat", false, true, "a0", "Contact", null, 0, video).apply {
            stage = Stage.ON; camera = myCamera
            seats += CallSeat("a1", "Contact", null).apply { device = 1; place = Place.ON; camera = contactCamera; picture = if (contactCamera) "a1" else null; level = 0.5f }
            for (i in 2 until people) seats += CallSeat("a$i", names[i], null).apply { device = 1; place = Place.ON; camera = true; picture = "a$i" }
        }

    // Stand-ins for the two live pictures: a head and shoulders of their own colours, easy to tell apart at arm's length.
    private val fakeFilm: @Composable (Any?, Boolean, Modifier) -> Unit = { who, _, m ->
        remember(who) { films++; 0 }
        val one = who == "a1"
        Canvas(m) {
            val w = size.width; val h = size.height
            drawRect(Brush.verticalGradient(if (one) listOf(Color(0xFF3E5C6E), Color(0xFF243641)) else listOf(Color(0xFF8C6A4F), Color(0xFF4E3A2C))))
            val r = minOf(w, h) * 0.22f
            val cx = w / 2; val cy = h * 0.46f
            drawOval(if (one) Color(0xFF2E4A8C) else Color(0xFF7A3B2E), Offset(cx - r * 2.1f, cy + r * 1.05f), Size(r * 4.2f, r * 3f))
            drawCircle(if (one) Color(0xFFE0B38F) else Color(0xFFC08A62), r, Offset(cx, cy))
            drawArc(if (one) Color(0xFF1E1A18) else Color(0xFF3A2A20), 180f, 180f, true, Offset(cx - r * 1.05f, cy - r * 1.15f), Size(r * 2.1f, r * 1.6f))
            if (one) drawRect(Color(0xFF1E1A18), Offset(cx - r * 1.05f, cy - r * 0.4f), Size(r * 0.3f, r * 1.1f))
            drawCircle(Color(0xFF231A15), r * 0.1f, Offset(cx - r * 0.38f, cy + r * 0.05f)); drawCircle(Color(0xFF231A15), r * 0.1f, Offset(cx + r * 0.38f, cy + r * 0.05f))
            drawArc(Color(0xFF6B2F2A), 20f, 140f, false, Offset(cx - r * 0.4f, cy + r * 0.1f), Size(r * 0.8f, r * 0.55f), style = Stroke(r * 0.09f))
        }
    }

    private var film by mutableStateOf(fakeFilm)

    /** Without a call: the line that offers one stands above the board instead of the faces; and the page as high as this many dp. */
    private var alone by mutableStateOf(false)
    private var high by mutableStateOf(0)
    private var letters by mutableStateOf(1f)

    @Composable
    private fun Page() {
        val t = shown ?: return
        AppTheme(if (dark) Theme.DARK else Theme.LIGHT, letters, true) {
            val c = call
            val me = Me("a0", "Local User", null) { if (c.camera) "a0" else null }
            val ui = if (alone) null else CallRoomUi(setOf("a0") + c.seats.map { it.who }, grown, { cards, wide, m -> CallRoom(c, me, cards, wide, grown, acts, m) }) { true }
            val cards = remember(t.id) { mutableStateOf<List<SeatChip>>(emptyList()) }
            CompositionLocalProvider(LocalHaptics provides false, LocalCallRoom provides ui, LocalCallStrip provides if (alone) ({ androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) }) else null, LocalFilm provides film, LocalTurnClock provides clock, LocalRoomCards provides cards) {
                Column(Modifier.then(if (high > 0) Modifier.fillMaxWidth().height(high.dp) else Modifier.fillMaxSize()).background(Ui.c.bg)) {
                    TopBar(app.relay.ui.gameName(t.kind), {}, news = if (t.status == "playing") { name -> TurnNews(t, names, true, false, {}, {}, {}, {}, name) } else null)
                    androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                        TableWithRoom(ui, roomCardsOf(t, names, cards.value, false), t.kind, t.status == "lobby") {
                            if (t.status == "lobby") Lobby(t, names, false, { _, _ -> }, {}, {}, {}, {}, {}, {}, false, {})
                            else when (t.kind) {
                                "words" -> if (t.fourWords) app.relay.games.FourWords(t, names, false, {}, {}) else Hushword(t, names, false, {}, {})
                                "beads" -> Beadfall(t, names, false, {}, {})
                                "ludo" -> Homeward(t, names, false, {}, {})
                                "carrom" -> Rosewood(t, names, false, {}, {})
                                "boxes" -> app.relay.games.Hemline(t, names, false, {}, {})
                                "pairs" -> app.relay.games.Twofold(t, names, false, {}, {})
                                else -> Shades(t, names, false, {}, {})
                            }
                        }
                    }
                }
            }
        }
    }

    private fun scenes(): List<Pair<String, Table>> {
        val h = fx.homeward().toMap(); val b = fx.bead().toMap(); val w = fx.hush(); val s = fx.shadesSet().toMap()
        return listOf(
            "lobby" to h.getValue("ludo-start").copy(status = "lobby").human(),
            "homeward" to h.getValue("ludo-start").human(),
            "homeward-four" to h.getValue("ludo-middle").human(),
            "beadfall" to b.getValue("bead-middle").human(),
            "hushword" to w[1].second.human(),
            "hushword-four" to Woven.table(71, Woven.game(Woven.MIDDLE)).human(),
            "shades" to s.getValue("shades-choose").human(),
            "finale" to h.getValue("ludo-won").human(),
            "rosewood" to rose("middle").after.human(),
            "rosewood-four" to rose("four").after.human(),
        )
    }

    private fun show(t: Table, isDark: Boolean = false) { shown = null; rule.waitForIdle(); dark = isDark; shown = t; rule.mainClock.advanceTimeBy(2_500); rule.waitForIdle() }

    private fun shoot(name: String) = captureScreenRoboImage("build/shots/faces/$name.png")

    private fun bounds(tag: String) = rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    /** The room is large, and the board and the controls stay whole on the screen. */
    private fun whole(what: String, least: Float) {
        val root = rule.onNodeWithTag("call-room", useUnmergedTree = true).fetchSemanticsNode().let { n -> generateSequence(n) { it.parent }.last().boundsInRoot }
        val room = bounds("call-room")
        assertTrue("$what: the room is ${room.height / dens()} dp high", maxOf(room.height, room.width) / dens() >= least)
        if (shown?.status == "playing") for (tag in listOf("board", if (shown?.kind == "vannam") "status" else "controls")) { // Shades has no row of keys: the one it needs now and then lies over the words
            val b = bounds(tag)
            assertTrue("$what: $tag ends at ${b.bottom}, inside ${root.bottom}", b.bottom <= root.bottom + 1 && b.right <= root.right + 1 && b.height > 40 * dens())
        }
    }

    private fun dens() = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>().resources.displayMetrics.density

    private fun press(label: String) {
        val n = rule.onAllNodes(SemanticsMatcher("can be pressed: $label") { it.config.getOrNull(SemanticsActions.OnClick)?.label == label }).fetchSemanticsNodes(false)
        assertTrue("nothing to press: $label", n.isNotEmpty())
        rule.runOnUiThread { n.first().config[SemanticsActions.OnClick].action?.invoke() }
        rule.waitForIdle()
    }

    private fun every(prefix: String, least: Float) {
        rule.setContent { Page() }
        for ((name, t) in scenes()) for (d in listOf(false, true)) {
            show(t, d)
            whole("$prefix $name", least)
            shoot("$prefix-$name${if (d) "-dark" else ""}")
        }
    }

    @Config(qualifiers = "w360dp-h780dp-xhdpi")
    @Test fun phone() {
        every("phone", 110f)
        // A face touched grows, the board under it stays; touched again, back. My turn coming gives the board back too.
        show(scenes().toMap().getValue("homeward-four"))
        val before = bounds("call-room").height
        val board = bounds("board")
        press("Show larger")
        rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
        assertTrue("the picture grew", bounds("call-room").height > before * 1.3f)
        // The board folds smaller under the large face but stays on the screen, and the controls stay whole.
        assertTrue("the board is still there: ${bounds("board").height / dens()} dp", bounds("board").height > 60 * dens())
        whole("grown", 110f)
        shoot("phone-grown")
        press("Show smaller")
        rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
        assertEquals("back as it was", board, bounds("board"))
        // States of the call, each in the same place: nothing under it moves.
        val h = scenes().toMap().getValue("homeward")
        show(h)
        val still = bounds("board")
        fun state(name: String, c: Call) { call = c; rule.mainClock.advanceTimeBy(600); rule.waitForIdle(); assertEquals("$name: the board stays", still, bounds("board")); shoot("phone-$name") }
        state("voice", newCall(false))
        state("camera-off", newCall(true, contactCamera = false))
        state("my-camera-off", newCall(true, myCamera = false))
        state("on-hold", newCall(true).apply { held = true })
        state("their-hold", newCall(true).apply { seats[0].held = true })
        state("reconnecting", newCall(true).apply { seats[0].place = Place.LOST })
        state("weak", newCall(true).apply { seats[0].weak = true })
        state("ringing", newCall(true).apply { seats[0].place = Place.RINGING; seats[0].device = 0 })
        call = newCall(true)
        // The turn clock runs round the picture of whose turn it is.
        clock = ClockNow(30_000, 12_000, true, "You")
        rule.mainClock.advanceTimeBy(300); rule.waitForIdle()
        shoot("phone-clock")
        clock = null
        // The turn passes: the pictures are not made anew.
        val made = films
        // the table changes in place, as the service sends it: the page stays, only the turn moves on
        shown = fx.homeward().toMap().getValue("ludo-stitch").human(); rule.mainClock.advanceTimeBy(2_500); rule.waitForIdle()
        shown = fx.homeward().toMap().getValue("ludo-out").human(); rule.mainClock.advanceTimeBy(2_500); rule.waitForIdle()
        assertTrue("pictures made anew on a turn change: ${films - made}", films - made <= 2)
        assertTrue("both people are in the room", rule.onAllNodes(hasContentDescription("Contact", substring = true)).fetchSemanticsNodes(false).isNotEmpty())
        // The call's buttons are on my own picture, named for a screen reader.
        for (l in listOf("Mute", "Stop video", "End the call")) assertTrue("button $l", rule.onAllNodes(SemanticsMatcher(l) { it.config.getOrNull(SemanticsActions.OnClick)?.label == l }).fetchSemanticsNodes(false).isNotEmpty())
        println("ROOM WORDS: " + rule.onAllNodes(SemanticsMatcher("any") { true }).fetchSemanticsNodes(false).mapNotNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() }.filter { "You" in it || "Contact" in it }.take(4))
    }

    /** Seen on two virtual phones: from opening the table until the first picture came, both places were pure black. The mark lies under the film, where it stands without a camera. */
    private fun beforeTheFirstPicture(name: String, night: Boolean = false) {
        film = { _, _, m -> androidx.compose.foundation.layout.Box(m) }; rule.setContent { Page() }
        val t = scenes().first { it.first == "homeward" }.second
        call = newCall(true); show(t, night); shoot("first-$name")
        fun inRoom() = rule.onAllNodes(androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.hasTestTag("call-room")), useUnmergedTree = true).fetchSemanticsNodes(false)
        val tiles = inRoom().filter { n -> n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { ", in the call" in it } }.map { it.boundsInRoot }
        assertEquals("$name: two in the room", 2, tiles.size)
        val b = android.graphics.BitmapFactory.decodeFile("build/shots/faces/first-$name.png")
        for (r in tiles) {
            var black = 0; var all = 0
            for (x in r.left.toInt() + 4 until r.right.toInt() - 4 step 3) for (y in r.top.toInt() + 4 until r.bottom.toInt() - 4 step 3) { all++; if (b.getPixel(x, y) == android.graphics.Color.BLACK) black++ }
            assertTrue("$name: $black of $all points are pure black", black * 20 < all)
        }
        fun faces() = inRoom().filter { it.config.getOrNull(SemanticsProperties.TestTag) == "tile-face" }
        val under = faces(); assertEquals("$name: the mark of each", 2, under.size); val places = under.map { it.boundsInRoot }
        assertTrue("$name: a mark is read out beside the name", under.all { SemanticsProperties.HideFromAccessibility in it.config })
        call = newCall(true, false, false); rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
        assertEquals("$name: as large and in the same place as without a camera", places, faces().map { it.boundsInRoot })
    }
    @Config(qualifiers = "w384dp-h832dp-xhdpi") @Test fun beforeTheFirstPictureTheMarkIsThere() = beforeTheFirstPicture("phone")
    @Config(qualifiers = "w384dp-h832dp-xhdpi") @Test fun beforeTheFirstPictureInTheDark() = beforeTheFirstPicture("phone-dark", true)
    @Config(qualifiers = "w892dp-h412dp-land-xhdpi") @Test fun beforeTheFirstPictureLyingDown() = beforeTheFirstPicture("land")

    /**
     * Seen on a virtual phone: "On hold" lay across the dimmed buttons, and names and points looked out from behind "Back to this call". While a call
     * is on hold its place says only that, what everybody has, and the way back; nothing lies under the words, and nothing hidden can be pressed.
     */
    private fun onHold(name: String, scale: Float = 1f) {
        letters = scale; rule.setContent { Page() }
        fun inRoom() = rule.onAllNodes(androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.hasTestTag("call-room")), useUnmergedTree = true).fetchSemanticsNodes(false)
        fun told() = inRoom().flatMap { it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }
        for ((scene, t) in scenes()) for (people in if ("four" in scene) listOf(2, 4) else listOf(2)) {
            fun ringing(held: Boolean) = newCall(true).also { c ->
                c.held = held
                if (people == 4) for (i in 2..3) c.seats += CallSeat("a$i", names[i], null).apply { device = 1; place = Place.ON; camera = false }
            }
            val what = "$name, $scene, $people in the call"
            // With more than two a strip that needs the whole app stands above the faces: there the call is on hold from the start.
            call = ringing(people == 4); show(if (people == 4) t.copy(seats = t.seats.orEmpty().map { it.copy(bot = false) }) else t)
            val room = bounds("call-room"); val board = if (t.status == "playing") bounds("board") else null
            val notes = told().mapNotNull { Regex("(.+), in the call, (.+?)(, playing now|, won|, camera off)*").matchEntire(it)?.destructured?.let { (who, note) -> "$who: $note" } }.filter { !it.endsWith(": playing now") && !it.endsWith(": camera off") && !it.endsWith(": won") }.takeIf { t.status != "lobby" }.orEmpty() // before the start: who is host stands on the page itself
            call = ringing(true); rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
            shoot("hold-$name-$scene${if (people == 4) "-4" else ""}")
            assertEquals("$what: nothing jumps", room, bounds("call-room")); if (board != null) assertEquals("$what: the board stays", board, bounds("board"))
            val pressed = inRoom().mapNotNull { it.config.getOrNull(SemanticsActions.OnClick)?.label }
            assertEquals("$what: hidden buttons are gone", emptyList<String>(), pressed.filter { it in setOf("Mute", "Unmute", "Stop video", "Video", "End the call", "Show larger", "Show smaller") })
            val texts = inRoom().filter { SemanticsActions.GetTextLayoutResult in it.config }
            fun words(n: androidx.compose.ui.semantics.SemanticsNode) = n.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString { it.text }.replace('\u00a0', ' ')
            assertTrue("$what: ${texts.map { words(it) }}", texts.any { words(it) == "On hold" } && texts.any { words(it) == "Back to this call" })
            assertEquals("$what: names lie under the words", emptyList<String>(), texts.map { words(it) }.filter { it in names })
            // Four in the call, and all of them or only two sit at the table: what those at the table have, and nobody else is named.
            if (people == 4) assertEquals("$what: what each at the table has: ${told()}", names.take(t.seats.orEmpty().size).toSet(), told().map { it.substringBefore(": ") }.filter { it in names }.toSet())
            val way = texts.first { words(it) == "Back to this call" }.boundsInRoot; val said = texts.first { words(it) == "On hold" }.boundsInRoot; val far = rule.density.density
            assertTrue("$what: the words and the way back stand together", maxOf(way.right, said.right) - minOf(way.left, said.left) <= 440 * far)
            val above = texts.map { it.boundsInRoot }.filter { it.bottom <= way.top }.maxOfOrNull { it.bottom } ?: way.top // the sentence and what everybody has may stand between them, but no empty place
            assertTrue("$what: ${(way.top - above) / far} dp of nothing above the way back", way.top - above <= 40 * far)
            for (n in notes) assertTrue("$what: \"$n\" is told nowhere: ${told()}", n in told())
            for ((i, a) in texts.withIndex()) {
                val at = a.boundsInRoot; val laid = ArrayList<androidx.compose.ui.text.TextLayoutResult>().also { a.config[SemanticsActions.GetTextLayoutResult].action?.invoke(it) }.single()
                assertFalse("$what: \"${words(a)}\" is cut", (0 until laid.lineCount).any { laid.isLineEllipsized(it) } || laid.getLineEnd(laid.lineCount - 1, true) < words(a).length)
                if (words(a) == "On hold" || notes.any { it.endsWith(": ${words(a)}") && '\u00b7' !in it }) assertEquals("$what: \"${words(a)}\" stands on one line", 1, laid.lineCount)
                val high = with(laid.layoutInput.density) { laid.layoutInput.style.fontSize.toPx() } / far
                assertTrue("$what: \"${words(a)}\" has letters of $high dp, which nobody can read", high >= 10f)
                assertTrue("$what: \"${words(a)}\" $at stands inside $room", at.left >= room.left - 1 && at.right <= room.right + 1 && at.top >= room.top - 1 && at.bottom <= room.bottom + 1)
                for (b in texts.drop(i + 1)) assertFalse("$what: \"${words(a)}\" and \"${words(b)}\" lie on each other", at.deflate(1f).overlaps(b.boundsInRoot.deflate(1f)))
            }
        }
    }
    @Config(qualifiers = "w384dp-h832dp-xhdpi") @Test fun onHoldNothingLiesUnderTheWords() = onHold("phone")
    @Config(qualifiers = "w384dp-h832dp-xhdpi") @Test fun onHoldWithTheLargestLetters() = onHold("phone-large", 2f)
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun onHoldOnTheSmallestPhone() = onHold("small")
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun onHoldOnTheSmallestPhoneWithTheLargestLetters() = onHold("small-large", 2f)
    @Config(qualifiers = "w892dp-h412dp-land-xhdpi") @Test fun onHoldLyingDown() = onHold("land")
    @Config(qualifiers = "w892dp-h412dp-land-xhdpi") @Test fun onHoldLyingDownWithTheLargestLetters() = onHold("land-large", 2f)
    @Config(qualifiers = "w900dp-h1200dp-xhdpi") @Test fun onHoldOnATablet() = onHold("tablet")
    @Config(qualifiers = "w1280dp-h800dp-land-mdpi") @Test fun onHoldOnATabletLyingDown() = onHold("tablet-land")

    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    @Test fun smallPhone() = every("small", 100f)

    /** A phone has two ways to hear, so there are four buttons. On a narrow one the last, hanging up, was squeezed to half, and the call's time was missing. */
    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    @Test fun everyButtonIsWholeOnANarrowPhone() = whole(listOf("Mute", "Stop video", "Sound from the phone", "End the call"), 40f)

    /** The narrowest phones: the same, with the picture as low as it gets. */
    @Config(qualifiers = "w320dp-h568dp-xhdpi")
    @Test fun everyButtonIsWholeOnTheNarrowestPhone() = whole(listOf("Mute", "Stop video", "Sound from the phone", "End the call"), 36f)

    /** The other's face made large leaves a narrow strip for mine: hanging up was gone from it altogether. */
    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    @Test fun everyButtonStaysWhileAFaceIsLarge() = whole(listOf("Mute", "Stop video", "Sound from the phone", "End the call"), 38f, "a1")
    @Config(qualifiers = "w392dp-h836dp-xhdpi")
    @Test fun everyButtonStaysWhileAFaceIsLargeOnATallPhone() = whole(listOf("Mute", "Stop video", "Sound from the phone", "End the call"), 40f, "a1")
    @Config(qualifiers = "w892dp-h412dp-xhdpi")
    @Test fun everyButtonStaysWhileAFaceIsLargeLyingDown() = whole(listOf("Mute", "Stop video", "Sound from the phone", "End the call"), 40f, "a1")

    /** Beside a face made large my own picture is narrow: of my name only "\u2026" was left beside the button to hang up. */
    private fun myName() {
        acts = RoomActs(); grown.value = "a1"
        rule.setContent { Page() }
        for ((name, t) in scenes()) {
            show(t); shoot("narrow-name-${androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>().resources.configuration.screenHeightDp}-$name")
            val cut = rule.onAllNodes(SemanticsMatcher("a text") { SemanticsActions.GetTextLayoutResult in it.config }, useUnmergedTree = true).fetchSemanticsNodes(false).flatMap { n ->
                ArrayList<androidx.compose.ui.text.TextLayoutResult>().also { n.config[SemanticsActions.GetTextLayoutResult].action?.invoke(it) }
            }.filter { l -> Regex("You|(Pale|Dark) \\d.*|\\d+ (home|points?).*").matches(l.layoutInput.text.text) && (0 until l.lineCount).any { l.isLineEllipsized(it) } }
            assertEquals("$name: my name or what I have is cut", emptyList<String>(), cut.map { it.layoutInput.text.text })
            fun at(l: String) = rule.onAllNodes(SemanticsMatcher(l) { it.config.getOrNull(SemanticsActions.OnClick)?.label == l }).fetchSemanticsNodes(false).single().boundsInRoot
            assertTrue("$name: the name and the button lie on each other", !at("Open the call page").overlaps(at("End the call")))
        }
    }
    @Config(qualifiers = "w384dp-h832dp-xhdpi") @Test fun myNameIsWholeBesideALargeFace() = myName()
    @Config(qualifiers = "w360dp-h640dp-xhdpi") @Test fun myNameIsWholeBesideALargeFaceOnALowPhone() = myName()

    /** Every game while it is played, and how many are in the call: of four at a table two can stand beside it, or all four are in it. */
    private fun played(): List<Triple<String, Table, Int>> {
        val quilt = HemScenes.early().table().human(); val tray = Trays.table(7, pairs = listOf(0 to 0, 1 to 1, 5 to 0)).human()
        val four = listOf(
            "hemline-four" to Quilt(4).play { edges.count { it >= 0 } >= 34 && turn == 0 }.table(id = "h4").human(), "twofold-four" to Trays.table(4, seats = 4, n = 24, pairs = listOf(0 to 0, 1 to 1, 5 to 2)).human(),
            "words-four" to Woven.table(72, Woven.game(Woven.MIDDLE, people = 4), people = 4).human(), "words-turns-four" to Woven.turns(75, 4, 2).human(),
        )
        val all = scenes().filter { it.second.status == "playing" } + listOf("hemline" to quilt, "twofold" to tray, "words-turns" to Woven.turns(74).human()) + four
        return all.flatMap { (name, t) -> if (t.seats!!.size > 3) listOf(Triple(name, t, 2), Triple("$name-in", t.copy(seats = t.seats!!.map { it.copy(bot = false) }), 4)) else listOf(Triple(name, t, 2)) }
    }

    /**
     * The faces are liked, but the game must stay easy to see: in a call the board is as wide as the phone where the phone is high enough, and
     * on a small one it still gets most of it. A face made large takes no more than a sixth of it, or the 28 dp in which the call's buttons still fit.
     * What is asked for is what each board has today, less three parts of a hundred: [Least.board] any square board, [Least.home] Homeward with its
     * keys, [Least.tray] the cloths of Twofold, [Least.words] the words, [Least.cards] the cards; the second number with two more beside the call.
     */
    private class Least(val board: Pair<Int, Int>, val home: Pair<Int, Int>, val tray: Pair<Int, Int>, val words: Pair<Int, Int>, val cards: Int, val large: Float = 0.82f)
    private fun boardFirst(asked: Least) {
        acts = RoomActs(route = {})
        rule.setContent { Page() }
        val m = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>().resources.displayMetrics
        val name = "${(m.widthPixels / m.density).toInt()}x${(m.heightPixels / m.density).toInt()}"
        val told = ArrayList<String>()
        fun side() = minOf(bounds("board").width, bounds("board").height) / dens()
        for ((scene, t, people) in played()) {
            grown.value = null; call = newCall(true, people = people); show(t)
            val plain = side(); val face = bounds("call-room").height / dens()
            shoot("board-$name-$scene")
            // The time of the call stood beside my name and left it nothing but three dots.
            val mine = rule.onAllNodes(SemanticsMatcher("my name") { n -> n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == "You" } == true && n.config.getOrNull(SemanticsActions.GetTextLayoutResult) != null }, true).fetchSemanticsNodes(false)
            if (mine.any { n -> ArrayList<androidx.compose.ui.text.TextLayoutResult>().also { n.config[SemanticsActions.GetTextLayoutResult].action?.invoke(it) }.firstOrNull()?.let { it.isLineEllipsized(0) } == true }) told += "TOO NARROW for a name: $scene"
            grown.value = "a1"; rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
            val large = side()
            shoot("board-$name-$scene-large")
            told += "$scene: board $plain dp, faces $face dp; beside a large face $large dp"
            val least = when (t.kind) { "words" -> asked.words; "vannam" -> asked.cards to 0; "ludo" -> asked.home; "pairs" -> asked.tray; else -> asked.board }.let { if (t.seats!!.size > 3 && people == 2) it.second else it.first }
            assertTrue("$name $scene is asked for nothing", least > 0)
            if (plain < least) told += "TOO SMALL: $scene wants $least dp"
            // Shades has no keys beside the table: lying down it keeps the whole width there, twice that of the others, for a few dp of height.
            val keeps = if (t.kind == "vannam") minOf(asked.large, 0.8f) else asked.large
            if (large < minOf(plain * keeps, plain - 29f)) told += "TOO SMALL beside a large face: $scene"
            whole("$name $scene", 96f)
        }
        call = newCall(true)
        java.io.File("build/shots/faces/BOARD-$name.txt").writeText(told.joinToString("\n"))
        assertTrue(told.joinToString("\n"), told.none { it.startsWith("TOO") })
    }

    /** On an upright tablet the keys stood beside the board, and it had hardly more than half of the width. The trays and the words are as they were: beside a large face the words' keys go to their side, and three quarters of the board are left. */
    @Config(qualifiers = "w800dp-h1280dp-mdpi")
    @Test fun theBoardComesFirstOnAnUprightTablet() = boardFirst(Least(620 to 620, 620 to 620, 438 to 438, 438 to 566, 438, 0.75f))

    /**
     * In a low picture, as with four people in the call, the plate with the name lay over the mouth. There it has one line, no more than a quarter of the
     * picture (or as much as one line needs that can still be read), and the face stands higher than the middle.
     */
    private fun lowPlate() {
        acts = RoomActs(route = {}); rule.setContent { Page() }; val wrong = ArrayList<String>()
        for ((scene, t, people) in played()) {
            call = newCall(true, people = people); show(t); shoot("plate-${letters}-$scene")
            for (one in rule.onAllNodes(SemanticsMatcher("a face") { it.config.getOrNull(SemanticsProperties.TestTag) == "tile-face" }, true).fetchSemanticsNodes(false)) {
                val tile = generateSequence(one) { it.parent }.first { n -> n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { "in the call" in it } }.boundsInRoot
                if (tile.height >= 140 * dens()) continue
                val plate = rule.onAllNodes(SemanticsMatcher("a plate") { it.config.getOrNull(SemanticsProperties.TestTag) == "tile-plate" }, true).fetchSemanticsNodes(false).map { it.boundsInRoot }.singleOrNull { tile.contains(it.center) }
                if (plate == null) { wrong += "$scene: a face without a name"; continue }
                val most = maxOf(tile.height / 4, 18.5f * dens())
                if (plate.height > most + 1) wrong += "$scene: the plate is ${plate.height / dens()} dp high on a picture of ${tile.height / dens()}"
                if (people > 2 && one.boundsInRoot.center.y > tile.center.y - 3 * dens()) wrong += "$scene: the face stands in the middle of its picture, behind the plate"
            }
        }
        assertEquals(emptyList<String>(), wrong)
    }
    @Config(qualifiers = "w384dp-h800dp-xhdpi") @Test fun aLowPictureKeepsItsFace() = lowPlate()
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun aLowPictureKeepsItsFaceWithTheLargestLetters() { letters = 2f; lowPlate() }

    @Config(qualifiers = "w384dp-h800dp-xhdpi")
    @Test fun theBoardComesFirst() = boardFirst(Least(357 to 357, 357 to 357, 339 to 339, 350 to 331, 357))
    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    @Test fun theBoardComesFirstOnASmallPhone() = boardFirst(Least(320 to 273, 263 to 217, 315 to 275, 240 to 194, 320))
    @Config(qualifiers = "w320dp-h568dp-xhdpi")
    @Test fun theBoardComesFirstOnTheSmallestPhone() = boardFirst(Least(250 to 203, 194 to 147, 250 to 203, 170 to 124, 250))
    @Config(qualifiers = "w892dp-h412dp-xhdpi")
    @Test fun theBoardComesFirstLyingDown() = boardFirst(Least(320 to 320, 320 to 320, 320 to 320, 320 to 320, 320))
    @Config(qualifiers = "w412dp-h915dp-xxhdpi", fontScale = 1.3f)
    @Test fun theBoardComesFirstWithLargeText() = boardFirst(Least(384 to 384, 384 to 384, 364 to 364, 384 to 384, 384))

    /** With the largest letters in a call "Computer 4", "Other piece" and "Move here" ended in dots, and on the smallest phone the board was as large as a stamp. */
    private fun noWordCut(name: String, least: Float, scale: Float = 2f) {
        letters = scale; rule.setContent { Page() }
        val told = ArrayList<String>(); val wrong = ArrayList<String>()
        val more = listOf("hemline" to HemScenes.early().table().human(), "twofold" to Trays.table(7, pairs = Trays.shared(20, listOf(0, 1, 1))).human())
        for ((scene, t) in scenes() + more) if (t.status == "playing") {
            show(t); shoot("cut-$name-$scene")
            val side = minOf(bounds("board").width, bounds("board").height) / dens(); told += "$scene $side dp"
            if (side < least && scene != "shades") wrong += "$scene: the board has $side dp"
            for (n in rule.onAllNodes(SemanticsMatcher("words") { SemanticsActions.GetTextLayoutResult in it.config }, true).fetchSemanticsNodes(false)) {
                val said = n.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString { it.text }
                val laid = ArrayList<androidx.compose.ui.text.TextLayoutResult>().also { n.config[SemanticsActions.GetTextLayoutResult].action?.invoke(it) }.firstOrNull() ?: continue
                if ((0 until laid.lineCount).any { laid.isLineEllipsized(it) }) wrong += "$scene: \"$said\" is cut"
                val size = with(laid.layoutInput.density) { laid.layoutInput.style.fontSize.toPx() } / dens()
                if (said.length > 1 && size < 10f) wrong += "$scene: \"$said\" has letters of $size dp"
                if (n.boundsInRoot.height < n.size.height - 2 && n.boundsInRoot.height > 0) wrong += "$scene: \"$said\" stands half outside its place"
            }
            val room = rule.onAllNodes(androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.hasTestTag("call-room")), useUnmergedTree = true).fetchSemanticsNodes(false)
            val keys = room.filter { it.config.getOrNull(SemanticsActions.OnClick)?.label in setOf("Mute", "Stop video", "End the call") }.map { it.boundsInRoot.deflate(2f) }; assertTrue(scene, keys.size >= 3)
            val label = room.filter { SemanticsActions.GetTextLayoutResult in it.config }.associate { n -> n.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text.orEmpty() to n.boundsInRoot.height }
            val mine = label["You"]; val time = label.entries.firstOrNull { "\u00b7 " in it.key && ":" in it.key }?.value
            if (mine != null && time != null && time > mine * 1.25f) wrong += "$scene: beside my name the time has much larger letters: $mine, $time"
            if (scene == "shades") rule.onAllNodes(SemanticsMatcher("the words under the pile") { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().any { "clockwise" in it.text } }, true).fetchSemanticsNodes(false).forEach { if (it.boundsInRoot.bottom > bounds("table").bottom) wrong += "$scene: the colour in force stands behind my cards" }
            for (n in room) if (SemanticsActions.GetTextLayoutResult in n.config && keys.any { it.overlaps(n.boundsInRoot) }) wrong += "$scene: \"${n.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text}\" lies on a button of the call"
        }
        println("CUT $name: " + told.joinToString()); assertTrue(name + "\n" + wrong.joinToString("\n"), wrong.isEmpty())
    }
    @Config(qualifiers = "w384dp-h832dp-xhdpi") @Test fun noWordIsCutWithTheLargestLetters() = noWordCut("phone", 200f)
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun noWordIsCutOnTheSmallestPhoneWithTheLargestLetters() = noWordCut("small", 90f)
    @Config(qualifiers = "w892dp-h412dp-land-xhdpi") @Test fun noWordIsCutLyingDownWithTheLargestLetters() = noWordCut("land", 200f)

    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun noWordIsCutOnTheSmallestPhone() = noWordCut("small-usual", 130f, 1f)
    @Config(qualifiers = "w360dp-h640dp-xhdpi") @Test fun noWordIsCutOnASmallPhoneWithLargeLetters() = noWordCut("low-large", 130f, 1.3f)

    /** In a window of its own, such as a sheet, a line that fits itself starts from the size of letters chosen in the app, as every other line does. */
    @Test fun aLineThatFitsItselfKnowsTheChosenLetters() {
        rule.setContent { AppTheme(Theme.LIGHT, 1f, true) { CompositionLocalProvider(app.relay.ui.LocalLetters provides 2f) { Column { app.relay.ui.Whole("Sunday", app.relay.ui.Type.title); app.relay.ui.Say("Monday", app.relay.ui.Type.title) } } } }
        val high = listOf("Sunday", "Monday").map { rule.onNode(androidx.compose.ui.test.hasText(it), useUnmergedTree = true).fetchSemanticsNode().size.height }
        assertEquals("as large as its neighbour", high[1].toFloat(), high[0].toFloat(), 3f)
    }

    /** A name longer than its place keeps its end, so that two that begin alike can be told apart. */
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun aLongNameKeepsItsEnd() {
        rule.setContent { AppTheme(Theme.LIGHT, 2f, true) { app.relay.games.SeatRow((0..2).map { SeatChip(it, "Somebody with a very long name $it", "0 home", it == 0) }, listOf("a", "b", "c")) } }
        val names = rule.onAllNodes(SemanticsMatcher("a name") { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().any { "Somebody" in it.text } && SemanticsActions.GetTextLayoutResult in n.config }, true).fetchSemanticsNodes()
        assertEquals(3, names.size)
        for (n in names) { val l = ArrayList<androidx.compose.ui.text.TextLayoutResult>().also { n.config[SemanticsActions.GetTextLayoutResult].action?.invoke(it) }.single(); assertEquals(1, l.lineCount); assertTrue(l.isLineEllipsized(0)) }
        shoot("cut-long-names")
    }

    /** The call is over, its line stands above the board again: the keys must become slim before the board gives anything away. It became smaller than it was with two faces. */
    @Config(qualifiers = "w360dp-h836dp-xhdpi")
    @Test fun theBoardKeepsItsSizeWithoutACall() {
        acts = RoomActs(route = {})
        alone = true
        rule.setContent { Page() }
        show(scenes().first { it.first == "homeward" }.second)
        val told = ArrayList<String>()
        for (h in 600..832 step 8) {
            high = h; rule.waitForIdle(); rule.mainClock.advanceTimeBy(400); rule.waitForIdle()
            val side = minOf(bounds("board").width, bounds("board").height) / dens(); val stage = bounds("stage").height / dens()
            val could = minOf(344f * 0.94f, stage - 114 - 72 - 50 - 50 - 12) // slim keys, the line of what happens, the places, the call's line, the gaps
            if (side < could - 2) told += "$h dp high: the board has $side dp of the $could it could have"
            if (h == 768) shoot("board-alone-768")
        }
        assertTrue(told.joinToString("\n"), told.isEmpty())
    }

    private fun whole(labels: List<String>, least: Float, large: String? = null) {
        acts = RoomActs(route = {})
        grown.value = large
        rule.setContent { Page() }
        val screen = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>().resources.displayMetrics.widthPixels
        for ((name, t) in scenes()) {
            show(t)
            shoot("four-buttons-$screen${if (large != null) "-large" else ""}-$name")
            val at = (labels + "Open the call page").associateWith { l ->
                val n = rule.onAllNodes(SemanticsMatcher(l) { it.config.getOrNull(SemanticsActions.OnClick)?.label == l }).fetchSemanticsNodes(false)
                assertEquals("$name: $l", 1, n.size)
                n.single().boundsInRoot
            }
            for (l in labels) {
                val b = at.getValue(l)
                assertTrue("$name: $l is ${b.width / dens()} x ${b.height / dens()} dp", b.width >= least * dens() - 1 && b.height >= least * dens() - 1)
                assertTrue("$name: $l ends at ${b.right}, inside $screen", b.right <= screen)
            }
            for ((a, x) in at) for ((b, y) in at) if (a < b) assertTrue("$name: $a $x lies over $b $y", !x.overlaps(y))
        }
    }

    @Config(qualifiers = "w412dp-h915dp-xxhdpi", fontScale = 1.3f)
    @Test fun tallPhoneLargeText() = every("tall", 130f)

    @Config(qualifiers = "w892dp-h412dp-xhdpi")
    @Test fun phoneOnItsSide() = every("side", 170f)

    @Config(qualifiers = "w1280dp-h800dp-mdpi")
    @Test fun tablet() = every("tablet", 200f)

    @Config(qualifiers = "w800dp-h1280dp-mdpi")
    @Test fun tabletUpright() = every("upright", 180f)
}
