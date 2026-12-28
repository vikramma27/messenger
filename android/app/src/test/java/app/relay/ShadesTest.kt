package app.relay

import android.provider.Settings.Global
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.relay.core.GameEvent
import app.relay.core.Seat
import app.relay.core.Theme
import app.relay.games.CardBack
import app.relay.games.CardFace
import app.relay.games.LocalHere
import app.relay.games.LocalTell
import app.relay.games.Pace
import app.relay.games.PlayCard
import app.relay.games.Shades
import app.relay.games.figure
import app.relay.games.shadesFirst
import app.relay.games.shadesRules
import app.relay.games.shadesScript
import app.relay.games.suit
import app.relay.games.suitNames
import app.relay.ui.AppTheme
import app.relay.ui.CardDye
import app.relay.ui.Day
import app.relay.ui.LocalHaptics
import app.relay.ui.Night
import app.relay.ui.TopBar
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
import kotlin.math.cbrt
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import app.relay.core.Room as Table

/** Shades: its cards and colours, and turns that run by themselves as a phone shows them. Pictures in build/shots/shades. */
@RunWith(RobolectricTestRunner::class)
class ShadesTest {
    @get:Rule val rule = createComposeRule()

    private val names = listOf("You", "Contact", "Guest", "Player", "Computer 5", "Computer 6")
    private fun json(s: String): JsonObject = Json.parseToJsonElement(s).jsonObject
    private fun ev(type: String, seat: Int, data: String = "{}") = GameEvent(type, seat, Json.parseToJsonElement(data))

    // ids as the service has them: suit s owns s*25..s*25+24 (0; 1..18 the numbers; skip 19, 20; reverse 21, 22; draw two 23, 24); 100..103 wild, 104..107 wild draw four
    private val suits = listOf("neelam", "manjal", "pachai", "kaavi")
    private fun play(id: Int): PlayCard {
        if (id >= 120) return PlayCard(id, suits[id - 120], "trade", 0)
        if (id >= 116) return PlayCard(id, suits[id - 116], "gift", 0)
        if (id >= 108) return PlayCard(id, suits[(id - 108) / 2], "xray", 0)
        if (id >= 100) return PlayCard(id, "", if (id >= 104) "any4" else "any", 0)
        val r = id % 25
        return when { r == 0 -> PlayCard(id, suits[id / 25], "num", 0); r <= 18 -> PlayCard(id, suits[id / 25], "num", 1 + (r - 1) / 2); else -> PlayCard(id, suits[id / 25], listOf("pause", "turn", "take2")[(r - 19) / 2], 0) }
    }
    private fun card(id: Int) = play(id).let { """{"id":$id,"suit":"${it.suit}","kind":"${it.kind}","value":${it.value}}""" }
    private fun seats(vararg count: Int, catchable: Int = -1) = count.mapIndexed { i, n -> """{"seat":$i,"count":$n,"out":false,"last":${n == 1},"catchable":${i == catchable}}""" }.joinToString(",")
    private fun plays(vararg ids: Int, last: Boolean = false) = ids.map { """{"type":"play","card":$it,"leavesOne":$last${if (it in 100..107) ""","suits":["neelam","manjal","pachai","kaavi"]""" else ""}}""" }
    private fun table(
        rev: Long, hand: List<Int>, top: Int, players: String, legal: List<String> = emptyList(), events: List<GameEvent> = emptyList(), turn: Int = 0, soon: String = "", drawn: Int = -1, suit: String = suits[top / 25 % 4],
        dir: Int = 1, catch: Int = -1, settles: Long = 0, discard: Int = 12, id: String = "s$rev",
    ) = Table(
        id, "vannam", "", 0, "playing", rev, List(players.split("\"seat\"").size - 1) { Seat("a$it", bot = it > 3, online = true) }, 0, 1, 6, 0, events = events, settlesIn = settles,
        game = json(
            """{"kind":"vannam","turn":$turn,"phase":"${if (drawn >= 0) "drawn" else "play"}","seat":0,"dir":$dir,"suit":"$suit","top":${card(top)},"drawCount":54,"discardCount":$discard,"soon":"$soon",
            "hand":[${hand.joinToString(",") { card(it) }}],"drawn":$drawn,"catch":$catch,"players":[$players],"legal":[${legal.joinToString(",")}],"result":null}""",
        ),
    )
    private val draw = listOf("""{"type":"draw"}""")
    private val ten = listOf(9, 24, 30, 45, 58, 72, 80, 97, 101, 104)

    /** One table for every moment that is worth a look. */
    private fun scenes(people: Int = 3): List<Pair<String, Table>> {
        fun s(mine: Int, second: Int = 4) = seats(*IntArray(people) { if (it == 0) mine else if (it == 1) second else 2 + it }, catchable = if (second == 1) 1 else -1)
        val hand = listOf(3, 12, 31, 47, 60, 101)
        return listOf(
            "turn" to table(1, hand, 9, s(6), plays(3, 12, 101) + draw, listOf(ev("play", people - 1, """{"card":${card(9)},"suit":"neelam"}"""))),
            "ten" to table(2, ten, 83, s(10), plays(80, 97, 101) + draw),
            "nothing" to table(3, listOf(31, 47, 60), 9, s(3), draw, listOf(ev("play", 1, """{"card":${card(9)},"suit":"neelam"}""")), soon = "draw", settles = 1100),
            "offer" to table(4, listOf(31, 47, 60, 12), 9, s(4), plays(12) + """{"type":"pass"}""", listOf(ev("draw", 0, """{"count":1,"auto":"none"}""")), soon = "keep", drawn = 12, settles = 5000),
            "theirs" to table(5, hand, 38, s(6), events = listOf(ev("draw", 0, """{"count":1,"auto":"none"}"""), ev("pass", 0, """{"auto":"none"}""")), turn = 1),
            "wild" to table(6, hand, 100, s(6), plays(3, 12, 101) + draw, listOf(ev("play", people - 1, """{"card":${card(100)},"suit":"kaavi"}""")), suit = "kaavi"),
            "last" to table(7, listOf(3, 47), 9, s(2), plays(3, last = true) + draw),
            "catch" to table(8, hand, 30, s(6, 1), listOf("""{"type":"catch","seat":1}"""), listOf(ev("play", 1, """{"card":${card(30)},"suit":"manjal"}""")), turn = if (people > 2) 2 else 1, catch = 1),
        )
    }

    private var shown by mutableStateOf<Pair<Table, Boolean>?>(null)
    private var first by mutableStateOf(false)
    private val sent = ArrayList<String>()
    private val told = ArrayList<String>()

    @Composable private fun Stage(still: Boolean) {
        val (t, dark) = shown ?: return
        AppTheme(if (dark) Theme.DARK else Theme.LIGHT, 1f, still) {
            CompositionLocalProvider(LocalHaptics provides false, LocalHere provides t.seats!!.indices.toList(), LocalTell provides { w, v -> told += "$w $v" }) {
                Column(Modifier.fillMaxSize().background(Ui.c.bg)) {
                    TopBar("Shades", {})
                    Box(Modifier.weight(1f).fillMaxWidth()) { Shades(t, names, false, { sent += it.toString() }, {}, first) { first = false } }
                }
            }
        }
    }
    private fun show(t: Table, dark: Boolean = false) { shown = null; rule.waitForIdle(); shown = t to dark; rule.waitForIdle() }
    private fun shot(name: String) = captureScreenRoboImage("build/shots/shades/$name.png")
    private fun words(): List<String> = rule.onAllNodes(SemanticsMatcher("any") { true }, useUnmergedTree = true).fetchSemanticsNodes(false)
        .flatMap { n -> n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } }
    private fun press(name: String, exact: Boolean = false) {
        val n = rule.onAllNodes(SemanticsMatcher("can be tapped: $name") { n ->
            n.config.getOrNull(SemanticsActions.OnClick) != null && (n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }).any { if (exact) it == name else name in it }
        }).fetchSemanticsNodes(false)
        assertTrue("nothing to press: $name in ${words()}", n.isNotEmpty())
        rule.runOnUiThread { n.first().config[SemanticsActions.OnClick].action?.invoke() }
        rule.waitForIdle()
    }

    // ---- colours

    private fun lin(c: Color) = floatArrayOf(c.red, c.green, c.blue).map { if (it <= 0.04045f) it / 12.92f else Math.pow((it + 0.055) / 1.055, 2.4).toFloat() }
    private fun bright(c: Color) = lin(c).let { 0.2126f * it[0] + 0.7152f * it[1] + 0.0722f * it[2] }
    private fun contrast(a: Color, b: Color) = (max(bright(a), bright(b)) + 0.05f) / (min(bright(a), bright(b)) + 0.05f)
    /** How the three kinds of weak colour sight see a colour (Machado and others, 2009, at full strength). */
    private val sights = mapOf(
        "everybody" to listOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f),
        "weak for red" to listOf(0.152286f, 1.052583f, -0.204868f, 0.114503f, 0.786281f, 0.099216f, -0.003882f, -0.048116f, 1.051998f),
        "weak for green" to listOf(0.367322f, 0.860646f, -0.227968f, 0.280085f, 0.672501f, 0.047413f, -0.011820f, 0.042940f, 0.968881f),
        "weak for blue" to listOf(1.255528f, -0.076749f, -0.178779f, -0.078411f, 0.930809f, 0.147602f, 0.004733f, 0.691367f, 0.303900f),
    )
    private fun lab(c: Color, sight: List<Float>): FloatArray {
        val l = lin(c); val s = List(3) { i -> (sight[3 * i] * l[0] + sight[3 * i + 1] * l[1] + sight[3 * i + 2] * l[2]).coerceIn(0f, 1f) }
        fun f(t: Float) = if (t > 0.008856f) cbrt(t) else 7.787f * t + 16f / 116f
        val x = f((0.4124f * s[0] + 0.3576f * s[1] + 0.1805f * s[2]) / 0.9505f); val y = f(0.2126f * s[0] + 0.7152f * s[1] + 0.0722f * s[2]); val z = f((0.0193f * s[0] + 0.1192f * s[1] + 0.9505f * s[2]) / 1.089f)
        return floatArrayOf(116 * y - 16, 500 * (x - y), 200 * (y - z))
    }
    private fun apart(a: Color, b: Color, sight: List<Float>): Float { val p = lab(a, sight); val q = lab(b, sight); return hypot(hypot(p[0] - q[0], p[1] - q[1]), p[2] - q[2]) }

    @Test fun theFourColoursAreFarApartForEveryEyeByDayAndByNight() {
        for ((time, dye) in listOf("day" to Day.cards, "night" to Night.cards)) {
            val all = (-1..3).map { (suitNames.getOrNull(it) ?: "Black") to dye.suit(it) }
            for ((who, sight) in sights) for (i in all.indices) for (j in 0 until i) {
                val d = apart(all[i].second, all[j].second, sight); val least = if (who == "everybody") 60f else 25f
                assertTrue("$time, $who: ${all[i].first} and ${all[j].first} are $d apart", d >= least)
            }
            for (i in -1..3) assertTrue("$time: the figure on ${suitNames.getOrNull(i)}: ${contrast(dye.suit(i), dye.figure(i))}", contrast(dye.suit(i), dye.figure(i)) >= 3.2f)
            assertTrue("$time: words on the table", contrast(dye.table, dye.onTable) >= 7f)
        }
    }

    /** The table is quiet: every coloured card is more colourful than it by far. */
    @Test fun theCardsAreTheBrightestThingOnTheTable() {
        fun colourful(c: Color) = lab(c, sights.getValue("everybody")).let { hypot(it[1], it[2]) }
        for (dye: CardDye in listOf(Day.cards, Night.cards)) for (i in 0..3) assertTrue("${suitNames[i]}: ${colourful(dye.suit(i))} against ${colourful(dye.table)}", colourful(dye.suit(i)) > 4 * colourful(dye.table))
    }

    @Test fun everyCardHasTheNameThatEverybodyUses() {
        assertEquals(listOf("Blue 0", "Blue 1", "Blue 9", "Blue Skip", "Blue Reverse", "Blue Draw two"), listOf(0, 1, 18, 19, 21, 23).map { play(it).name })
        assertEquals(listOf("Yellow 5", "Green 5", "Red 5", "Wild", "Wild draw four"), listOf(34, 59, 84, 100, 104).map { play(it).name })
        assertEquals(listOf("Blue X-ray", "Yellow Gift", "Red Trade"), listOf(108, 117, 123).map { play(it).name })
        val said = (shadesRules(true) + shadesFirst).joinToString(" ")
        for (old in listOf("Marigold", "Leaf", "Rose", "Turn-around", "Any colour", "Draw a card", "Pass")) assertFalse("$old is not said any more", old in said)
        assertTrue("the new cards are explained only where they are", shadesRules(false).none { "X-ray" in it || "Gift" in it || "Trade" in it })
    }

    // ---- time

    /** The same numbers stand in cloud/test/vannam.test.ts: the service draws a card only after the last one has been seen to land. */
    @Test fun thePhonesAndTheServiceCountTheSameTime() {
        assertEquals(listOf(3900L, 660L, 360L, 240L, 600L, 460L, 130L, 660L, 300L, 600L, 820L, 520L, 1300L, 500L, 5000L),
            listOf(Pace.DEAL, Pace.PLAY, Pace.SKIP, Pace.WILD, Pace.REVERSE, Pace.PENALTY, Pace.CARD, Pace.DRAW, Pace.PASS, Pace.LAST, Pace.CAUGHT, Pace.SHUFFLE, Pace.PERSON, Pace.LEFT, Pace.OFFER))
        fun length(vararg e: GameEvent) = shadesScript(table(9, listOf(3), 9, seats(4, 4, 4), events = e.toList())).length
        fun played(id: Int, seat: Int = 1) = ev("play", seat, """{"card":${card(id)},"suit":"kaavi"}""")
        for (seat in 0..1) {
            assertEquals(660, length(played(9, seat))); assertEquals(1020, length(played(19, seat))); assertEquals(900, length(played(100, seat)))
            assertEquals("a wild draw four", 660 + 240 + 460 + 4 * 130L, length(played(104, seat), ev("penalty", 2, """{"count":4}""")))
            assertEquals("a card that does not fit", 660, length(ev("draw", seat, """{"count":1,"auto":"none"}"""), ev("pass", seat, """{"auto":"none"}""")))
            assertEquals(1260, length(played(21, seat), ev("reverse", seat)))
            assertEquals(1960, length(played(108, seat), ev("xray", seat, """{"target":2}"""))); assertEquals(1960, length(played(116, seat), ev("gift", seat, """{"target":2}"""))); assertEquals(1960, length(played(120, seat), ev("trade", seat, """{"target":2}""")))
            assertEquals(820, length(ev("catch", seat, """{"target":2,"count":2}"""))); assertEquals(520, length(ev("reshuffle", -1, """{"count":40}""")))
        }
        for (n in 2..6) assertEquals("$n are dealt", 3900, shadesScript(table(9, listOf(3), 9, seats(*IntArray(n) { 7 }), discard = 1)).length)
    }

    // ---- turns that run by themselves

    @Test fun nobodyHasToDrawOrToPass() {
        rule.setContent { Stage(true) }
        for ((name, t) in scenes()) {
            show(t)
            val keys = rule.onAllNodes(SemanticsMatcher("a key") { it.config.getOrNull(SemanticsActions.OnClick) != null }).fetchSemanticsNodes(false).flatMap { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } }
            assertTrue("$name has keys to draw or pass: $keys", keys.none { it == "Draw a card" || it == "Pass" || it == "Draw" })
            assertEquals("$name: the key of the last card", name == "last", keys.any { it == "Last card!" })
            assertEquals("$name: the key to catch", name == "catch", keys.any { it.startsWith("Catch") })
        }
    }

    @Test fun theDrawnCardThatFitsIsPlayedByATouch() {
        rule.setContent { Stage(true) }
        show(scenes().toMap().getValue("offer")); sent.clear()
        assertTrue("it is said: ${words()}", words().any { "Blue 6 fits" in it } && words().any { it == "Blue 6, just drawn, can be played" })
        assertEquals("the card lies beside the pile, not in the hand as well", 1, words().count { it.startsWith("Blue 6, ") })
        rule.onNodeWithTag("offered", true).performTouchInput { down(center); up() }; rule.waitForIdle()
        assertEquals(listOf("""{"type":"play","card":12,"last":false}"""), sent)
    }

    /** The service waits longer while a colour is chosen for the card that came: it is told when the fields open and when they close again. */
    @Test fun aColourForTheDrawnCardIsChosenInPeace() {
        rule.setContent { Stage(true) }
        fun picks() = told.filter { it.startsWith("pick") }.distinct()
        show(scenes().toMap().getValue("offer")); told.clear()
        assertEquals("a card that asks nothing is not told of", emptyList<String>(), picks())
        show(table(20, listOf(31, 47, 60, 101), 9, seats(4, 4, 4), plays(101) + """{"type":"pass"}""", listOf(ev("draw", 0, """{"count":1,"auto":"none"}""")), soon = "keep", drawn = 101, settles = 5000)); sent.clear()
        assertEquals("nothing is said before the touch", emptyList<String>(), picks())
        rule.onNodeWithTag("offered", true).performTouchInput { down(center); up() }; rule.waitForIdle()
        assertEquals(listOf("pick 1"), picks()); assertEquals(emptyList<String>(), sent)
        rule.onNodeWithText("Back").performClick(); rule.waitForIdle() // the key at the foot, not the arrow of the page
        assertEquals(listOf("pick 1", "pick 0"), picks())
        told.clear(); rule.onNodeWithTag("offered", true).performTouchInput { down(center); up() }; rule.waitForIdle()
        press("Green", exact = true); assertEquals(listOf("""{"type":"play","card":101,"suit":"pachai","last":false}"""), sent)
        assertEquals("nothing overtakes the card that is on its way", listOf("pick 1"), picks())
        // a Wild from the hand has the whole turn: the service need not know
        show(scenes().toMap().getValue("turn")); told.clear(); press("Wild, can be played"); assertEquals(emptyList<String>(), picks())
    }

    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun aTouchOnThePileDrawsInstead() {
        rule.setContent { Stage(true) }
        show(scenes().toMap().getValue("turn")); sent.clear()
        fun says() = rule.onAllNodes(SemanticsMatcher("draws") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Draw instead" }).fetchSemanticsNodes(false).size
        assertEquals("the pile says so", 1, says())
        press("Draw pile")
        assertEquals(listOf("""{"type":"draw"}"""), sent)
        show(scenes().toMap().getValue("theirs"))
        assertEquals("not in the turn of somebody else", 0, says())
    }

    @Test fun theLastCardIsCalledBeforeItIsPlayedOrJustAfter() {
        rule.setContent { Stage(true) }
        val t = scenes().toMap().getValue("last")
        show(t); sent.clear()
        press("Last card!"); press("Blue 2, can be played")
        assertTrue("$sent", sent.single().let { "\"card\":3" in it && "\"last\":true" in it })
        show(t.copy(id = "again", rev = 71)); sent.clear()
        press("Blue 2, can be played")
        assertTrue("$sent", "\"last\":false" in sent.single())
        show(table(72, listOf(47), 3, seats(1, 4, 5), listOf("""{"type":"call"}"""), turn = 1, catch = 0)); sent.clear()
        press("Last card!")
        assertEquals("forgotten, and said in time", listOf("""{"type":"call"}"""), sent)
        show(scenes().toMap().getValue("catch")); sent.clear()
        press("Catch")
        assertEquals(listOf("""{"type":"catch","seat":1}"""), sent)
    }

    /** Who knows a card of mine is said anew when only that has changed: the hand, the pile and the turn are as they were. */
    @Test fun whoKnowsMyCardsIsSaidAnew() {
        rule.setContent { Stage(true) }
        fun known(rev: Long, by: String) = scenes().toMap().getValue("theirs").let { it.copy(id = "known", rev = rev, events = emptyList(), game = JsonObject(it.game!! + ("seenBy" to json(by)))) }
        show(known(1, "{}")); assertTrue(words().none { "known to" in it })
        shown = known(2, """{"31":[1]}""") to false; rule.waitForIdle()
        assertTrue("${words()}", words().any { it == "Yellow 3, known to Contact" })
        shown = known(3, """{"31":[1,2],"47":[2]}""") to false; rule.waitForIdle()
        assertTrue("${words()}", words().any { it == "Yellow 3, known to Contact and Guest" } && words().any { it.startsWith("Yellow Reverse, known to Guest") })
    }

    /** Nobody waits for an effect: while the four cards still fly, the next touch counts. */
    @Test fun aTouchCountsWhileAnEffectStillEnds() {
        Global.putFloat(ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f)
        rule.mainClock.autoAdvance = false
        rule.setContent { Stage(false) }
        shown = table(20, listOf(3, 47), 9, seats(2, 4, 5), turn = 1, id = "run") to false; rule.waitForIdle()
        rule.mainClock.advanceTimeBy(5000); rule.waitForIdle()
        shown = table(21, listOf(3, 47), 104, seats(2, 4, 9), plays(3), listOf(ev("play", 1, """{"card":${card(104)},"suit":"neelam"}"""), ev("penalty", 2, """{"count":4,"reason":"any4"}""")), suit = "neelam", id = "run") to false; rule.waitForIdle()
        rule.mainClock.advanceTimeBy(300); rule.waitForIdle(); sent.clear()
        press("Blue 2, can be played")
        assertEquals("$sent", 1, sent.size)
    }

    @Test fun theFirstGameExplainsItselfOnceAndNeverStandsInTheWay() {
        rule.setContent { Stage(true) }
        first = true
        show(scenes().toMap().getValue("turn")); sent.clear()
        assertTrue(shadesFirst[0] in words()); shot("first-1")
        press("Next"); assertTrue(shadesFirst[1] in words()); shot("first-2")
        press("Next"); assertTrue(shadesFirst[2] in words()); shot("first-3")
        press("Play"); assertFalse("put away", first)
        first = true; show(scenes().toMap().getValue("turn")); press("Skip"); assertFalse("skipped", first)
        first = true; show(scenes().toMap().getValue("turn")); press("Blue 2, can be played")
        assertTrue("a card is played while it lies there", sent.isNotEmpty()); assertFalse("and that puts it away", first)
    }

    // ---- pictures

    @OptIn(ExperimentalLayoutApi::class)
    @Config(qualifiers = "w900dp-h1300dp-xhdpi")
    @Test fun everyKindOfCard() {
        var dark by mutableStateOf(false)
        rule.setContent {
            AppTheme(if (dark) Theme.DARK else Theme.LIGHT, 1f, true) {
                FlowRow(Modifier.fillMaxSize().background(Ui.c.cards.table).padding(16.dp), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(10.dp)) {
                    for (id in listOf(0, 1, 3, 5, 7, 34, 36, 38, 40, 42, 69, 71, 73, 94, 96, 98, 100, 104, 108, 117, 122)) CardFace(play(id), 112.dp)
                    CardBack(112.dp); CardBack(112.dp, tied = true)
                    for (w in listOf(61, 34, 22, 14)) for (id in listOf(12, 44, 73, 98, 100, 104)) CardFace(play(id), w.dp)
                }
            }
        }
        for (d in listOf(false, true)) { dark = d; rule.waitForIdle(); shot("cards" + if (d) "-dark" else "") }
    }

    private fun look(where: String, people: Int = 3, themes: List<Boolean> = listOf(false, true), only: Set<String>? = null) {
        rule.setContent { Stage(true) }
        for ((name, t) in scenes(people)) if (only == null || name in only) for (dark in themes) {
            show(t, dark); if (name == "wild") press("Wild, can be played")
            shot("$where-$name${if (dark) "-dark" else ""}")
            val hand = rule.onNodeWithTag("hand", true).fetchSemanticsNode().boundsInRoot; val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
            assertTrue("$where-$name: the hand is whole: $hand in $root", hand.top >= 0f && hand.bottom <= root.bottom + 1f && hand.left >= -1f && hand.right <= root.right + 1f)
        }
    }
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun phone() = look("phone")
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun smallest() = look("small")
    @Config(qualifiers = "w412dp-h892dp-xhdpi", fontScale = 2f) @Test fun largeLetters() = look("large", themes = listOf(false))
    @Config(qualifiers = "w800dp-h360dp-land-xhdpi") @Test fun lyingDown() = look("lying")
    @Config(qualifiers = "w900dp-h1200dp-xhdpi") @Test fun tablet() = look("tablet")
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun two() = look("two", 2, listOf(false))
    @Config(qualifiers = "w360dp-h780dp-xhdpi") @Test fun six() = look("six", 6)

    /** Each effect in stages, as it is seen. */
    @Config(qualifiers = "w360dp-h780dp-xhdpi")
    @Test fun effectsInStages() {
        Global.putFloat(ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f)
        rule.mainClock.autoAdvance = false
        rule.setContent { Stage(false) }
        val hand = listOf(3, 31, 47)
        fun played(id: Int, suit: String = play(id).suit) = ev("play", 1, """{"card":${card(id)},"suit":"$suit"}""")
        val acts = listOf(
            "skip" to { r: Long, id: String -> table(r, hand, 19, seats(3, 3, 5), plays(3) + draw, listOf(played(19)), turn = 0, id = id) },
            "reverse" to { r, id -> table(r, hand, 21, seats(3, 3, 5), plays(3) + draw, listOf(played(21), ev("reverse", 1)), dir = -1, id = id) },
            "two" to { r, id -> table(r, hand + listOf(60, 80), 23, seats(5, 3, 5), emptyList(), listOf(played(23), ev("penalty", 0, """{"count":2,"reason":"take2"}""")), turn = 1, id = id) },
            "four" to { r, id -> table(r, hand + listOf(60, 80, 90, 66), 104, seats(7, 3, 5), emptyList(), listOf(played(104, "kaavi"), ev("penalty", 0, """{"count":4,"reason":"any4"}""")), turn = 1, suit = "kaavi", id = id) },
            "nothing" to { r, id -> table(r, hand - 3, 9, seats(2, 3, 5), draw, listOf(played(9)), soon = "draw", settles = 1950, id = id) },
            "offer" to { r, id -> table(r, hand + 12, 5, seats(4, 4, 5), plays(12), listOf(ev("draw", 0, """{"count":1,"auto":"none"}""")), soon = "keep", drawn = 12, settles = 5660, id = id) },
        )
        for ((name, make) in acts) {
            shown = null; rule.waitForIdle(); rule.mainClock.advanceTimeBy(100); rule.waitForIdle()
            shown = table(50, hand, 5, seats(3, 4, 5), turn = 1, id = name) to false; rule.waitForIdle()
            rule.mainClock.advanceTimeBy(4000); rule.waitForIdle()
            shown = make(51, name) to false; rule.waitForIdle()
            var at = 0L
            for (ms in listOf(250L, 640L, 900L, 1300L, 1900L)) { rule.mainClock.advanceTimeBy(ms - at); at = ms; rule.waitForIdle(); shot("act-$name-$ms") }
        }
        shown = null; rule.waitForIdle(); rule.mainClock.advanceTimeBy(100); rule.waitForIdle()
        shown = table(60, listOf(3, 12, 31, 47, 60, 80, 101), 9, seats(7, 7, 7), plays(3) + draw, discard = 1, id = "deal") to true; rule.waitForIdle()
        var at = 0L
        for (ms in listOf(2100L, 2700L, 3400L, 4200L)) { rule.mainClock.advanceTimeBy(ms - at); at = ms; rule.waitForIdle(); shot("act-deal-$ms") }
    }
}
