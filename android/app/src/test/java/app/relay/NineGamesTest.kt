package app.relay

import android.graphics.BitmapFactory
import android.provider.Settings.Global
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.relay.core.GameEvent
import app.relay.core.Seat
import app.relay.core.Theme
import app.relay.games.Beadfall
import app.relay.games.Draft
import app.relay.games.FourWords
import app.relay.games.Homeward
import app.relay.games.Hushword
import app.relay.games.Lobby
import app.relay.games.LocalDrafts
import app.relay.games.LocalHere
import app.relay.games.Loft
import app.relay.games.Rosewood
import app.relay.games.Shades
import app.relay.games.gameKinds
import app.relay.games.rose
import app.relay.ui.AppTheme
import app.relay.ui.LocalHaptics
import app.relay.ui.TopBar
import app.relay.ui.Ui
import app.relay.ui.gameName
import com.github.takahirom.roborazzi.captureScreenRoboImage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import app.relay.core.Room as Table

/** The games as they look in 1.4.0: a loom that weaves, seats that hang from a cloth, ways that are sewn. Pictures in build/shots/nine-… */
@RunWith(RobolectricTestRunner::class)
class NineGamesTest {
    @get:Rule val rule = createComposeRule()

    private val fx = BoardLooksTest()
    private val names = listOf("You", "Contact", "Guest", "Computer 4", "Player 5", "Player 6")

    private var shown by mutableStateOf<Table?>(null)
    private var loft by mutableStateOf(false)
    private var dark by mutableStateOf(false)
    private var drafts by mutableStateOf(emptyMap<Int, Int>())
    private val asked = ArrayList<Pair<String, Int>>()

    private fun page(still: Boolean = true) = rule.setContent {
        AppTheme(if (dark) Theme.DARK else Theme.LIGHT, 1f, still) {
            val t = shown
            CompositionLocalProvider(LocalHaptics provides false, LocalDrafts provides drafts, LocalHere provides t?.seats?.indices?.toList()) {
                Column(Modifier.fillMaxSize().background(Ui.c.bg)) {
                    if (loft) Column(Modifier.fillMaxSize().testTag("loft").verticalScroll(rememberScrollState()).padding(top = 24.dp)) { Loft(gameKinds, 2, 172.dp) {} }
                    else if (t != null) {
                        TopBar(gameName(t.kind), {})
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            when {
                                t.status == "lobby" -> Lobby(t, names, false, { what, seat -> asked += what to seat }, {}, {}, {}, {}, {}, {}, false, {})
                                t.fourWords -> FourWords(t, names, false, {}, {}, true)
                                t.kind == "words" -> Hushword(t, names, false, {}, {}, true)
                                t.kind == "beads" -> Beadfall(t, names, false, {}, {}, true)
                                t.kind == "ludo" -> Homeward(t, names, false, {}, {}, true)
                                t.kind == "carrom" -> Rosewood(t, names, false, {}, {}, true)
                                else -> Shades(t, names, false, {}, {})
                            }
                        }
                    }
                }
            }
        }
    }

    // ---- hand-written tables, made out of those the other tests have

    private fun json(s: String) = Json.parseToJsonElement(s)
    private fun ev(type: String, seat: Int, data: String = "{}") = GameEvent(type, seat, json(data))
    private fun Table.with(vararg more: Pair<String, String>) = copy(game = JsonObject(game!! + more.associate { it.first to json(it.second) }))

    private fun board(vararg at: Pair<Int, Int>) = IntArray(42) { -1 }.also { a -> at.forEach { (i, s) -> a[i] = s } }.joinToString(",", "[", "]")
    private val low = listOf(0, 1, 0, 0, 1, 1, 0, 1, 0, 1, 1, 0, 0, 1).mapIndexed { i, s -> i to s }
    private val beads = fx.bead().toMap()
    private fun beads(rev: Long, cells: String, last: Int, vararg events: GameEvent) = beads.getValue("bead-empty").with("cells" to cells, "last" to "$last").copy(id = "loom", rev = rev, events = events.toList())
    /** Two rows are cloth, the third has begun. */
    private fun rows(rev: Long = 12) = beads(rev, board(*low.toTypedArray(), 17 to 0, 18 to 1, 24 to 1), 24, ev("drop", 1, """{"col":3,"to":24}"""))
    private fun four() = beads.getValue("bead-won").with("cells" to board(*low.toTypedArray(), 15 to 1, 16 to 0, 17 to 0, 18 to 0, 19 to 0, 23 to 1, 24 to 1, 25 to 1), "line" to "[16,17,18,19]", "last" to "18")
        .copy(id = "loom", status = "playing", rev = 30, events = listOf(ev("drop", 0, """{"col":4,"to":18}"""), ev("four", 0, """{"cells":[16,17,18,19]}""")))

    private val ways = fx.homeward().toMap()
    private fun shades(rev: Long, dir: Int, suit: Int, vararg events: GameEvent, seats: Int = 4): Table {
        val base = fx.shadesSet().toMap().getValue("shades-choose")
        val top = suit * 25 + 9
        return base.with("dir" to "$dir", "suit" to "\"${listOf("neelam", "manjal", "pachai", "kaavi")[suit]}\"", "top" to card(top),
            "players" to (0 until seats).joinToString(",", "[", "]") { """{"seat":$it,"count":${6 - it % 4},"out":false,"last":false,"catchable":false}""" })
            .copy(id = "cards", rev = rev, seats = List(seats) { Seat("a$it", online = true) }, events = events.toList())
    }
    /** Six at the table: Guest has said "last card", and of two others some cards are known. */
    private fun toldOne() = shades(90, 1, 1, seats = 6).with("players" to (0 until 6).joinToString(",", "[", "]") { """{"seat":$it,"count":${if (it == 2) 1 else 12 - it},"out":false,"last":${it == 2},"catchable":false,"open":[${if (it == 3) card(3) + "," + card(60) else if (it == 5) card(80) else ""}]}""" })

    private fun card(id: Int) = """{"id":$id,"suit":"${listOf("neelam", "manjal", "pachai", "kaavi")[id / 25]}","kind":"num","value":${(id % 25 + 1) / 2}}"""

    private fun lobby(taken: Int, most: Int, bots: Int = 0, kind: String = "ludo", you: Int = 0) =
        Table("lobby$kind$most$you", kind, "", 0, "lobby", taken.toLong(), List(taken) { Seat("a$it", bot = it >= taken - bots, online = it != 2, four = true, alone = true) }, you, if (kind == "words") 1 else 2, most, twist = if (kind == "words") null else true, four = if (kind == "words") true else null)

    private val said = listOf(listOf("0:react", "1:carol", "2:crate", "1:crane"), listOf("1:apple", "2:super"), emptyList(), emptyList())
    private fun words(people: Int) = Woven.table(70L + people, Woven.game(said.map { rows -> rows.map { "${it.substringBefore(':').toInt() % people}:${it.substringAfter(':')}" } }, people = people), people = people)

    // ---- the hand of the tests

    private fun show(t: Table?, night: Boolean, typed: String = "", others: Map<Int, String> = emptyMap()) {
        shown = null; loft = false; rule.waitForIdle()
        dark = night; loft = t == null; drafts = others.mapValues { Draft(1, it.value).number }; shown = t; rule.waitForIdle()
        typed.forEach { press(it.uppercase()) }
    }
    private fun press(name: String) {
        val n = rule.onAllNodes((hasContentDescription(name) or hasText(name)) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)).fetchSemanticsNodes(false).first { x -> x.config.getOrNull(SemanticsProperties.ContentDescription)?.let { it == listOf(name) } ?: true }
        rule.runOnUiThread { n.config[SemanticsActions.OnClick].action!!.invoke() }; rule.waitForIdle()
    }
    private fun shot(name: String) { rule.waitForIdle(); captureScreenRoboImage("build/shots/nine-$name.png") }
    private fun texts(): List<SemanticsNode> = rule.onAllNodes(SemanticsMatcher("has text") { it.config.getOrNull(SemanticsActions.GetTextLayoutResult) != null }, useUnmergedTree = true).fetchSemanticsNodes(false)
    /** Words that end in dots. */
    private fun cut() = texts().filter { it.size.width > 0 && it.size.height > 0 }.mapNotNull { n ->
        val l = ArrayList<androidx.compose.ui.text.TextLayoutResult>().also { n.config[SemanticsActions.GetTextLayoutResult].action?.invoke(it) }.firstOrNull()
        l?.takeIf { it.lineCount > 0 && it.isLineEllipsized(it.lineCount - 1) }?.layoutInput?.text?.text
    }
    private fun right(where: String) {
        assertEquals("$where: words that stand crooked", emptyList<String>(), crookedIn(texts()))
        assertEquals("$where: words that are cut", emptyList<String>(), cut())
        assertEquals("$where: what cannot be touched or has no name", emptyList<String>(), stumblesIn(rule.onAllNodes(SemanticsMatcher("can be tapped") { it.config.getOrNull(SemanticsActions.OnClick) != null && it.config.getOrNull(SemanticsProperties.Disabled) == null }).fetchSemanticsNodes(false)))
    }
    private fun box(name: String) = rule.onAllNodes(hasText(name)).fetchSemanticsNodes(false).first()
    /** All of it stands on the page: nothing has to be looked for below the edge. */
    private fun inSight(name: String, where: String) { val n = box(name); assertTrue("$where: \"$name\" is in sight: ${n.boundsInRoot} of ${n.size}", n.size.height > 0 && n.boundsInRoot.height >= n.size.height - 1) }

    // ---- how everything looks, still

    private class Scene(val name: String, val t: Table?, val typed: String = "", val others: Map<Int, String> = emptyMap())
    private fun scenes() = listOf(
        Scene("beadfall-start", beads.getValue("bead-empty")), Scene("beadfall-rows", rows()), Scene("beadfall-end", four()),
        Scene("lobby-one", lobby(1, 4)), Scene("lobby-four", lobby(4, 4, 1)), Scene("lobby-six", lobby(4, 6, 2, "words")), Scene("lobby-guest", lobby(2, 2, 0, "beads", 1)),
        Scene("play", null),
        Scene("homeward", ways.getValue("ludo-middle")), Scene("homeward-theirs", ways.getValue("ludo-middle").with("turn" to "1", "legal" to "[]", "phase" to "\"roll\"").copy(events = emptyList())),
        Scene("hushword-idle", words(4)), Scene("hushword", words(4), "pap", mapOf(1 to "vip", 2 to "gourd")), Scene("hushword-two", words(2), "pap", mapOf(1 to "vip")), Scene("hushword-one", fx.hush()[1].second, "rhy"),
        Scene("shades", shades(1, 1, 1)), Scene("shades-two", shades(5, 1, 1, seats = 2)), Scene("shades-turned", shades(2, -1, 3)), Scene("shades-six", fx.shadesSix()), Scene("shades-last", fx.shadesSet().toMap().getValue("shades-last")), Scene("shades-told", toldOne()),
        Scene("rosewood-start", rose("start-2").after), Scene("rosewood-middle", rose("middle").after), Scene("rosewood-end", rose("won").after),
    )
    private fun all(suffix: String, nights: List<Boolean>, which: (String) -> Boolean = { true }) {
        page()
        for (s in scenes()) if (which(s.name)) for (night in nights) {
            show(s.t, night, s.typed, s.others)
            val name = s.name + when { suffix.isNotEmpty() -> "-$suffix" + if (night && nights.size > 1) "-dark" else ""; night -> "-dark"; else -> "-light" }
            shot(name); right(name)
            if (s.t == null) { // a cloth is as high as its words
                val page = rule.onNodeWithTag("loft").fetchSemanticsNode().boundsInRoot
                for (n in rule.onAllNodes(hasText(" people", substring = true), useUnmergedTree = true).fetchSemanticsNodes(false)) if (n.positionInRoot.y + n.size.height < page.bottom) assertTrue("$name: ${n.boundsInRoot} of ${n.size}", n.boundsInRoot.height >= n.size.height - 1)
            }
            if (s.t?.status == "lobby") {
                if (s.t.you == 0) inSight("Start the game", name)
                // Six seats in two rows on the smallest phone, and the list of the large letters, are moved with a finger; everywhere else all who sit here are seen at once.
                if (suffix != "large" && !(suffix == "small" && s.t.maxSeats > 4)) for (i in s.t.seats!!.indices) inSight(names[i], name)
            }
        }
    }
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun byDayAndNight() = all("", listOf(false, true))
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun onTheSmallestPhone() = all("small", listOf(true))
    @Config(qualifiers = "w412dp-h892dp-xhdpi", fontScale = 2f) @Test fun withTheLargestLetters() = all("large", listOf(false)) { !it.startsWith("rosewood") }
    @Config(qualifiers = "w800dp-h360dp-land-xhdpi") @Test fun lyingDown() = all("lying", listOf(true)) { it in listOf("beadfall-rows", "homeward", "hushword", "shades", "shades-two", "shades-turned", "shades-six", "shades-last", "shades-told", "lobby-four", "lobby-six") }
    @Config(qualifiers = "w900dp-h1200dp-xhdpi") @Test fun onATablet() = all("tablet", listOf(false, true)) { it in listOf("beadfall-rows", "homeward", "hushword", "shades", "shades-two", "shades-six", "lobby-four", "lobby-six") }

    /**
     * The seam round the table of Shades and the signs in its corners tell the colour and the direction: nobody's cards lie on them, however low the table is and however many play,
     * and the words under the pile have their room. Counted on the picture: as many stitches above as below, and the sign of yellow, a square, whole in all four corners.
     */
    private fun seamIsWhole(where: String) {
        page()
        val tables = (2..6).map { "$it" to shades(80L + it, 1, 1, seats = it) } + ("told" to toldOne()) + scenes().first { it.name == "shades-last" }.let { "last" to it.t!! }
        for ((what, t) in tables) for (night in listOf(false, true)) {
            show(t, night)
            val name = "seam-$where-$what${if (night) "-dark" else ""}"; shot(name); right(name)
            val at = rule.onNodeWithTag("table", true).fetchSemanticsNode().boundsInRoot; val d = rule.density.density
            val b = BitmapFactory.decodeFile("build/shots/nine-$name.png"); val ink = b.getPixel((at.left + 18 * d).toInt(), (at.bottom - 18 * d).toInt())
            fun near(p: Int) = listOf(16, 8, 0).all { kotlin.math.abs((p shr it and 255) - (ink shr it and 255)) < 60 }
            fun stitches(y: Float): Int { var n = 0; var on = false; for (x in (at.left + 32 * d).toInt()..(at.right - 32 * d).toInt()) { val hit = near(b.getPixel(x, y.toInt())); if (hit && !on) n++; on = hit }; return n }
            val above = stitches(at.top + 6 * d); val below = stitches(at.bottom - 6 * d)
            assertTrue("$name: stitches above $above, below $below", above > 10 && kotlin.math.abs(above - below) <= 1)
            fun upright(x: Float): Int { var n = 0; var on = false; for (y in (at.top + 32 * d).toInt()..(at.bottom - 32 * d).toInt()) { val hit = near(b.getPixel(x.toInt(), y)); if (hit && !on) n++; on = hit }; return n }
            val west = upright(at.left + 6 * d); val east = upright(at.right - 6 * d)
            assertTrue("$name: stitches at the left $west, at the right $east", west > 5 && kotlin.math.abs(west - east) <= 1)
            for (x in listOf(at.left + 18 * d, at.right - 18 * d)) for (y in listOf(at.top + 18 * d, at.bottom - 18 * d)) for (o in listOf(-4 * d, 0f, 4 * d)) assertTrue("$name: the sign at $x, $y", near(b.getPixel((x + o).toInt(), (y + o).toInt())))
            assertEquals("$name: the words under the pile", 1, rule.onAllNodes(hasText("Yellow · clockwise", substring = true), useUnmergedTree = true).fetchSemanticsNodes(false).size)
        }
    }
    @Config(qualifiers = "w800dp-h360dp-land-xhdpi", fontScale = 2f) @Test fun lyingDownWithTheLargestLetters() = all("lying-large", listOf(false)) { it in listOf("shades", "shades-two", "shades-six") }
    /** Two dp inside both edges of every seat there is only free cloth: no fan and no number reaches the one beside it, however many cards somebody holds. */
    private fun everybodyKeepsToTheirSeat(where: String) {
        page()
        val seat = Regex(".+, .+, (1 card|\\d+ cards)(, .*)?")
        for (people in 2..6) for (many in listOf(false, true)) for (night in listOf(false, true)) {
            val few = shades(60L + people, 1, 1, seats = people)
            show(if (!many) few else few.with("players" to (0 until people).joinToString(",", "[", "]") { """{"seat":$it,"count":${10 + it},"out":false,"last":false,"catchable":false,"open":[]}""" }), night)
            val name = "seats-$where-$people${if (many) "-many" else ""}${if (night) "-dark" else ""}"; shot(name)
            val b = BitmapFactory.decodeFile("build/shots/nine-$name.png"); val d = rule.density.density
            val table = rule.onNodeWithTag("table", true).fetchSemanticsNode().boundsInRoot
            val seats = rule.onAllNodes(SemanticsMatcher("a seat") { n -> n.config.getOrNull(SemanticsProperties.ContentDescription)?.any(seat::matches) == true }).fetchSemanticsNodes(false).map { it.boundsInRoot }.sortedBy { it.left }
            assertEquals("$name: the others", people - 1, seats.size)
            for ((i, s) in seats.withIndex()) for ((side, x) in listOf("left" to s.left + 2 * d, "right" to s.right - 2 * d)) {
                val from = maxOf(s.top, table.top + 33 * d); val to = s.top + if (table.height < 300 * d) 22 * d else s.height * 0.55f // the fan and the number, below the signs in the corners
                fun light(y: Int) = b.getPixel(x.toInt(), y).let { p -> (p shr 16 and 255) + (p shr 8 and 255) + (p and 255) }
                val covered = (from.toInt()..to.toInt() - 2).count { y -> kotlin.math.abs(light(y) - light(y + 2)) > 60 } // the cloth is even, also in the light of the lamp; whatever lies on it has an edge
                assertEquals("$name: what lies on the $side edge of seat $i", 0, covered)
            }
        }
    }
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun seatsOnTheUsualPhone() = everybodyKeepsToTheirSeat("usual")
    @Config(qualifiers = "w412dp-h892dp-xhdpi", fontScale = 2f) @Test fun seatsOnTheUsualPhoneInTheLargestLetters() = everybodyKeepsToTheirSeat("usual-large")
    @Config(qualifiers = "w360dp-h740dp-xhdpi") @Test fun seatsOnANarrowPhone() = everybodyKeepsToTheirSeat("narrow")
    @Config(qualifiers = "w360dp-h740dp-xhdpi", fontScale = 2f) @Test fun seatsOnANarrowPhoneInTheLargestLetters() = everybodyKeepsToTheirSeat("narrow-large")
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun seatsOnTheSmallestPhone() = everybodyKeepsToTheirSeat("small")
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun seatsOnTheSmallestPhoneInTheLargestLetters() = everybodyKeepsToTheirSeat("small-large")
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun nobodyLiesOnTheSeamOnTheSmallestPhone() = seamIsWhole("small")
    @Config(qualifiers = "w800dp-h360dp-land-xhdpi") @Test fun nobodyLiesOnTheSeamLyingDown() = seamIsWhole("lying")
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun nobodyLiesOnTheSeam() = seamIsWhole("usual")

    // ---- what moves

    private fun moving() { Global.putFloat(ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f); rule.mainClock.autoAdvance = false; page(false) }
    private fun told() { rule.runOnUiThread { Snapshot.sendApplyNotifications() }; rule.waitForIdle() }
    private fun pass(ms: Long) { told(); rule.mainClock.advanceTimeBy(ms); rule.waitForIdle() }
    /** The next answer of the service: its first frame. */
    private fun put(t: Table) { shown = t; told(); rule.mainClock.advanceTimeByFrame(); rule.waitForIdle() }
    /** A film of one act at these moments, and afterwards nothing moves any more. */
    private fun film(name: String, before: Table, t: Table, vararg at: Long, night: Boolean = false) {
        shown = null; pass(100); dark = night; put(before); repeat(6) { pass(1000) }
        put(t); var now = 16L
        for (ms in at) { pass(ms - now); now = ms; shot("$name-at-$ms") }
        rests(name)
    }
    private fun rests(name: String) {
        pass(4_000); shot("$name-rest"); pass(700); shot("$name-later")
        val (a, b) = listOf("rest", "later").map { BitmapFactory.decodeFile("build/shots/nine-$name-$it.png") }
        assertTrue("$name: four seconds later nothing moves", a.sameAs(b)); java.io.File("build/shots/nine-$name-later.png").delete()
    }

    /** The last bead of a row lands, and the weft is shot through it from the side of whoever closed it. When the row opens, the weft slips out. */
    @Config(qualifiers = "w360dp-h640dp-xhdpi") @Test fun aFullRowIsWoven() {
        moving()
        val open = beads(40, board(*low.filter { it.first != 13 }.toTypedArray(), 17 to 0), 17)
        film("weft-mine", open, beads(41, board(*low.toTypedArray(), 17 to 0), 13, ev("drop", 0, """{"col":6,"to":13}""")), 300, 460, 500, 560, 700)
        film("weft-theirs", open.copy(rev = 50), beads(51, board(*low.toTypedArray(), 17 to 0), 13, ev("drop", 1, """{"col":6,"to":13}""")), 1100, 1220, 1300, night = true)
        // Mine is pulled off the foot of thread 3: the beads above come down, the second row opens.
        film("weft-out", beads(60, board(*low.toTypedArray(), 17 to 0), 13), beads(61, board(*(low.filter { it.first != 2 && it.first != 9 } + (2 to 1)).toTypedArray(), 17 to 0), 13, ev("pull", 0, """{"col":2}""")), 200, 340, 420, 640)
    }

    /** Whoever sits down swings in on their tag, and everything rests again. */
    @Config(qualifiers = "w360dp-h640dp-xhdpi") @Test fun whoeverComesSwingsInOnTheirTag() {
        moving(); film("lobby-comes", lobby(3, 4), lobby(4, 4, 1), 50, 110, 200, 400)
    }

    /** The way of the moving piece is sewn as it goes; the seam of the one that is sent back is pulled out. */
    @Config(qualifiers = "w360dp-h640dp-xhdpi") @Test fun theWayIsSewnAsItIsGone() {
        moving()
        val t = ways.getValue("ludo-capture")
        film("homeward-back", t.copy(rev = 10, events = emptyList()), t.copy(rev = 11), 380, 900, 1150, night = true)
    }

    /** The colour runs out from the played card; the stitches turn over with the order. */
    @Config(qualifiers = "w360dp-h640dp-xhdpi") @Test fun theSeamOfTheTableTellsColourAndDirection() {
        moving()
        film("shades-colour", shades(1, 1, 1), shades(2, 1, 2, ev("play", 1, """{"card":${card(59)},"suit":"pachai"}""")), 760, 860, 1100)
        film("shades-order", shades(3, 1, 0), shades(4, -1, 0, ev("play", 1, """{"card":{"id":21,"suit":"neelam","kind":"turn","value":0},"suit":"neelam"}"""), ev("reverse", 1)), 800, 940, 1200, night = true)
    }

    /** Aiming by night. */
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun aimingByNight() {
        moving(); dark = true; put(rose("middle").after); repeat(12) { pass(700) }
        rule.onNodeWithTag("rosewood").performTouchInput { down(center.copy(y = height * 0.86f)); repeat(5) { moveBy(androidx.compose.ui.geometry.Offset(-4f * density, 12f * density)) } }
        pass(300); shot("rosewood-aiming-dark")
        rule.onNodeWithTag("rosewood").performTouchInput { cancel() }
    }

    // ---- what the hand finds

    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun theTagsSayWhoSitsWhere() {
        page(); show(lobby(4, 6, 2, "words"), false)
        fun words(n: SemanticsNode) = n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        val tags = rule.onAllNodes(hasText("Host") or hasText("Here") or hasText("Computer") or hasText("Away")).fetchSemanticsNodes(false).map(::words)
        assertEquals("each tag is one thing to hear", listOf(listOf("You", "Host"), listOf("Contact", "Here"), listOf("Guest", "Computer"), listOf("Computer 4", "Computer")), tags)
        assertEquals("the free ones are said once", 1, rule.onAllNodes(hasText("2 open seats") and hasText("Waiting for someone to join")).fetchSemanticsNodes(false).size)
        val away = rule.onAllNodes(hasText("Remove")).fetchSemanticsNodes(false)
        assertEquals("only what the app plays can be taken away", 2, away.size)
        for (n in away) assertTrue("room for a finger: ${n.size}", n.size.height >= 48 * rule.density.density - 1 && n.size.width >= 48 * rule.density.density)
        rule.runOnUiThread { away[1].config[SemanticsActions.OnClick].action!!.invoke() }; rule.waitForIdle()
        assertEquals(listOf("removeBot" to 3), asked)
        show(lobby(2, 2, 0, "beads", 1), false)
        assertEquals("a guest takes nobody away", 0, rule.onAllNodes(hasText("Remove")).fetchSemanticsNodes(false).size)
        assertEquals("all seats are taken", 0, rule.onAllNodes(hasText("open seat", substring = true)).fetchSemanticsNodes(false).size)
    }

    /** Typing takes away, it moves nothing: every place on the page is where it was. */
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun typingMovesNothing() {
        page()
        for (t in listOf(words(4), fx.hush()[1].second)) {
            show(t, false)
            fun places() = rule.onAllNodes(SemanticsMatcher("is touched") { it.config.getOrNull(SemanticsActions.OnClick) != null }).fetchSemanticsNodes(false).map { it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().joinToString().substringBefore(":") to it.boundsInRoot }
            val before = places(); press("P"); press("A")
            assertEquals(before, places())
        }
    }

    /** By eye a full row is cloth; the beads on it stay what they are, and what is said of the board does not change. */
    @Test fun theLoomSaysTheSameAsBefore() {
        page(); show(rows(), false)
        val said = rule.onAllNodes(hasContentDescription("Beadfall: 7 threads", substring = true)).fetchSemanticsNodes(false).single().config[SemanticsProperties.ContentDescription].single()
        assertTrue(said, said.startsWith("Beadfall: 7 threads of 6 places, filled from the bottom. Thread 1: your circle, Contact's square. "))
        assertFalse("the board is one thing", rule.onAllNodes(hasTestTag("board")).fetchSemanticsNodes(false).isEmpty())
    }
}
