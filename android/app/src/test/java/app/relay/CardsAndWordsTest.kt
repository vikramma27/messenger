package app.relay

import android.provider.Settings.Global
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Duel
import app.relay.core.GameEvent
import app.relay.core.Room as Table
import app.relay.core.Seat
import app.relay.core.Theme
import app.relay.games.EndScore
import app.relay.games.Hushword
import app.relay.games.LocalCallStrip
import app.relay.games.Shades
import app.relay.games.score
import app.relay.ui.AppTheme
import app.relay.ui.Button
import app.relay.ui.LocalHaptics
import app.relay.ui.Say
import app.relay.ui.Shape
import app.relay.ui.TopBar
import app.relay.ui.Type
import app.relay.ui.Ui
import com.github.takahirom.roborazzi.captureScreenRoboImage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Shades with the new cards and Hushword, drawn from hand-written tables as the service sends them: pictures in build/shots/cards. */
@RunWith(RobolectricTestRunner::class)
class CardsAndWordsTest {
    @get:Rule val rule = createComposeRule()

    private val names = listOf("You", "Contact", "Guest", "Computer 4", "Player 5", "Player 6")
    private fun json(s: String): JsonObject = Json.parseToJsonElement(s).jsonObject
    private fun ev(type: String, seat: Int, data: String = "{}") = GameEvent(type, seat, Json.parseToJsonElement(data))
    private fun table(kind: String, rev: Long, game: String, events: List<GameEvent> = emptyList(), seats: Int = 3, done: Boolean = false) = Table(
        "c$rev", kind, "", 0, if (done) "done" else "playing", rev, List(seats) { Seat("a$it", bot = it > 0, online = true) }, 0, 1, 6, 0, twist = true, game = json(game), events = events,
        duels = if (done) listOf(Duel("a1", kind, 5, 3, 0, "wlwwlwlw")) else null,
    )

    // ---- Shades: plain ids 0..107 as in BoardLooksTest; X-ray 108..115, gift 116..119, trade 120..123 (suit = order of the four)
    private val suits = listOf("neelam", "manjal", "pachai", "kaavi")
    private fun card(id: Int): String {
        if (id >= 120) return """{"id":$id,"suit":"${suits[id - 120]}","kind":"trade","value":0}"""
        if (id >= 116) return """{"id":$id,"suit":"${suits[id - 116]}","kind":"gift","value":0}"""
        if (id >= 108) return """{"id":$id,"suit":"${suits[(id - 108) / 2]}","kind":"xray","value":0}"""
        if (id >= 100) return """{"id":$id,"suit":"","kind":"${if (id >= 104) "any4" else "any"}","value":0}"""
        val r = id % 25
        val (k, v) = when { r == 0 -> "num" to 0; r <= 18 -> "num" to (1 + (r - 1) / 2); r <= 20 -> "pause" to 0; r <= 22 -> "turn" to 0; else -> "take2" to 0 }
        return """{"id":$id,"suit":"${suits[id / 25]}","kind":"$k","value":$v}"""
    }
    private val suitName = mapOf("neelam" to "Ink", "manjal" to "Marigold", "pachai" to "Leaf", "kaavi" to "Rose")
    private fun nameOf(id: Int): String {
        val o = json(card(id)); val s = suitName[o["suit"].toString().trim('"')] ?: ""
        return when (o["kind"].toString().trim('"')) {
            "num" -> "$s ${o["value"]}"; "pause" -> "$s Skip"; "turn" -> "$s Turn-around"; "take2" -> "$s Draw two"; "xray" -> "$s X-ray"; "gift" -> "$s Gift"; "trade" -> "$s Trade"
            "any4" -> "Any colour, draw four"; else -> "Any colour"
        }
    }
    private fun vp(seat: Int, count: Int, open: List<Int> = emptyList(), catchable: Boolean = false) =
        """{"seat":$seat,"count":$count,"out":false,"last":${count == 1},"catchable":$catchable,"open":[${open.joinToString(",") { card(it) }}]}"""
    private fun shades(hand: List<Int>, top: Int, legal: String, players: String, suit: String = suits[top / 25 % 4], turn: Int = 0, phase: String = "play", discard: Int = 12, extra: String = "", seenBy: String = "{}") =
        """{"kind":"vannam","turn":$turn,"phase":"$phase","seat":0,"dir":1,"suit":"$suit","top":${card(top)},"drawCount":54,"discardCount":$discard,"twist":true,
        "hand":[${hand.joinToString(",") { card(it) }}],"drawn":-1,"catch":-1,"players":[$players],"legal":[$legal],"result":null,"seenBy":$seenBy$extra}"""
    private fun pl(id: Int, targets: List<Int> = emptyList(), gives: List<Int>? = null) =
        """{"type":"play","card":$id,"leavesOne":false,"targets":[${targets.joinToString(",")}]${gives?.let { g -> ""","gives":[${g.joinToString(",")}]""" } ?: ""}}"""
    private val draw = """,{"type":"draw"}"""
    private val hand8 = listOf(3, 12, 27, 47, 60, 108, 116, 120)

    private fun cards(): List<Pair<String, Table>> = listOf(
        "deal" to table("vannam", 101, shades(listOf(3, 12, 27, 33, 47, 60, 108), 5, pl(3) + draw, vp(0, 7) + "," + vp(1, 7) + "," + vp(2, 7), discard = 1)),
        "turn" to table("vannam", 102, shades(hand8, 9, pl(3) + "," + pl(12) + "," + pl(108, listOf(1, 2)) + "," + pl(116, listOf(1, 2), listOf(3, 12, 27, 47, 60, 108, 120)) + "," + pl(120, listOf(1, 2)) + draw,
            vp(0, 8) + "," + vp(1, 5, listOf(40)) + "," + vp(2, 11), seenBy = """{"12":[1]}"""), listOf(ev("play", 2, """{"card":${card(9)},"suit":"neelam"}"""))),
        "theirs" to table("vannam", 103, shades(hand8, 7, "", vp(0, 8) + "," + vp(1, 6) + "," + vp(2, 11), turn = 1), listOf(ev("play", 0, """{"card":${card(7)},"suit":"neelam"}"""))),
        "xray" to table("vannam", 104, shades(hand8 - 108, 108, pl(3) + draw, vp(0, 7) + "," + vp(1, 5, listOf(40, 66)) + "," + vp(2, 11), turn = 1, suit = "neelam"),
            listOf(ev("play", 0, """{"card":${card(108)},"suit":"neelam"}"""), ev("xray", 0, """{"target":1}"""))),
        "seen" to table("vannam", 105, shades(hand8, 110, "", vp(0, 8) + "," + vp(1, 5) + "," + vp(2, 11), turn = 2, suit = "manjal", seenBy = """{"27":[1]}"""),
            listOf(ev("play", 1, """{"card":${card(110)},"suit":"manjal"}"""), ev("xray", 1, """{"target":0}"""))),
        "gift" to table("vannam", 106, shades(hand8 - 116 - 3, 116, "", vp(0, 6) + "," + vp(1, 6, listOf(3)) + "," + vp(2, 11), turn = 1, suit = "neelam"),
            listOf(ev("play", 0, """{"card":${card(116)},"suit":"neelam"}"""), ev("gift", 0, """{"target":1}"""))),
        "trade" to table("vannam", 107, shades(listOf(1, 2, 3), 121, pl(3) + draw, vp(0, 3) + "," + vp(1, 9) + "," + vp(2, 11), suit = "manjal"),
            listOf(ev("play", 1, """{"card":${card(121)},"suit":"manjal"}"""), ev("trade", 1, """{"target":0}"""))),
        "six" to table("vannam", 108, shades(hand8, 9, pl(3) + "," + pl(108, listOf(1, 2, 3, 4, 5)) + draw,
            vp(0, 8) + "," + vp(1, 2) + "," + vp(2, 5) + "," + vp(3, 9) + "," + vp(4, 14, listOf(70)) + "," + vp(5, 21)), listOf(ev("play", 5, """{"card":${card(9)},"suit":"neelam"}""")), 6),
        "penalty" to table("vannam", 109, shades(hand8 + listOf(70, 71, 80, 90), 104, pl(3) + draw, vp(0, 12) + "," + vp(1, 3) + "," + vp(2, 4), suit = "manjal"),
            listOf(ev("play", 2, """{"card":${card(104)},"suit":"manjal"}"""), ev("penalty", 0, """{"count":4,"reason":"any4"}"""))),
        "won" to table("vannam", 110, shades(emptyList(), 33, "", vp(0, 0) + "," + vp(1, 2) + "," + vp(2, 5), turn = -1, phase = "over", extra = ""","result":{"winner":0,"ranks":[0,1,2],"scores":[0,22,61]}""").replace("\"result\":null,", ""),
            listOf(ev("play", 0, """{"card":${card(33)},"suit":"manjal"}"""), ev("gameOver", 0, """{"ranks":[0,1,2],"scores":[0,22,61]}""")), done = true),
    )

    // ---- Hushword (answer RHYME)
    private fun mk(w: String, answer: String = "rhyme"): String {
        val m = CharArray(5) { '-' }; val left = answer.groupingBy { it }.eachCount().toMutableMap()
        for (i in 0 until 5) if (w[i] == answer[i]) { m[i] = 'g'; left[w[i]] = left.getValue(w[i]) - 1 }
        for (i in 0 until 5) if (m[i] != 'g' && (left[w[i]] ?: 0) > 0) { m[i] = 'y'; left[w[i]] = left.getValue(w[i]) - 1 }
        return String(m)
    }
    private fun row(w: String) = """{"word":"$w","marks":"${mk(w)}"}"""
    private fun mark(w: String) = """{"marks":"${mk(w)}"}"""
    private fun words(rows: String, others: String, extra: String = "", legal: String = """[{"type":"guess"},{"type":"lamp"},{"type":"stop"}]""", phase: String = "play", me: String = """"out":false,"done":false,"found":false""") =
        """{"kind":"words","turn":0,"phase":"$phase","seat":0,"twist":true,"tries":8,"par":6,
           "players":[{"seat":0,$me,"used":${rows.count { it == '{' }},"rows":[$rows]}$others],"legal":$legal $extra}"""
    private val two = """,{"seat":1,"out":false,"done":false,"found":false,"used":2,"rows":[${mark("salty")},${mark("hello")}]},
                         {"seat":2,"out":false,"done":true,"found":true,"used":3,"rows":[${mark("story")},${mark("rhino")},${mark("rhyme")}]}"""
    private val r3 = listOf(row("crane"), row("merry"), row("hymns")).joinToString(",")
    private fun hush(): List<Pair<String, Table>> = listOf(
        "start" to table("words", 201, words("", two.replace(Regex("\"rows\":\\[[^\\]]*\\]"), "\"rows\":[]"), ""","fit":2315,"lamp":true""")),
        "middle" to table("words", 202, words(r3, two, ""","fit":37,"lamp":true"""), listOf(ev("guess", 0, """{"row":2,"marks":"${mk("hymns")}"}"""), ev("found", 2, """{"used":3}"""))),
        "theirs" to table("words", 203, words(r3, two.replace("\"used\":2,\"rows\":[", "\"used\":3,\"rows\":[${mark("rhino")},"), ""","fit":37,"lamp":true"""), listOf(ev("guess", 1, """{"row":2}"""))),
        "extra" to table("words", 204, words(listOf(r3, row("rhino"), row("thyme"), row("chyme")).joinToString(","), two, ""","fit":2,"lamp":true""")),
        "found" to table("words", 205, words("$r3,${row("rhyme")}", two, ""","answer":"rhyme"""", "[]", me = """"out":false,"done":true,"found":true"""), listOf(ev("guess", 0, """{"row":3,"marks":"ggggg"}"""), ev("found", 0, """{"used":4}"""))),
    )

    private var shown by mutableStateOf<Pair<Table, Boolean>?>(null)
    private val sent = ArrayList<String>()
    private var waits by mutableStateOf(false) // something of this phone is still on its way to the service

    @Composable
    private fun Stage(still: Boolean) {
        val (t, dark) = shown ?: return
        AppTheme(if (dark) Theme.DARK else Theme.LIGHT, 1f, still) {
            CompositionLocalProvider(LocalHaptics provides false) {
                Column(Modifier.fillMaxSize().background(Ui.c.bg)) {
                    TopBar(if (t.kind == "words") "Hushword" else "Shades", {})
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        val header: @Composable () -> Unit = {
                            // The page's result card as people see it: the score with Contact turning over, and Play again.
                            if (t.status == "done") Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                                t.duels?.firstOrNull()?.let { EndScore(t, "Contact", it.score()) }
                                Button("Play again") {}
                            }
                        }
                        val send: (JsonObject) -> Unit = { sent += it.toString() }
                        if (t.kind == "words") Hushword(t, names, waits, send, header, hints = true) else Shades(t, names, false, send, header)
                    }
                }
            }
        }
    }

    private fun show(t: Table, dark: Boolean = false) { shown = null; rule.waitForIdle(); shown = t to dark; rule.waitForIdle() }
    private fun nodes(m: SemanticsMatcher, raw: Boolean = true) = rule.onAllNodes(m, useUnmergedTree = raw).fetchSemanticsNodes(false)
    private fun press(name: String, exact: Boolean = false) {
        val n = nodes((if (exact) hasText(name) else hasText(name, substring = true) or hasContentDescription(name, substring = true)) and SemanticsMatcher("can be tapped") { it.config.getOrNull(SemanticsActions.OnClick) != null && it.config.getOrNull(SemanticsProperties.Disabled) == null }, raw = !exact)
        assertTrue("nothing to press: $name. There is: ${said()}", n.isNotEmpty())
        rule.runOnUiThread { n.first().config[SemanticsActions.OnClick].action?.invoke() }
        rule.waitForIdle()
    }
    private fun said(): List<String> = nodes(SemanticsMatcher("any") { true }).flatMap { n -> n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } }
    private fun has(text: String) = said().any { text in it }
    private fun shoot(dir: String, set: List<Pair<String, Table>>, themes: List<Boolean> = listOf(false, true), steps: Map<String, List<String>> = emptyMap()) {
        rule.setContent { Stage(true) }
        for ((state, t) in set) for (dark in themes) {
            show(t, dark)
            steps[state].orEmpty().forEach { press(it) }
            captureScreenRoboImage("build/shots/cards/$dir-${if (t.kind == "words") "hush" else "shades"}-$state${if (dark) "-dark" else ""}.png")
        }
    }
    private val picks = mapOf("turn" to listOf("Ink X-ray, can be played"))

    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun phone() { shoot("phone", cards() + hush(), steps = picks) }

    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    @Test fun small() = shoot("small", cards() + hush(), listOf(false))

    @Config(qualifiers = "w640dp-h360dp-xhdpi")
    @Test fun landscape() = shoot("land", cards().filterIndexed { i, _ -> i in setOf(1, 7, 9) } + hush().filterIndexed { i, _ -> i in setOf(1, 4) }, listOf(false, true))

    @Config(qualifiers = "w1280dp-h800dp-mdpi")
    @Test fun tablet() = shoot("tablet", cards().filterIndexed { i, _ -> i in setOf(1, 7) } + hush().filterIndexed { i, _ -> i in setOf(1, 3) })

    @Config(qualifiers = "w412dp-h892dp-xhdpi", fontScale = 2f)
    @Test fun largeText() = shoot("large", cards().filterIndexed { i, _ -> i in setOf(1, 7) } + hush().filterIndexed { i, _ -> i in setOf(1, 3) }, listOf(false))

    // ---- the still stage: nothing changes its place on my turn, on another's, or while a move plays

    private fun stays(set: List<Pair<String, Table>>) {
        rule.setContent { Stage(false) }
        var first: List<Rect>? = null
        for ((state, t) in set) for (ms in listOf(0L, 300L, 900L, 3000L)) {
            shown = t to false
            rule.mainClock.advanceTimeBy(ms); rule.waitForIdle()
            val now = listOf("board", "controls", "status").map { rule.onNodeWithTag(it, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot }
            if (first == null) first = now else assertEquals("${t.kind} $state at $ms ms", first, now)
        }
    }
    private fun playing(list: List<Pair<String, Table>>) = list.filter { it.first != "won" && it.first != "found" }

    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    @Test fun shadesStaysSmall() = stays(playing(cards()))
    @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    @Test fun shadesStaysTall() = stays(playing(cards()))
    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    @Test fun hushStaysSmall() = stays(playing(hush()))
    @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    @Test fun hushStaysTall() = stays(playing(hush()))

    // ---- the others' hands, and the new cards

    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun othersShowTheirCards() {
        rule.setContent { Stage(true) }
        show(cards().toMap().getValue("six"))
        for ((who, n) in listOf("Contact" to 2, "Guest" to 5, "Computer 4" to 9, "Player 5" to 14, "Player 6" to 21)) assertTrue("$who holds $n: ${said()}", has("$who, ") && said().any { it.startsWith("$who, ") && "$n cards" in it })
        assertTrue("the card I know in a hand is said: ${said()}", said().any { it.startsWith("Player 5, ") && "you know ${nameOf(70)}" in it })
        show(cards().toMap().getValue("turn"))
        assertTrue("my card that Contact knows carries the eye: ${said()}", said().any { it.startsWith(nameOf(12)) && "known to Contact" in it })
    }

    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun xrayGiftAndTradeChooseAPerson() {
        rule.setContent { Stage(true) }
        val turn = cards().toMap().getValue("turn")
        // X-ray: the seats light up; choosing one plays the card at that person.
        show(turn); sent.clear()
        press("Ink X-ray, can be played")
        assertTrue("seats offered: ${said()}", has("Choose Contact") && has("Choose Guest"))
        assertTrue(sent.isEmpty())
        press("Choose Guest")
        assertTrue("sent: $sent", sent.single().let { "\"card\":108" in it && "\"target\":2" in it && "give" !in it })
        // Gift: first the person, then the card, with a way back.
        show(turn); sent.clear()
        press("Ink Gift, can be played")
        press("Choose Contact")
        assertTrue("asks for the card: ${said()}", has("Which card do you give contact") || has("Which card do you give Contact"))
        press("Back", exact = true)
        assertTrue("back to the person: ${said()}", has("Choose Contact") && has("Choose Guest"))
        press("Choose Contact")
        press("${nameOf(27)}, can be given")
        assertTrue("sent: $sent", sent.single().let { "\"card\":116" in it && "\"target\":1" in it && "\"give\":27" in it })
        // Trade.
        show(turn); sent.clear()
        press("Ink Trade, can be played")
        press("Choose Contact")
        assertTrue("sent: $sent", sent.single().let { "\"card\":120" in it && "\"target\":1" in it })
        // With two at the table there is no question who.
        val twoSeats = table("vannam", 120, shades(hand8, 9, pl(108, listOf(1)) + draw, vp(0, 8) + "," + vp(1, 5)), seats = 2)
        show(twoSeats); sent.clear()
        press("Ink X-ray, can be played")
        assertTrue("sent at once: $sent", sent.single().let { "\"card\":108" in it && "\"target\":1" in it })
    }

    /** What the view does not contain is never drawn nor said: not at rest, not while a move plays. */
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun hiddenStaysHidden() {
        Global.putFloat(ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f)
        rule.mainClock.autoAdvance = false
        rule.setContent { Stage(false) }
        val all = (0 until 124).filter { it < 100 || it >= 108 }.map(::nameOf).toSet()
        for ((state, t) in cards()) {
            val g = t.game!!
            val known = (g["hand"].toString() + g["top"].toString() + g["players"].toString() + t.events.toString())
            val allowed = (0 until 124).filter { it < 100 || it >= 108 }.filter { id -> Regex("\"id\":$id[,}]").containsMatchIn(known) }.map(::nameOf).toSet()
            shown = null; rule.mainClock.advanceTimeByFrame(); rule.waitForIdle(); shown = t to false
            for (ms in listOf(16L, 400L, 900L, 3000L)) {
                rule.mainClock.advanceTimeBy(ms); rule.waitForIdle()
                val words = said()
                for (n in all - allowed) assertFalse("$state at $ms ms says $n, which the view does not show: $words", words.any { w -> Regex(Regex.escape(n) + "(?![0-9])").containsMatchIn(w) })
            }
        }
    }

    /** Moments half way: the opening, the ray across a hand, a gift in the air, a trade, the finale; a guess turning, a found word. */
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun moments() {
        Global.putFloat(ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f)
        rule.mainClock.autoAdvance = false
        rule.setContent { Stage(false) }
        val v = cards().toMap(); val h = hush().toMap()
        shown = v.getValue("theirs") to false
        repeat(3) { rule.mainClock.advanceTimeBy(500); rule.waitForIdle() }
        val list = listOf(
            Triple("deal-open", v.getValue("deal"), 600L), Triple("deal-dark", v.getValue("deal"), 1600L), Triple("deal-run", v.getValue("deal"), 2400L), Triple("deal-flip", v.getValue("deal"), 3400L),
            Triple("play", v.getValue("theirs"), 420L), Triple("xray-ray", v.getValue("xray"), 900L), Triple("xray-open", v.getValue("xray"), 1700L),
            Triple("seen-ray", v.getValue("seen"), 1100L), Triple("gift-air", v.getValue("gift"), 900L), Triple("trade-air", v.getValue("trade"), 900L),
            Triple("penalty", v.getValue("penalty"), 1100L), Triple("handover", v.getValue("theirs"), 980L), Triple("won", v.getValue("won"), 1300L),
            Triple("hush-turning", h.getValue("middle"), 400L), Triple("hush-found", h.getValue("found"), 1600L), Triple("hush-theirs", h.getValue("theirs"), 400L),
        )
        for ((state, t, at) in list) {
            shown = null
            rule.mainClock.advanceTimeBy(100); rule.waitForIdle()
            shown = t to false
            rule.mainClock.advanceTimeByFrame(); rule.waitForIdle()
            rule.mainClock.advanceTimeBy(at); rule.waitForIdle()
            captureScreenRoboImage("build/shots/cards/moment-$state.png")
        }
    }

    /** On a phone that lies down, under its bars and the line of news, also with the offer to call: no key of Hushword is cut. */
    @Config(qualifiers = "w780dp-h360dp-land-xhdpi") @Test fun theKeysStayWholeLyingDown() = keysUnderBars("real", 34f)
    @Config(qualifiers = "w780dp-h360dp-land-xhdpi", fontScale = 2f) @Test fun theKeysStayWholeLyingDownWithTheLargestText() = keysUnderBars("real-large", 27f)

    /** Texts that do not stand there to their end. */
    private fun cut() = nodes(SemanticsMatcher("has text") { it.config.getOrNull(SemanticsActions.GetTextLayoutResult) != null }).filter { it.size.width > 0 && it.size.height > 0 }.mapNotNull { n ->
        val l = ArrayList<androidx.compose.ui.text.TextLayoutResult>().also { n.config[SemanticsActions.GetTextLayoutResult].action?.invoke(it) }.firstOrNull()
        l?.takeIf { it.lineCount > 0 && it.isLineEllipsized(it.lineCount - 1) }?.layoutInput?.text?.text
    }
    private fun sizeOf(text: String) = nodes(hasText(text)).firstNotNullOf { n -> ArrayList<androidx.compose.ui.text.TextLayoutResult>().also { l -> n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(l) }.firstOrNull() }.layoutInput.style.fontSize

    /** The words between the sixth row and extra time: as much room as they need at least, on any board, and no row leaves the board for it. */
    @Test fun theWordsOfExtraTimeStandBetweenTheRows() {
        for (w in 180..700 step 40) for (h in 150..900 step 10) {
            val g = app.relay.games.WordGeo(androidx.compose.ui.geometry.Size(w.toFloat(), h.toFloat()), 8, 6, 64f, 19f); val what = "$w x $h, a letter of ${g.u}"
            assertTrue(what, g.y(6) - (g.y(5) + g.u) >= 18.9f)
            assertTrue("$what: all rows are on the board", g.beam >= -0.5f && g.end(8) <= h + 0.5f)
            assertTrue(what, g.u >= 12f)
            if (h >= 190 && w >= 260) assertTrue(what, g.u >= 16f)
        }
    }

    private fun keysUnderBars(name: String, least: Float) {
        var offer by mutableStateOf(false)
        rule.setContent { Box(Modifier.fillMaxSize().padding(top = 64.dp, bottom = 24.dp)) { CompositionLocalProvider(LocalCallStrip provides if (offer) theOffer else null) { Stage(true) } } }
        for (o in listOf(false, true)) {
            offer = o; show(hush().toMap().getValue("middle")); captureScreenRoboImage("build/shots/cards/hush-$name-$o.png")
            assertEquals("$name, offer $o", emptyList<String>(), halfKeys(nodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Button), false), rule.density.density, least))
            assertEquals("$name, offer $o: nothing is cut", emptyList<String>(), cut())
            assertEquals("$name, offer $o: names side by side have one size", sizeOf("Contact"), sizeOf("Guest"))
        }
    }

    /** The reveal of today's game as a row of moments: a guess of one's own, and the one that is the word. */
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun aRevealMomentByMoment() {
        Global.putFloat(ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f)
        rule.mainClock.autoAdvance = false
        rule.setContent { Stage(false) }
        val h = hush().toMap()
        shown = h.getValue("middle") to false
        repeat(3) { rule.mainClock.advanceTimeBy(500); rule.waitForIdle() }
        for ((state, at) in listOf("middle" to listOf(150L, 450L, 700L, 950L, 1300L), "found" to listOf(700L, 1300L, 1750L, 2150L, 2600L, 3200L))) {
            shown = null; rule.mainClock.advanceTimeBy(100); rule.waitForIdle()
            shown = h.getValue(state) to false; rule.mainClock.advanceTimeByFrame(); rule.waitForIdle()
            var now = 0L
            for (ms in at) { rule.mainClock.advanceTimeBy(ms - now); rule.waitForIdle(); now = ms; captureScreenRoboImage("build/shots/cards/hush-reveal-$state-$ms.png") }
        }
    }

    /**
     * Quick typing never loses a letter: each key counts when the finger lands, while room updates arrive between down and up,
     * and when a second finger lands before the first is up. Ten letters: STONE one by one, five deletes, CRANE in pairs.
     */
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun quickLettersAreNeverLost() {
        rule.setContent { Stage(false) }
        val base = hush().toMap().getValue("middle")
        var rev = base.rev
        show(base)
        rule.mainClock.advanceTimeBy(3000); rule.waitForIdle()
        fun key(name: String) = rule.onAllNodes(hasContentDescription(name) and hasClickAction()).fetchSemanticsNodes().first().boundsInRoot.center
        fun update() { rev += 1; shown = base.copy(rev = rev) to false; rule.mainClock.advanceTimeByFrame(); rule.waitForIdle() }
        fun typing() = said().firstOrNull { "typing:" in it }.orEmpty()
        for (ch in "STONE") {
            val at = key("$ch")
            rule.onRoot().performTouchInput { down(at) }
            update() // the room changes while the finger is still down
            rule.onRoot().performTouchInput { up() }
            rule.mainClock.advanceTimeBy(150); rule.waitForIdle()
        }
        assertTrue("five letters at 0.15 s each, with updates between: ${typing()}", "S T O N E" in typing())
        repeat(5) { val at = key("Delete the last letter"); rule.onRoot().performTouchInput { down(at) }; update(); rule.onRoot().performTouchInput { up() } }
        assertTrue("all deleted: ${typing()}", "nothing yet" in typing())
        // Two fingers: the next lands before the last is up.
        val word = "CRANE"
        rule.onRoot().performTouchInput { down(0, key("C")) }
        for (i in 1 until word.length) {
            val at = key("${word[i]}")
            rule.onRoot().performTouchInput { down(i % 2, at) }
            update()
            rule.onRoot().performTouchInput { up((i - 1) % 2) }
        }
        rule.onRoot().performTouchInput { up((word.length - 1) % 2) }
        rule.waitForIdle()
        assertTrue("overlapping fingers: ${typing()}", "C R A N E" in typing())
    }

    /** When the result is there, the board's last words and its keys step back: they shone through between the cards of the result. */
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun theResultStandsAlone() {
        rule.setContent { Stage(false) }
        show(cards().toMap().getValue("deal")); rule.mainClock.advanceTimeBy(4000); rule.waitForIdle()
        assertTrue("the keys are there while it is played: ${said()}", has("Draw a card"))
        show(cards().toMap().getValue("won")); rule.mainClock.advanceTimeBy(6000); rule.waitForIdle()
        captureScreenRoboImage("build/shots/cards-won-alone.png")
        // As a screen reader finds it: the raw tree also holds what was taken out of sight on purpose.
        val all = nodes(SemanticsMatcher("any") { true }, raw = false).flatMap { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } }
        assertTrue("the result is there: $all", all.any { it == "You won" } && all.any { it == "Play again" })
        assertTrue("under the result there is still: ${all.filter { it == "Game over" || it == "Draw a card" }}", all.none { it == "Game over" || it == "Draw a card" })
    }

    /** Seen on a virtual phone: the word that was sent vanished from its row until the service had answered, on a slow line for seconds. */
    @Config(qualifiers = "w384dp-h832dp-xhdpi") @Test fun theSentWordStaysInItsRowUntilTheAnswerComes() {
        rule.setContent { Stage(true) }
        show(hush().toMap().getValue("start"))
        fun key(name: String) { val n = rule.onAllNodes(hasContentDescription(name) and hasClickAction()).fetchSemanticsNodes().first(); rule.runOnUiThread { n.config[SemanticsActions.OnClick].action?.invoke() }; rule.waitForIdle() }
        "STONE".forEach { key("$it") }; key("Send the guess"); waits = true; rule.waitForIdle()
        captureScreenRoboImage("build/shots/cards/phone-hush-sent.png")
        assertTrue("it went out: $sent", sent.any { "stone" in it })
        assertTrue("the word stands in its row: ${said()}", said().any { "Row 1, S T O N E: on its way." in it })
        key("L"); assertTrue("the next one can be typed meanwhile: ${said()}", said().any { "Row 1, typing: L." in it } && said().none { "on its way" in it })
    }

    /** Seen on a virtual phone after both had given up: pieces of the empty rows and half of "Gave up" looked out between the cards of the result. */
    @Config(qualifiers = "w384dp-h832dp-xhdpi") @Test fun nobodyFoundTheWordAndTheLoomStepsBack() = loomStepsBack("phone")
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun nobodyFoundTheWordOnTheSmallestPhone() = loomStepsBack("small")
    @Config(qualifiers = "w832dp-h384dp-land-xhdpi") @Test fun nobodyFoundTheWordLyingDown() = loomStepsBack("land")
    private fun loomStepsBack(name: String) {
        rule.setContent { Stage(true) }
        val over = """,{"seat":1,"out":false,"done":true,"found":false,"used":0,"rows":[]}"""
        show(table("words", 206, words(row("crane"), over, ""","answer":"snoop","result":{"winner":-1,"ranks":[0,0],"places":[1,1]}""", "[]", "over", """"out":false,"done":true,"found":false"""), listOf(ev("gameOver", -1)), 2, done = true))
        captureScreenRoboImage("build/shots/cards/$name-hush-nobody.png")
        assertTrue("the result tells the word: ${said()}", has("The word was") && has("Play again"))
        assertEquals("nothing of the loom looks out between the cards: ${said()}", emptyList<String>(), said().filter { it == "Gave up" || it == "Row 1" || it.startsWith("Your cloth:") })
    }

    /**
     * The host's board opens while the start is still on its way. The key for sending kept that first moment for ever, under a finger only
     * (a screen reader's click was right), so the host's first guess waited for a guess that did not exist.
     */
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun aGuessGoesOutUnderTheFingerAfterABusyMoment() {
        rule.setContent { Stage(false) }
        waits = true
        show(hush().toMap().getValue("start"))
        rule.mainClock.advanceTimeBy(4000); rule.waitForIdle()
        fun touch(name: String) {
            val at = rule.onAllNodes(hasContentDescription(name) and hasClickAction()).fetchSemanticsNodes().first().boundsInRoot.center
            rule.onRoot().performTouchInput { down(at); up() }
            rule.mainClock.advanceTimeBy(150); rule.waitForIdle()
        }
        fun type(w: String) = w.forEach { touch("$it") }
        fun guesses() = sent.filter { "\"guess\"" in it }.map { it.substringAfter("\"word\":\"").substringBefore('"') }
        fun quiet(on: Boolean) { waits = !on; rule.mainClock.advanceTimeBy(150); rule.waitForIdle() }

        quiet(true); type("STONE"); touch("Send the guess")
        assertEquals("typed and sent after the start was through: ${said()}", listOf("stone"), guesses())
        quiet(false); type("CRANE"); quiet(true); touch("Send the guess")
        assertEquals("typed during a busy moment, sent after it: ${said()}", listOf("stone", "crane"), guesses())
        quiet(false); type("LIGHT"); touch("Send the guess")
        assertEquals("kept while the last one is on its way", listOf("stone", "crane"), guesses())
        quiet(true)
        assertEquals("and sent by itself: ${said()}", listOf("stone", "crane", "light"), guesses())
    }
}

private val theOffer: @Composable () -> Unit = { Say("Talk while you play", Type.caption) }
