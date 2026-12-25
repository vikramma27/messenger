package app.relay.games

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.relay.core.Room as Table
import app.relay.ui.Dye
import app.relay.ui.Say
import app.relay.ui.Shape
import app.relay.ui.Tap
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.Whole
import app.relay.ui.cloth
import app.relay.ui.cord
import app.relay.ui.haptics
import app.relay.ui.knot
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.put

// Hushword for two: four hidden words hang in the weaver's room at once, and both weave at all of them. The word in hand is on the
// loom, large, with the rows both share; all four hang beside it (or above it, where the room is high) as small cloths that go on
// changing with the other one's work. A touch on a cloth, or a swipe over the loom, takes another word in hand.
// Here colour says who and form says what: everything found wears the dye of whoever found it first. In its place = full dye, plain
// weave and a closed knot; elsewhere in the word = a ring of the dye, twill and an open ring; not in the word = bare paper.

/** What the service calls the game while four words are played. */
internal const val FOUR = "words4"
private const val WORDS = 4
/** Instead of a seat: the lamp showed it, and nobody has points for it. */
private const val LAMP = -2

/** One row that both share: a guess, or a letter the lamp showed ([pos]). [finds]: p first in its place, n first shown to be in the word. */
internal class Row4(val by: Int, val word: String, val marks: String, val finds: String, val points: Int, val pos: Int, val letter: Char) {
    val lamp get() = pos >= 0
    fun char(j: Int): Char? = if (lamp) letter.takeIf { j == pos } else word.getOrNull(j)
    fun mark(j: Int): Char = if (lamp) (if (j == pos) 'g' else ' ') else marks.getOrElse(j) { ' ' }
    fun find(j: Int): Char = finds.getOrElse(j) { '-' }
    val whole get() = !lamp && marks == "ggggg"
}

/** One of the four words as both see it. [places]: the letter of each place once it is known, and who found it. [near]: letters that still wait for their place. */
internal class Cloth4(val n: Int, val state: String, val by: Int, val rows: List<Row4>, val places: List<Pair<Char?, Int>>, val near: List<Pair<Char, Int>>, val answer: String, val fit: Int, val lamp: Boolean) {
    val open get() = state == "open"
    val name get() = "Word ${n + 1}"
    /** Whose dye the letter at [j] of row [i] wears: whoever was first with it. */
    fun owner(i: Int, j: Int): Int {
        val row = rows[i]
        if (row.mark(j) == 'g') return places[j].second.let { if (it == -1) row.by else it }
        for (r in rows.take(i + 1)) for (x in 0 until FIVE) if (r.char(x) == row.char(j) && (r.lamp || r.find(x) != '-')) return if (r.lamp) LAMP else r.by
        return row.by
    }
    /** What is known of each letter: its mark and who found it. */
    fun letters(upTo: Int = rows.size): Map<Char, Pair<Char, Int>> {
        val m = HashMap<Char, Pair<Char, Int>>()
        fun rank(x: Char?) = when (x) { 'g' -> 3; 'y' -> 2; '-' -> 1; else -> 0 }
        rows.take(upTo).forEachIndexed { i, r -> for (j in 0 until FIVE) { val ch = r.char(j) ?: continue; if (rank(r.mark(j)) > rank(m[ch]?.first)) m[ch] = r.mark(j) to owner(i, j) } }
        return m
    }
}

internal fun cloths(game: JsonObject): List<Cloth4> = game.objs("cloths").take(WORDS).mapIndexed { n, w ->
    Cloth4(
        n, w.str("state"), w.int("by"),
        w.objs("rows").map { r -> Row4(r.int("by"), r.str("word").lowercase(), r.str("marks"), r.str("finds"), r.int("points", 0), r.int("pos"), r.str("letter").firstOrNull() ?: ' ') },
        List(FIVE) { i -> w.objs("places").getOrNull(i)?.let { it.str("letter").firstOrNull() to it.int("by") } ?: (null to -1) },
        w.objs("near").mapNotNull { x -> x.str("letter").firstOrNull()?.let { it to x.int("by") } },
        w.str("answer"), w.int("fit"), w.flag("lamp"),
    )
}

/** When, within the reveal of a row, what it found arrives at its cloth and its points at their finder; and the end of all of it. */
private object When {
    const val FLY = 620
    const val COUNT = 700
    fun flies(j: Int) = Shed.lands(j) + 90
    fun arrives(j: Int) = flies(j) + (FLY * 0.86f).toInt()
    fun counts(whole: Boolean) = if (whole) Shed.ROW + 700 else Shed.ROW - 160
    fun ends(whole: Boolean) = if (whole) Shed.ROW + Shed.WORD else Shed.ROW - 160 + COUNT
}

/** A touch has set the reveal of this state of the table to its end: its sounds are silent from then on. */
internal val LocalSkipped = compositionLocalOf<androidx.compose.runtime.MutableLongState?> { null }

/** The dye that stands for whoever found something: a seat's own, or a plain one for the lamp and for nobody. */
@Composable
private fun finders(): (Int) -> Dye {
    val c = Ui.c
    val seats = List(2) { seatDye(it) }
    val plain = remember(c) { Dye("", c.text2, c.bg, c.surface3, c.bg, c.surface2, c.text) }
    return { by -> seats.getOrNull(by) ?: plain }
}

/**
 * The letters somebody else types, as they appear here: one after the other, also when several arrived in one sign, and slowly for a computer
 * player, whose letters come all at once.
 */
@Composable
internal fun lettersOf(target: Draft?, slow: Boolean): Draft? {
    val still = Ui.still
    var shown by remember { mutableStateOf(target) }
    LaunchedEffect(target, still) {
        if (target == null || still) { shown = target; return@LaunchedEffect }
        if (shown?.cloth != target.cloth) shown = Draft(target.cloth, "")
        while (true) {
            val now = shown!!.word
            if (now == target.word) break
            shown = Draft(target.cloth, if (target.word.startsWith(now)) target.word.take(now.length + 1) else now.dropLast(1))
            if (shown!!.word != target.word) delay(if (slow) 340L else 60L)
        }
    }
    return if (target == null) null else shown
}

@Composable
fun FourWords(t: Table, names: List<String>, busy: Boolean, send: (JsonObject) -> Unit, header: @Composable () -> Unit, hints: Boolean = false) {
    val game = t.game ?: return
    val words = remember(game) { cloths(game) }
    if (words.size < WORDS) return
    val me = t.you
    val other = if (me == 0) 1 else 0
    val seats = t.seats.orEmpty()
    val bot = seats.getOrNull(other)?.bot == true
    val players = game.objs("players")
    val over = game.str("phase") == "over"
    val mine = players.getOrNull(me)
    val theirs = players.getOrNull(other)
    val playing = !over && t.status == "playing" && mine != null && !mine.flag("done")
    val tries = game.int("tries", 7).coerceIn(1, 7)
    val still = Ui.still
    val tap = haptics()
    val scope = rememberCoroutineScope()
    val tell = LocalTell.current
    val skipped = LocalSkipped.current

    var hand by rememberSaveable { mutableIntStateOf(words.indexOfFirst { it.open }.coerceAtLeast(0)) }
    /** What this person has typed on each word; it stays there while another one is in hand, and when the app lock closes over the table. */
    var typed by rememberSaveable(stateSaver = listSaver({ it }, { it })) { mutableStateOf(List(WORDS) { "" }) }
    fun type(k: Int, s: String) { typed = typed.mapIndexed { i, x -> if (i == k) s else x } }
    val held = words[hand]
    val done = players.map { it.flag("done") }

    // ---- what is on its way to the service
    var travelling by remember { mutableStateOf<Draft?>(null) }
    var queued by rememberSaveable(stateSaver = Saver<Draft?, Int>({ it?.number ?: -1 }, { Draft.of(it) })) { mutableStateOf<Draft?>(null) } // sent while the last one was still on its way, or without a connection
    var waits by remember { mutableStateOf<String?>(null) } // the lamp or stopping, likewise
    var note by remember { mutableStateOf<String?>(null) }
    var asked by remember { mutableIntStateOf(0) } // 1: the lamp, 2: stopping
    val shake = remember { Animatable(0f) }
    fun refuse(why: String) {
        note = why
        tap.play(Tap.ERROR)
        if (!still) scope.launch { shake.snapTo(0f); shake.animateTo(0f, keyframes { durationMillis = 380; 9f at 50; -7f at 120; 5f at 190; -2.5f at 270 }) }
    }
    fun tried(d: Draft) = words[d.cloth].rows.lastOrNull { it.word == d.word }
    fun triedWords(d: Draft) = tried(d)?.let { r -> if (r.by == me) "You tried ${d.word.uppercase()} here already" else "${nameAt(names, r.by)} tried ${d.word.uppercase()} here already" }
    fun go(d: Draft) { travelling = d; send(action("guess") { put("cloth", d.cloth); put("word", d.word) }) }
    fun backTo(d: Draft) { if (words[d.cloth].open && typed[d.cloth].isEmpty()) type(d.cloth, d.word) }
    LaunchedEffect(game, busy, playing) {
        travelling?.let { d ->
            if (words[d.cloth].rows.any { it.by == me && it.word == d.word }) travelling = null
            else if (!busy) { travelling = null; backTo(d) } // refused, or lost: the letters come back
        }
        if (busy || !playing) return@LaunchedEffect
        val q = queued; val w = waits
        queued = null; waits = null
        if (q != null) { note = null; if (!words[q.cloth].open) note = "${words[q.cloth].name} is closed already" else if (tried(q) != null) { backTo(q); refuse(triedWords(q)!!) } else go(q) }
        else if (w == "lamp" && words[hand].lamp) send(action("lamp") { put("cloth", hand) })
        else if (w == "stop") send(action("stop"))
    }
    // A word that closed takes the letters typed at it along.
    LaunchedEffect(words.map { it.open }) { if (words.any { !it.open && typed[it.n].isNotEmpty() }) typed = typed.mapIndexed { i, s -> if (words[i].open) s else "" } }

    // ---- what the other one types, and what they are told of my typing
    val onWay = travelling ?: queued
    val said = when { !playing -> Draft(hand, ""); typed[hand].isEmpty() && onWay != null -> onWay; else -> Draft(hand, typed[hand]) }
    LaunchedEffect(said.number) { tell("draft", said.number) }
    val here = LocalHere.current
    LaunchedEffect(here) { if (here != null) tell("draft", -1) } // whoever comes (back) says what is typed and asks for the other's
    val heard = LocalDrafts.current[other]?.let { Draft.of(it) }?.takeIf { d -> !over && done.getOrNull(other) != true && words[d.cloth].open && words[d.cloth].rows.none { it.by == other && it.word == d.word } }
    val draft = lettersOf(heard, bot)

    // ---- the reveal: each word has its own, for its newest row
    val entered = remember(t.id) { words.map { it.rows.size } }
    val stirs = words.map { w ->
        key(w.n) {
            val ends = When.ends(w.rows.lastOrNull()?.whole == true).toFloat()
            val x = remember(t.id, w.rows.size) { Animatable(if (w.rows.size > entered[w.n] && !still) 0f else ends) }
            LaunchedEffect(x) { if (x.value < ends) x.animateTo(ends, tween(ends.toInt(), easing = LinearEasing)) }
            x
        }
    }
    val calm by remember(stirs) { derivedStateOf { stirs.indices.all { k -> stirs[k].value >= When.ends(words[k].rows.lastOrNull()?.whole == true) } } }
    fun skip() { if (!calm) { skipped?.longValue = t.rev; scope.launch { stirs.forEachIndexed { k, x -> x.snapTo(When.ends(words[k].rows.lastOrNull()?.whole == true).toFloat()) } } } }
    // The points are counted when they have arrived.
    val shownPoints by remember(stirs, players) {
        derivedStateOf {
            players.mapIndexed { i, p ->
                p.int("points", 0) - words.sumOf { w -> val r = w.rows.lastOrNull(); if (r != null && r.by == i && stirs[w.n].value < When.counts(r.whole) + When.COUNT * 0.86f) r.points else 0 }
            }
        }
    }

    fun next(from: Int, step: Int = 1): Int? = (1..WORDS).map { (from + step * it).mod(WORDS) }.firstOrNull { words[it].open }
    fun take(k: Int) { if (k != hand) { hand = k; note = null; asked = 0; tap.play(Tap.PICK) } }
    // The word in hand is closed: once that has been seen, the next one that is open comes into the hand.
    LaunchedEffect(hand, held.open, playing) {
        if (held.open || !playing) return@LaunchedEffect
        val x = stirs[hand]
        snapshotFlow { x.value >= When.ends(held.rows.lastOrNull()?.whole == true) }.first { it }
        delay(if (still) 1600 else 500)
        next(hand)?.let { hand = it }
    }

    fun letter(ch: Char) {
        if (!playing) return
        if (!words[hand].open) hand = next(hand) ?: return // nobody waits for the end of a scene: the next word is there for the next letter
        if (typed[hand].length >= FIVE) return
        type(hand, typed[hand] + ch)
        note = null
        tap.play(Tap.PICK)
    }
    fun back() { if (typed[hand].isNotEmpty()) { type(hand, typed[hand].dropLast(1)); note = null } }
    fun enter() {
        val d = Draft(hand, typed[hand])
        when {
            !playing -> return
            d.word.length < FIVE -> refuse("Five letters, please")
            tried(d) != null -> refuse(triedWords(d)!!)
            !words[hand].open -> refuse("${words[hand].name} is closed already")
            queued != null -> refuse("Your last guess is still on its way")
            busy -> { queued = d; type(hand, ""); note = if (travelling != null) "Sending as soon as the last guess is in" else "Sending as soon as the connection is back"; tap.play(Tap.PICK) }
            else -> { tap.play(Tap.SEND); type(hand, ""); go(d) }
        }
    }
    val lampOk = hints && playing && held.lamp
    fun lamp() { asked = 0; if (busy) waits = "lamp" else if (lampOk) send(action("lamp") { put("cloth", hand) }) else refuse("The lamp cannot be lit now") }
    fun stop() { asked = 0; if (busy) waits = "stop" else if (playing) send(action("stop")) }
    val fingers = remember { Hand() }
    SideEffect { fingers.letter = { letter(it) }; fingers.enter = { enter() }; fingers.back = { back() }; fingers.lamp = { lamp() }; fingers.stop = { stop() } }

    // ---- the line of what happens: after the reveal has shown it, never before
    var told by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(t.rev) {
        val e = t.events.orEmpty()
        val row = e.lastOrNull { it.type == "guess" || it.type == "lamp" }?.let { words.getOrNull(it.d.int("cloth"))?.let { w -> w.rows.getOrNull(it.d.int("row"))?.let { r -> tellOf(r, w, names) } } }
        val text = e.lastOrNull { it.type == "stopped" || it.type == "forfeit" }?.let { x -> if (x.type == "stopped") (if (x.seat == me) "You have stopped" else "${nameAt(names, x.seat)} has stopped. You play on.") else "${nameAt(names, x.seat)} left." }
            ?: row?.let { if (e.any { x -> x.type == "closed" }) "$it. The rows are full: it was ${words[e.last { x -> x.type == "closed" }.d.int("cloth", 0).coerceIn(0, 3)].answer.uppercase()}" else it } ?: return@LaunchedEffect
        if (!still && row != null) delay(Shed.ROW - 200L)
        told = text
        delay(6000)
        told = null
    }
    // Neither this line nor the keys know what a row has brought before its letters have turned over.
    val turned by remember(stirs) { derivedStateOf { stirs[hand].value >= Shed.lands(FIVE - 1) } }
    val status = note ?: told ?: when {
        over || !playing || !turned -> ""
        !held.open -> "${held.name} is ${if (held.state == "found") "found" else "closed"}"
        hints && held.fit >= 0 && game.flag("twist") -> "${held.name}: " + if (held.fit == 1) "one word still fits" else "${held.fit} words still fit"
        else -> "${held.name} \u00b7 row ${held.rows.size + 1} of $tries"
    }

    val known = remember(held, turned) { held.letters(if (turned) held.rows.size else (held.rows.size - 1).coerceAtLeast(0)) }
    val finder = finders()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val c = Ui.c
    BoxWithConstraints(
        Modifier.fillMaxSize().focusRequester(focus).onKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
            when (e.key) {
                Key.Enter, Key.NumPadEnter -> { enter(); true }
                Key.Backspace -> { back(); true }
                Key.DirectionRight -> { take((hand + 1) % WORDS); true }
                Key.DirectionLeft -> { take((hand + 3) % WORDS); true }
                else -> { val ch = e.utf16CodePoint.toChar().lowercaseChar(); if (ch in 'a'..'z') { letter(ch); true } else false }
            }
        }.focusable(),
    ) {
        // Half a screen: all of the height goes to the words. The points stand beside them, and what happens is said over the board for a moment.
        // The same on a phone that lies down as soon as the column beside the board has no room for points, news and whole keys.
        val inCall = LocalCallRoom.current != null
        val clock = LocalTurnClock.current.let { it != null && it.total > 0 }
        val fs = LocalDensity.current.fontScale.coerceIn(1f, 1.5f)
        val most = if (maxHeight < 600.dp) 40.dp else if (maxHeight < 760.dp) 46.dp else 52.dp
        val lying = maxWidth > maxHeight && maxWidth >= 584.dp
        val news = if (clock) statusHigh + 8.dp else 0.dp
        val full = sideKeys(maxHeight, (if (inCall) 8.dp else 58.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.6f)) + statusHigh + 8.dp, most)
        val cramped = lying && (!full.second || full.first < 36.dp)
        val low = cramped || maxHeight < 340.dp && maxWidth < 584.dp
        val side = if (cramped) sideKeys(maxHeight, news, most) else full
        val keyHeight = if (lying) side.first else if (low) 34.dp else most
        val fewest = if (cramped) 126.dp + news + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() else 250.dp
        val asking = if (asked == 1 && lampOk || asked == 2 && playing) asked else 0
        var row by remember { mutableStateOf(Rect.Zero) } // where the two places with the points stand, in the page
        val chips = players.indices.map { i -> val n = shownPoints.getOrElse(i) { 0 }; SeatChip(i, nameAt(names, i), pointsOf(n) + if (players[i].flag("out")) ", left" else if (players[i].flag("done") && !over) ", stopped" else "", false) }
        val ended = over && t.status == "done"
        // Lower than that it does not get smaller any more: the page is moved with a finger.
        CompositionLocalProvider(LocalCallStrip provides LocalCallStrip.current.takeIf { !lying || side.second }) { Box(if (maxHeight < fewest && !ended) Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).height(fewest) else Modifier.fillMaxSize()) { GameStage(
            kind = "words",
            opening = if (words.all { it.rows.isEmpty() } && !over) t.id else null,
            cast = players.indices.map { it to nameAt(names, it) },
            ending = if (ended) finishOf(FOUR, game.obj("result"), names, me, winLine(players, me)) else null,
            ready = calm,
            header = { Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) { FourResult(words, players, names); header() } },
            seats = if (low && !inCall) null else { { Box(Modifier.onGloballyPositioned { row = it.boundsInRoot() }) { SeatRow(chips, seats.map { it.account }) } } },
            square = false,
            least = 236.dp,
            controlsHeight = (keyHeight * 3 + 12.dp) / fs, // the keys do not grow with the size of text: what they do not need is the board's
            status = if (low && !clock) null else { { StatusLine(status) } },
            controls = {
                if (playing) Keys(known.mapValues { it.value.first }, keyHeight, true, typed[hand].length == FIVE, { fingers.letter(it) }, { fingers.enter() }, { fingers.back() }, known.filterValues { it.first != '-' }.mapValues { finder(it.value.second) })
                else if (!over) Box(Modifier.fillMaxSize(), Alignment.Center) { Say("You have stopped. ${nameAt(names, other)} goes on; at the end all four words are shown.", Type.body, Modifier.padding(horizontal = 20.dp), c.text2, align = TextAlign.Center) }
            },
            over = {
                if (asking != 0) Box(Modifier.fillMaxSize(), Alignment.BottomCenter) {
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                        Controls(asking, busy, { asked = it }, { fingers.lamp() }, { fingers.stop() }, "The lamp shows both of you one letter of ${held.name.lowercase()} in its place. It takes one of the shared rows and earns no points.", "Stop here? ${nameAt(names, other)} goes on without you. What you have found stays yours.", "Stop")
                    }
                } else if (low && !clock) (note ?: told?.takeIf { typed[hand].isEmpty() })?.let { Whole(it, Type.bodySmall.copy(textAlign = TextAlign.Center), Modifier.clip(Shape.s).background(c.surface).border(1.dp, c.line, Shape.s).padding(horizontal = 12.dp, vertical = 6.dp).semantics { liveRegion = LiveRegionMode.Polite }, c.text, 0.7f, 2) }
            },
            board = {
                Board(
                    words, hand, if (playing) typed[hand] else null, onWay?.takeIf { d -> words[d.cloth].rows.none { it.by == me && it.word == d.word } }, draft, me.coerceAtLeast(0), other, names, tries, stirs, { shake.value }, { row }, finder,
                    playing, asking == 0 && playing, lampOk, !busy, { take(it) }, { step -> next(hand, step)?.let { take(it) } ?: take((hand + step).mod(WORDS)) }, { skip() }, { fingers.enter() }, { asked = it },
                    low, if (inCall) null else { { SmallPoints(players.indices.map { shownPoints.getOrElse(it) { 0 } }, names, { if (players[it].flag("out")) ", left" else if (players[it].flag("done") && !over) ", stopped" else "" }, Modifier.onGloballyPositioned { row = it.boundsInRoot() }) } },
                )
            },
        ) } }
    }
}

private fun pointsOf(n: Int) = if (n == 1) "1 point" else "$n points"
private fun spelled(s: List<Char>) = s.map { it.uppercaseChar() }.let { if (it.size < 2) it.joinToString("") else it.dropLast(1).joinToString(", ") + " and " + it.last() }

/** What one row brought, in a line. */
internal fun tellOf(r: Row4, w: Cloth4, names: List<String>): String {
    val who = nameAt(names, r.by)
    if (r.lamp) return "$who lit the lamp: ${r.letter.uppercase()} is letter ${r.pos + 1} of ${w.name.lowercase()}"
    if (r.whole) return "$who found ${r.word.uppercase()}: ${pointsOf(r.points)}"
    val placed = (0 until FIVE).filter { r.find(it) == 'p' }.map { r.word[it] }
    val near = (0 until FIVE).filter { r.find(it) == 'n' }.map { r.word[it] }
    if (placed.isEmpty() && near.isEmpty()) return "$who tried ${r.word.uppercase()}: nothing new"
    return "$who: ${pointsOf(r.points)}. " + listOfNotNull(
        placed.takeIf { it.isNotEmpty() }?.let { "${spelled(it)} in place" }, near.takeIf { it.isNotEmpty() }?.let { "${spelled(it)} in the word" },
    ).joinToString(", ")
}

private fun winLine(players: List<JsonObject>, me: Int): String {
    val a = players.getOrNull(me)?.int("points", 0) ?: return ""
    val b = players.filterIndexed { i, _ -> i != me }.maxOfOrNull { it.int("points", 0) } ?: 0
    return if (players.any { it.flag("out") }) "The other one left the table." else if (a == b) "$a points each." else "$a points to $b."
}

// ---- where everything stands

/**
 * The room of the board: the loom with the word in hand, and the four cloths: in a column beside the loom, above it two by two, or two by two
 * beside it where the room is low. Taken is what leaves the letters largest without making the cloths too low to read. The loom has seven rows
 * and one more place, where the other one's letters stand when they type on the last row. Where all eight would make the letters small, it
 * shows fewer ([rows]) and rolls: what is woven goes up onto its beam. [foot]: the room of the small keys. [low]: in half a screen the points and
 * the small keys stand in a narrow column at the side, so that all of the height is the loom's and the cloths'.
 */
internal class FourGeo(size: Size, d: Density, tries: Int, foot: Float, val low: Boolean = false) {
    val r: Float // a letter on the loom
    val gap: Float
    val beside: Boolean
    val cells: List<Rect>
    val tools: Rect
    val loom: Rect
    /** So many rows are in sight, and so many could be. */
    val rows: Int
    val all = tries + 1
    val rolls get() = rows < all
    /** The rows that are rolled up on the beam now. */
    var roll by mutableFloatStateOf(0f)
    private val left: Float
    private val top: Float

    private class Form(val worth: Float, val r: Float, val cloth: Float, val kind: Int, val both: Float)

    init {
        with(d) {
            val pad = (if (low) 4.dp else 8.dp).toPx(); val g = 6.dp.toPx()
            val aside = if (low) 48.dp.toPx() else 0f
            val w = size.width - 2 * pad - (if (low) aside + g else 0f); val h = size.height - 2 * pad
            val wide = 7.6f; val most = 84.dp.toPx()
            val down = if (foot > 0 && !low) foot + g else 0f
            val fewest = minOf(if (low) 3 else 4, all)
            val rail = (w * 0.30f).coerceIn(92.dp.toPx(), 200.dp.toPx())
            fun high(n: Int) = 0.55f + n * 1.1f
            // How large a letter of the loom and how high a cloth is in each of the three forms, with [n] rows in sight.
            fun best(n: Int): Form {
                fun worth(r: Float, e: Float) = r * (e / 52.dp.toPx()).coerceIn(0f, 1f).pow(1.5f)
                val r1 = minOf((w - rail - g) / wide, h / high(n), most); val e1 = ((h - down - 3 * g) / 4).coerceAtMost(120.dp.toPx())
                val e2 = (h * 0.13f).coerceIn(50.dp.toPx(), 104.dp.toPx()); val r2 = minOf(w / wide, (h - 2 * e2 - 2 * g - down) / high(n), most)
                val two = (w * 0.52f).coerceIn((if (low) 140.dp else 150.dp).toPx(), 190.dp.toPx()) // two cloths beside each other
                val r3 = minOf((w - two - g) / wide, h / high(n), most); val e3 = ((h - down - g) / 2).coerceAtMost(104.dp.toPx())
                // Two by two is the best where it is low, unless a narrow board leaves too little for the loom: then one column, if a cloth stays high enough.
                if (low) return if (r3 < 16.dp.toPx() && e1 >= 30.dp.toPx() && r1 > r3) Form(r1, r1, e1, 1, rail) else Form(r3, r3, e3, 3, minOf(w - wide * r3 - g, 336.dp.toPx() + g))
                return listOf(Form(worth(r1, e1) * 1.04f, r1, e1, 1, rail), Form(worth(r2, e2), r2, e2, 2, w), Form(worth(r3, e3), r3, e3, 3, minOf(w - wide * r3 - g, 336.dp.toPx() + g))).maxBy { it.worth }
            }
            val enough = minOf(26.dp.toPx(), best(fewest).worth) * 0.97f
            rows = (all downTo fewest).first { it == fewest || best(it).worth >= enough }
            val f = best(rows)
            beside = f.kind != 2
            r = maxOf(f.r, 8.dp.toPx())
            gap = r * 0.1f
            val e = f.cloth
            if (beside) {
                val x = pad + w - f.both; val n = if (f.kind == 1) 4 else 2; val one = if (f.kind == 1) f.both else (f.both - g) / 2
                val y = pad + (h - (n * e + (n - 1) * g + down)) / 2
                cells = List(4) { Rect(Offset(x + (if (n == 4) 0 else it % 2) * (one + g), y + (if (n == 4) it else it / 2) * (e + g)), Size(one, e)) }
                tools = if (low) Rect(Offset(pad + w + g, pad), Size(aside, h)) else Rect(Offset(x, y + n * (e + g)), Size(f.both, foot))
                loom = Rect(pad, pad, x - g, pad + h)
            } else {
                val half = (w - g) / 2
                cells = List(4) { Rect(Offset(pad + (it % 2) * (half + g), pad + (it / 2) * (e + g)), Size(half, e)) }
                tools = Rect(Offset(pad, pad + h - foot), Size(w, foot))
                loom = Rect(pad, pad + 2 * (e + g), pad + w, pad + h - down)
            }
            left = loom.left + (loom.width - wide * r) / 2 + 1.0f * r
            // Under the cloths the loom hangs from them; beside them it stands in the middle.
            val spare = (loom.height - high(rows) * r) / 2
            top = loom.top + (if (beside) spare else spare.coerceAtMost(0.8f * r)) + 0.55f * r
        }
    }

    fun x(j: Int) = left + j * (r + gap)
    fun y(i: Int) = top + (i - roll) * (r + gap)
    fun tile(i: Int, j: Int) = Offset(x(j), y(i))
    val right get() = x(FIVE - 1) + r
    val beam get() = top - 0.32f * r
    /** Where the last row in sight ends. */
    val end get() = top + rows * (r + gap) - gap
    /** So far the loom has to be rolled for [used] rows to end in sight. */
    fun rolled(used: Int) = (used - rows).coerceIn(0, all - rows).toFloat()
    /** The way of the cord from the cloth in hand [k] to the beam: between the cloths, never behind one. */
    fun cord(k: Int): Path {
        val c = cells[k]; val middle = (cells[0].right + cells[1].left) / 2; val e = right + 0.35f * r
        val way = if (!beside) listOf(Offset(if (k % 2 == 0) c.right else c.left, c.center.y), Offset(middle, c.center.y), Offset(middle, beam)) else {
            val aisle = (loom.right + c.left.coerceAtMost(cells[0].left)) / 2
            listOf(Offset(c.left, c.center.y)) + (if (c.left > cells[0].left + 1f) { val y = (cells[0].bottom + cells[2].top) / 2; listOf(Offset(middle, c.center.y), Offset(middle, y), Offset(aisle, y)) } else listOf(Offset(aisle, c.center.y))) + Offset(aisle, beam) + Offset(e, beam)
        }
        return Path().apply { way.forEachIndexed { i, o -> if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) } }
    }
    /** Where the guesser's sign and the points of row [i] stand. */
    fun sideOf(i: Int) = Offset(left - 0.55f * r, y(i) + r / 2)
    fun pointsOf(i: Int) = Offset(right + 0.72f * r, y(i) + r / 2)

    /** Inside a cloth: its five places, below them its number and the letters that wait for a place (in two rows where that makes them larger), or what the other one types there. */
    val small = minOf((cells[0].width - with(d) { 14.dp.toPx() }) / 5.5f, cells[0].height * 0.40f)
    private val pitch = small * 1.12f
    fun place(k: Int, j: Int) = Offset(cells[k].center.x - (5 * pitch - small * 0.12f) / 2 + j * pitch, cells[k].top + cells[k].height * 0.12f)
    private val across = 5 * pitch - small * 0.12f
    private val under = cells[0].height * 0.17f + small
    private val space = cells[0].height * 0.92f - with(d) { 5.dp.toPx() } - under
    private val one = minOf(across / 13.2f, space / 2.1f)
    private val two = minOf(across / 8.6f, space / 4.4f)
    val bead = minOf(maxOf(one, two), small * 0.8f)
    fun waiting(k: Int, n: Int): Offset {
        val x = place(k, 0).x; val y = cells[k].top + under
        return if (two > one) Offset(x + (2.9f + n % 3 * 2.25f) * bead, y + (1f + n / 3 * 2.2f) * bead) else Offset(x + (3.1f + n * 2.25f) * bead, y + space / 2)
    }
    fun numeral(k: Int) = Offset(place(k, 0).x + bead * 0.9f, waiting(k, 0).y)
    /** The letters the other one types on a cloth stand below its places, as large as there is room. */
    val typed = minOf(small, space)
    fun typing(k: Int, j: Int) = Offset(place(k, j).x + (small - typed) / 2, cells[k].top + under + minOf((space - typed) / 2, typed * 0.3f))
    /** Whose hand is at work there, on the cloth's upper corner. */
    fun badge(k: Int) = Offset(cells[k].right - bead * 0.4f, cells[k].top + bead * 0.4f)
}

// ---- the board

@Composable
private fun Board(
    words: List<Cloth4>, hand: Int, typed: String?, onWay: Draft?, draft: Draft?, me: Int, other: Int, names: List<String>, tries: Int, stirs: List<Animatable<Float, AnimationVector1D>>,
    shake: () -> Float, seats: () -> Rect, finder: (Int) -> Dye, playing: Boolean, keys: Boolean, lampOk: Boolean, ready: Boolean, take: (Int) -> Unit, swipe: (Int) -> Unit, skip: () -> Unit, enter: () -> Unit, ask: (Int) -> Unit,
    low: Boolean = false, points: (@Composable () -> Unit)? = null,
) {
    val c = Ui.c
    val d = LocalDensity.current
    val still = Ui.still
    val dye = gameDye("words")
    var at by remember { mutableStateOf(Offset.Zero) }
    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { at = it.boundsInRoot().topLeft }) {
        // The weaver's room: the loom stands in the light of one lamp.
        Box(Modifier.fillMaxSize().clip(Shape.l).drawBehind {
            drawRect(dye.tint.copy(alpha = 0.55f))
            val mid = Offset(size.width * 0.4f, size.height * 0.3f)
            drawCircle(Brush.radialGradient(listOf(if (c.dark) Color(0xFFFFE2B0).copy(alpha = 0.10f) else Color.White.copy(alpha = 0.75f), Color.Transparent), mid, size.maxDimension * 0.6f), size.maxDimension * 0.6f, mid)
        })
        val foot = with(d) { if (keys) (34.dp * d.fontScale.coerceIn(1f, 1.3f)).toPx() else 0f }
        val size = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
        val room = with(d) { (34.dp * d.fontScale.coerceIn(1f, 1.3f)).toPx() } // reserved for the whole game: the board never moves when the keys go
        // The loom rolls so that the row where somebody types is in sight; a finger rolls it back to the rows before.
        val used = words[hand].rows.size + if (!words[hand].open) 0 else (if (onWay?.cloth == hand) 1 else 0) + (if (typed != null) 1 else 0) + (if (draft?.cloth == hand) 1 else 0)
        val g = remember(size, d, tries, room, low) { FourGeo(size, d, tries, room, low).also { it.roll = it.rolled(used) } }
        val rolledFor = remember(g) { intArrayOf(-1) }
        LaunchedEffect(g, used, typed, words[hand].rows.size, hand) {
            val to = g.rolled(used)
            if (still || rolledFor[0] != hand) g.roll = to else if (g.roll != to) animate(g.roll, to, animationSpec = tween(300, easing = FastOutSlowInEasing)) { v, _ -> g.roll = v }
            rolledFor[0] = hand
        }

        // Another word comes into the hand: it slides in from the side of its cloth.
        var was by remember { mutableIntStateOf(hand) }
        val slide = remember { Animatable(0f) }
        LaunchedEffect(hand) { if (hand != was && !still) { slide.snapTo(if (hand > was) 1f else -1f); was = hand; slide.animateTo(0f, tween(260, easing = FastOutSlowInEasing)) } else was = hand }

        val breath = rememberBreath(draft != null && !still)
        Weaving(words, hand, typed, onWay, draft, me, other, tries, stirs, shake, { if (was == hand || still) slide.value else if (hand > was) 1f else -1f }, { seats().translate(-at.x, -at.y) }, finder, breath, g, playing)

        // What a finger and a screen reader reach: the loom, the four cloths, and the two small keys.
        val held = words[hand]
        val swiped by rememberUpdatedState(swipe)
        val skips by rememberUpdatedState(skip)
        Place(g.loom, Modifier.testTag("loom").pointerInput(Unit) {
            var way = 0f
            detectHorizontalDragGestures(onDragStart = { way = 0f }, onDragEnd = { if (abs(way) > 44.dp.toPx()) swiped(if (way < 0) 1 else -1) }) { _, by -> way += by }
        }.then(if (g.rolls) Modifier.pointerInput(g) {
            detectVerticalDragGestures { _, by -> g.roll = (g.roll - by / (g.r + g.gap)).coerceIn(0f, g.rolled(g.all)) }
        } else Modifier).pointerInput(Unit) { detectTapGestures { skips() } }.semantics {
            contentDescription = spokenLoom(held, typed, onWay?.takeIf { it.cloth == hand }?.word, tries, names)
            customActions = buildList {
                if (typed?.length == FIVE && playing) add(CustomAccessibilityAction("Send ${typed.uppercase()} as your guess") { enter(); true })
                if (lampOk) add(CustomAccessibilityAction("Use the lamp") { ask(1); true })
                if (keys) add(CustomAccessibilityAction("Stop looking") { ask(2); true })
            }
        })
        words.forEach { w ->
            Place(g.cells[w.n], Modifier.clip(Shape.s).clickable(role = Role.Tab) { skip(); take(w.n) }.clearAndSetSemantics {
                contentDescription = spokenCloth(w, tries, names, if (draft?.cloth == w.n) nameAt(names, other) else null)
                role = Role.Tab; selected = w.n == hand; onClick("Take in hand") { take(w.n); true }
            })
        }
        val roomy = g.tools.width > with(d) { 200.dp.toPx() }
        @Composable fun small(modifier: Modifier, label: String, spoken: String, icon: (DrawScope.(Color) -> Unit)?, press: () -> Unit) = Row(
            modifier.clip(Shape.s).background(c.surface.copy(alpha = 0.92f)).border(1.dp, c.line, Shape.s)
                .clickable(enabled = ready, role = Role.Button, onClick = press).padding(horizontal = if (low) 3.dp else 6.dp).semantics(mergeDescendants = true) { contentDescription = spoken },
            Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
        ) {
            val ink = c.text
            if (icon != null) Canvas(Modifier.size(16.dp)) { icon(ink) }
            if (icon == null || roomy) Whole(label, Type.label.copy(textAlign = TextAlign.Center), color = c.text)
        }
        @Composable fun lampKey(m: Modifier) = small(m, "Lamp", "Lamp: shows one letter for one of the shared rows", { lantern(it) }) { ask(1) }
        @Composable fun stopKey(m: Modifier) = small(m, "Stop", "Stop looking for the words", null) { ask(2) }
        if (low) Place(g.tools) {
            Column(Modifier.fillMaxSize(), Arrangement.spacedBy(6.dp)) {
                if (points != null) Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) { points() }
                if (keys && lampOk) lampKey(Modifier.weight(1f).fillMaxWidth())
                if (keys) stopKey(Modifier.weight(1f).fillMaxWidth())
            }
        } else if (keys && foot > 0f) Place(g.tools) {
            Row(Modifier.fillMaxSize(), Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                val m = Modifier.weight(1f, fill = !roomy).widthIn(min = 40.dp).fillMaxSize()
                if (lampOk) lampKey(m)
                stopKey(m)
            }
        }
    }
}

/** In half a screen: both people's points, one below the other, each with their sign. */
@Composable
private fun SmallPoints(points: List<Int>, names: List<String>, out: (Int) -> String, modifier: Modifier) {
    val c = Ui.c
    Column(modifier, Arrangement.spacedBy(2.dp, Alignment.CenterVertically)) {
        points.forEachIndexed { i, n ->
            Row(Modifier.clearAndSetSemantics { contentDescription = "${nameAt(names, i)}, ${shapeNames.getOrElse(i) { "" }}, ${pointsOf(n)}${out(i)}" }, Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                val dye = seatDye(i).solid
                Canvas(Modifier.size(10.dp)) { seatShape(i, center, size.minDimension * 0.45f, dye) }
                Whole("$n", Type.label, color = c.text)
            }
        }
    }
}

/** A slow breath from 0 to 1 and back while [on]: the sign of the other's hand at work. */
@Composable
private fun rememberBreath(on: Boolean): () -> Float {
    if (!on) return { 0.5f }
    val x = rememberInfiniteTransition(label = "at work").animateFloat(0f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "at work")
    return { x.value }
}

@Composable
private fun Place(r: Rect, modifier: Modifier = Modifier, inside: @Composable () -> Unit = {}) {
    val d = LocalDensity.current
    Box(Modifier.offset { IntOffset(r.left.roundToInt(), r.top.roundToInt()) }.size(with(d) { r.width.toDp() }, with(d) { r.height.toDp() }).then(modifier)) { inside() }
}

@Composable
private fun Weaving(
    words: List<Cloth4>, hand: Int, typed: String?, onWay: Draft?, draft: Draft?, me: Int, other: Int, tries: Int, stirs: List<Animatable<Float, AnimationVector1D>>,
    shake: () -> Float, slide: () -> Float, seats: () -> Rect, finder: (Int) -> Dye, breath: () -> Float, g: FourGeo, playing: Boolean,
) {
    val c = Ui.c
    val measurer = rememberTextMeasurer(128)
    val style = Type.title
    val warm = List(4) { c.players[it] }
    Canvas0(Modifier.fillMaxSize().graphicsLayer {
        // The whole room leans in to the row that is shown.
        val w = words[hand]; val x = stirs[hand].value
        val l = lean(x, w.rows.lastOrNull()?.whole == true) * if (w.rows.lastOrNull()?.by == me) 1f else 0.45f
        rotationX = 3.2f * l; cameraDistance = 14f * density
        scaleX = 1f + 0.018f * l; scaleY = scaleX
    }) {
        val r = g.r
        val round = CornerRadius(minOf(6.dp.toPx(), r * 0.16f))
        val less = CornerRadius(g.small * 0.18f)
        val hair = 1.2.dp.toPx()
        val dashes = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 3.dp.toPx()))
        val made = HashMap<Pair<String, Int>, TextLayoutResult>()
        fun word(s: String, px: Float) = made.getOrPut(s to (px * 4).toInt()) { measurer.measure(s, style.copy(fontSize = px.toSp(), lineHeight = TextUnit.Unspecified, letterSpacing = 0.sp), maxLines = 1, softWrap = false) }
        fun DrawScope.write(s: String, mid: Offset, px: Float, color: Color) { val l = word(s, px); drawText(l, color, Offset(mid.x - l.size.width / 2f, mid.y - l.size.height / 2f)) }

        /** A letter that is what [mark] says, found by whoever [by] is, on a square of the side [u]. */
        fun DrawScope.woven(tl: Offset, u: Float, corner: CornerRadius, mark: Char, ch: Char?, by: Int, lamp: Boolean, turn: Float = 0f) {
            val dy = finder(by); val s = Size(u, u); val mid = tl + Offset(u / 2, u / 2)
            when (mark) {
                'g' -> {
                    drawRoundRect(dy.solid, tl, s, corner)
                    if (u > 14.dp.toPx()) texture(tl, s, corner, 'g', dy.onSolid.copy(alpha = 0.14f))
                    if (lamp || by == LAMP) flame(Offset(tl.x + u * 0.8f, tl.y + u * 0.2f), u * 0.1f, dy.onSolid) else drawCircle(dy.onSolid, u * 0.065f, Offset(tl.x + u * 0.82f, tl.y + u * 0.18f))
                    if (ch != null) write(ch.uppercase(), mid, u * 0.5f, dy.onSolid)
                }
                'y' -> withTransform({ rotate(turn, Offset(mid.x, tl.y)) }) {
                    drawRoundRect(dy.tint, tl, s, corner)
                    texture(tl, s, corner, 'y', dy.solid.copy(alpha = 0.16f))
                    val b = (u * 0.055f).coerceAtLeast(1.6.dp.toPx())
                    drawRoundRect(dy.solid, tl + Offset(b / 2, b / 2), Size(u - b, u - b), corner, style = Stroke(b))
                    drawCircle(dy.solid, u * 0.075f, Offset(tl.x + u * 0.80f, tl.y + u * 0.20f), style = Stroke(u * 0.035f))
                    if (ch != null) write(ch.uppercase(), mid, u * 0.5f, c.text)
                }
                '-' -> { drawRoundRect(c.surface3, tl, s, corner); if (ch != null) write(ch.uppercase(), mid, u * 0.5f, c.text2) }
                else -> drawRoundRect(c.lineStrong.copy(alpha = 0.6f), tl, s, corner, style = Stroke(hair, pathEffect = dashes))
            }
        }

        /** A letter that somebody is typing: on paper, edged with their dye. */
        fun DrawScope.typing(tl: Offset, u: Float, corner: CornerRadius, ch: Char?, dy: Dye, next: Boolean, refused: Boolean = false, lifted: Float = 0f) {
            val at = tl - Offset(0f, lifted * u * 0.06f)
            if (lifted > 0f) drawRoundRect(Color.Black.copy(alpha = 0.12f), tl + Offset(0f, u * 0.05f), Size(u, u), corner)
            drawRoundRect(if (ch != null) c.surface else c.surface.copy(alpha = 0.7f), at, Size(u, u), corner)
            val b = (u * 0.05f).coerceAtLeast(if (ch != null) 1.6.dp.toPx() else hair)
            drawRoundRect(if (refused) c.danger else if (ch != null || next) dy.solid else c.lineStrong, at + Offset(b / 2, b / 2), Size(u - b, u - b), corner, style = Stroke(b))
            if (ch != null) write(ch.uppercase(), at + Offset(u / 2, u / 2), u * 0.5f, c.text)
        }

        onDrawBehind {
            // The cord from the loom to the cloth that is in hand; the other cloths hang before it.
            val seen = 1f - abs(slide())
            val end = Offset(g.right + 0.35f * r, g.beam)
            drawPath(g.cord(hand), c.text.copy(alpha = 0.55f * seen), style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.cornerPathEffect(8.dp.toPx())))

            // ---- the four cloths
            for (w in words) {
                val cell = g.cells[w.n]; val ms = stirs[w.n].value
                val row = w.rows.lastOrNull(); val whole = row?.whole == true
                val ending = When.ends(whole)
                val stirring = ms < ending
                val inHand = w.n == hand
                // A cloth the other one works at stirs on its cords when a row comes in.
                val sway = if (stirring && !inHand) sin(ms / 110f) * 2.4f * (1f - ms / ending) else 0f
                val wrapped = w.state == "found" && (!stirring || ms > When.arrives(4))
                withTransform({ rotate(sway, Offset(cell.center.x, cell.top)) }) {
                    val corner = CornerRadius(10.dp.toPx())
                    if (inHand) drawRoundRect(Color.Black.copy(alpha = if (c.dark) 0.4f else 0.14f), cell.topLeft + Offset(0f, 2.5f.dp.toPx()), cell.size, corner)
                    val dy = finder(w.by)
                    drawRoundRect(if (wrapped) dy.tint else c.surface.copy(alpha = if (inHand) 1f else 0.82f), cell.topLeft, cell.size, corner)
                    if (wrapped) texture(cell.topLeft, cell.size, corner, 'g', dy.solid.copy(alpha = 0.10f))
                    drawRoundRect(if (inHand) c.text else if (wrapped) dy.solid else c.line, cell.topLeft, cell.size, corner, style = Stroke(if (inHand) 2.dp.toPx() else if (wrapped) 1.6.dp.toPx() else 1.dp.toPx()))
                    // The five places: what is on its way there is not there yet.
                    for (j in 0 until FIVE) {
                        val (ch, by) = w.places[j]
                        val tl = g.place(w.n, j)
                        val coming = stirring && row != null && !row.lamp && row.find(j) == 'p' && ms < When.arrives(j)
                        val told = w.open || by != -1 || !stirring
                        if (ch == null || coming || !told) drawRoundRect(c.lineStrong, tl, Size(g.small, g.small), less, style = Stroke(hair, pathEffect = dashes))
                        else if (by == -1) { drawRoundRect(c.lineStrong, tl, Size(g.small, g.small), less, style = Stroke(hair)); write(ch.uppercase(), tl + Offset(g.small / 2, g.small / 2), g.small * 0.56f, c.text2) }
                        else woven(tl, g.small, less, 'g', ch, by, false)
                    }
                    val theirs = draft?.takeIf { it.cloth == w.n && it.word.isNotEmpty() }
                    if (theirs != null) {
                        // Their letters, as they come, in the row where the waiting ones stand.
                        for (j in 0 until FIVE) typing(g.typing(w.n, j), g.typed, less, theirs.word.getOrNull(j), finder(other), j == theirs.word.length)
                    } else {
                        write("${w.n + 1}", g.numeral(w.n), g.bead * 1.5f, if (inHand) c.text else c.text2)
                        val hidden = if (stirring && row != null) (0 until FIVE).filter { row.find(it) == 'n' && ms < When.arrives(it) }.map { row.word[it] }.toMutableList() else mutableListOf()
                        var n = 0
                        if (!wrapped) for ((ch, by) in w.near) {
                            if (row != null && by == row.by && hidden.remove(ch)) { n++; continue }
                            if (n > 4) break
                            val o = g.waiting(w.n, n++); val dn = finder(by)
                            drawCircle(dn.tint, g.bead, o); drawCircle(dn.solid, g.bead * 0.92f, o, style = Stroke((g.bead * 0.16f).coerceAtLeast(1.2.dp.toPx())))
                            write(ch.uppercase(), o, g.bead * 1.15f, c.text)
                        }
                    }
                    if (draft?.cloth == w.n) {
                        val o = g.badge(w.n); val u = 9.dp.toPx(); val dt = finder(other)
                        drawCircle(dt.solid.copy(alpha = 0.16f + 0.2f * breath()), u * (1.1f + 0.25f * breath()), o); drawCircle(c.surface, u, o); drawCircle(dt.solid, u, o, style = Stroke(1.4.dp.toPx())); seatShape(other, o, u * 0.55f, dt.solid)
                    }
                    // The rows that are used, along its hem, each in the dye of whoever wove it.
                    val x0 = g.place(w.n, 0).x; val x1 = g.place(w.n, 4).x + g.small; val each = (x1 - x0) / tries; val y = cell.bottom - cell.height * 0.055f - 1.dp.toPx()
                    for (i in 0 until tries) {
                        val by = w.rows.getOrNull(i)?.by
                        drawLine(if (by == null) c.line else finder(by).solid, Offset(x0 + i * each + each * 0.14f, y), Offset(x0 + (i + 1) * each - each * 0.14f, y), if (by == null) hair else 2.6.dp.toPx(), StrokeCap.Round)
                    }
                    if (wrapped) knot(Offset(cell.right - 9.dp.toPx(), cell.top + 1.dp.toPx()), dy.solid, c.bg, 5.dp.toPx() * settle(((ms - When.arrives(4)) / 400f).coerceIn(0f, 1f)))
                }
            }

            // ---- the loom, with the word in hand
            val w = words[hand]
            val ms = stirs[hand].value
            val last = w.rows.lastIndex
            val lit = w.rows.lastOrNull()
            val whole = lit?.whole == true
            val stirring = ms < When.ends(whole)
            val dx = slide() * g.loom.width * 0.5f
            withTransform({ translate(dx, 0f) }) {
                val ink = c.text.copy(alpha = seen)
                val foot = g.y(tries - 1) + r + 0.18f * r
                val under = if (g.rolls) g.end + 0.1f * r else size.height
                for (j in 0 until FIVE) { val x = g.x(j) + r / 2; drawLine(c.lineStrong.copy(alpha = 0.5f * seen), Offset(x, g.beam), Offset(x, minOf(foot, under)), hair, StrokeCap.Round); if (foot <= under) drawCircle(c.lineStrong.copy(alpha = seen), 2.4.dp.toPx(), Offset(x, foot)) }
                // What is rolled up lies round the beam, a turn for each row, in the dyes of those who wove it.
                if (g.roll > 0f) {
                    val thick = r * (0.10f + 0.05f * g.roll.coerceAtMost(4f))
                    drawRoundRect(c.surface3.copy(alpha = seen), Offset(g.x(0) - 0.12f * r, g.beam - thick / 2), Size(g.right - g.x(0) + 0.24f * r, thick), CornerRadius(thick / 2))
                    for (i in 0 until kotlin.math.ceil(g.roll).toInt().coerceAtMost(w.rows.size)) { val y = g.beam - thick / 2 + thick * (i + 0.5f) / kotlin.math.ceil(g.roll); drawLine(finder(w.rows[i].by).solid.copy(alpha = seen), Offset(g.x(0), y), Offset(g.right, y), hair, StrokeCap.Round) }
                }
                cord(Path().apply { moveTo(g.x(0) - 0.35f * r, g.beam); lineTo(end.x, g.beam) }, ink, (0.08f * r).coerceIn(2.4.dp.toPx(), 4.6.dp.toPx()))
                // On the beam, over each place that is known, its knot in the finder's dye.
                for (j in 0 until FIVE) {
                    val by = w.places[j].second
                    val coming = stirring && lit != null && lit.find(j) == 'p' && ms < Shed.lands(j) + 420
                    drawCircle(if (by != -1 && !coming) finder(by).solid else c.text.copy(alpha = seen), if (by != -1 && !coming) r * 0.11f else r * 0.055f, Offset(g.x(j) + r / 2, g.beam))
                }

                fun row(i: Int) {
                    val q = w.rows[i]; val shown = i == last && stirring; val y = g.y(i) + r / 2
                    val dq = finder(q.by)
                    val share = if (shown) out3((ms / Shed.lands(4)).coerceIn(0f, 1f)) else 1f
                    drawLine(dq.solid.copy(alpha = 0.7f * seen), Offset(g.x(0) - 0.2f * r, y), Offset(g.x(0) - 0.2f * r + (g.right - g.x(0) + 0.4f * r) * share, y), 1.6.dp.toPx(), StrokeCap.Round)
                    val tied = shown && whole && ms > Shed.ROW - 260 // the cord's ends take the places at both sides
                    if (!tied) seatShape(q.by, g.sideOf(i), r * 0.17f, dq.solid.copy(alpha = seen))
                    val before = if (shown) ms else 1e6f
                    if (shown && whole) wholeWord(Rect(g.x(0), g.y(i), g.right, g.y(i) + r), ms, listOf(dq.solid) + warm, c.text, c.bg, true)
                    for (j in 0 until FIVE) {
                        val by = w.owner(i, j)
                        turning(g.tile(i, j), r, round, before, j, if (shown && whole) leap(ms, j, r) else 0f, { typing(it, r, round, q.char(j), dq, false) }) { woven(it, r, round, q.mark(j), q.char(j), by, q.lamp && j == q.pos, if (shown && q.mark(j) == 'y') swing(ms, j) else 0f) }
                    }
                    if (shown) {
                        for (j in 0 until FIVE) if (!q.lamp || j == q.pos) sign(q.mark(j), g.tile(i, j), r, ms, j, finder(w.owner(i, j)).solid, c.text, q.lamp || q.find(j) != '-')
                        for (j in 0 until FIVE) if (q.mark(j) == 'g' && (q.lamp || q.find(j) == 'p')) upTheWarp(Offset(g.x(j) + r / 2, g.y(i)), Offset(g.x(j) + r / 2, g.beam), ms, j, finder(w.owner(i, j)).solid, 1.6.dp.toPx())
                        val k = (ms / Shed.lands(4)).coerceIn(0f, 1f)
                        if (k < 1f) shuttle(Offset(g.x(0) - 0.4f * r + (g.right - g.x(0) + 0.8f * r) * k, y), r * 0.5f, dq.solid, c.bg)
                        if (whole) wholeWord(Rect(g.x(0), g.y(i), g.right, g.y(i) + r), ms, listOf(dq.solid) + warm, c.text, c.bg, false)
                    }
                    if (q.points > 0 && !tied && (!shown || ms >= Shed.ROW - 260)) write("+${q.points}", g.pointsOf(i), r * 0.36f, if (c.dark) dq.onCloth else c.text)
                }
                fun near(i: Int) = !g.rolls || i > g.roll - 1f && i < g.roll + g.rows
                fun rest() {
                    for (i in 0 until last) if (near(i)) row(i)
                    if (lit != null && !stirring && near(last)) row(last)
                    // Rows nobody has woven yet.
                    for (i in w.rows.size until tries) if (near(i)) for (j in 0 until FIVE) { val o = g.tile(i, j); drawRoundRect(c.surface.copy(alpha = 0.55f * seen), o, Size(r, r), round); drawRoundRect(c.line.copy(alpha = seen), o, Size(r, r), round, style = Stroke(hair)) }
                }
                fun kept(draw: () -> Unit) = if (g.rolls) clipRect(-size.width, g.beam + 0.1f * r, 2 * size.width, under) { draw() } else draw()
                kept { rest() }
                if (lit != null && stirring) {
                    val by = lean(ms, whole) * if (lit.by == me) 1f else 0.45f
                    dusk(Rect(g.x(0) - 0.4f * r, g.y(last), g.right + 0.4f * r, g.y(last) + r), by, c.bg, c.dark)
                    row(last)
                }
                // Letters on their way and letters being typed, each in the next free row: mine first, below them the other one's.
                if (w.open) kept {
                    var slot = w.rows.size
                    if (onWay?.cloth == hand && slot <= tries) { val i = slot++; for (j in 0 until FIVE) typing(g.tile(i, j), r, round, onWay.word.getOrNull(j), finder(me), false, lifted = 1f); shuttle(Offset(g.x(0) - 0.4f * r, g.y(i) + r / 2), r * 0.5f, finder(me).solid, c.bg) }
                    if (typed != null && slot < tries) {
                        val i = slot++; val sh = shake().dp.toPx()
                        for (j in 0 until FIVE) typing(g.tile(i, j) + Offset(sh, 0f), r, round, typed.getOrNull(j), finder(me), j == typed.length, abs(sh) > 0.4f && j < typed.length)
                        seatShape(me, g.sideOf(i), r * 0.17f, finder(me).solid)
                    }
                    if (draft?.cloth == hand && slot <= tries) {
                        for (j in 0 until FIVE) if (slot < tries || draft.word.isNotEmpty()) typing(g.tile(slot, j), r, round, draft.word.getOrNull(j), finder(other), j == draft.word.length)
                        val o = g.sideOf(slot)
                        drawCircle(finder(other).solid.copy(alpha = 0.14f + 0.2f * breath()), r * 0.3f, o); seatShape(other, o, r * 0.17f, finder(other).solid)
                    }
                }
            }

            // ---- what was found flies to its cloth, and the points to whoever found it
            for (x in words) {
                val t = stirs[x.n].value; val q = x.rows.lastOrNull() ?: continue
                if (t >= When.ends(q.whole)) continue
                val i = x.rows.lastIndex; val inHand = x.n == hand; val dq = finder(q.by)
                if (inHand && !q.lamp) {
                    var n = x.near.size - q.finds.count { it == 'n' }.coerceAtMost(x.near.size)
                    for (j in 0 until FIVE) {
                        val k = ((t - When.flies(j)) / When.FLY).coerceIn(0f, 1f)
                        val from = g.tile(i, j) + Offset(r / 2, r / 2)
                        if (q.find(j) == 'p') flight(from, g.place(x.n, j) + Offset(g.small / 2, g.small / 2), k, dq.solid, r, g.small / r) { o, s -> woven(o - Offset(r * s / 2, r * s / 2), r * s, CornerRadius(round.x * s), 'g', q.char(j), q.by, false) }
                        else if (q.find(j) == 'n') { val to = g.waiting(x.n, n++.coerceIn(0, 4)); flight(from, to, k, dq.solid, r, g.bead * 2 / r) { o, s -> drawCircle(dq.tint, r * s / 2, o); drawCircle(dq.solid, r * s * 0.46f, o, style = Stroke(r * s * 0.08f)); write(q.char(j)!!.uppercase(), o, r * s * 0.55f, c.text) } }
                    }
                }
                if (q.points > 0) {
                    val k = ((t - When.counts(q.whole)) / When.COUNT).coerceIn(0f, 1f)
                    val place = seats()
                    val half = if (place.width > 1f && place.height > 1f) Offset(place.left + place.width * (0.25f + 0.5f * q.by), place.center.y) else Offset(size.width * (0.25f + 0.5f * q.by), -14.dp.toPx())
                    val from = if (inHand) g.pointsOf(i) else g.cells[x.n].center
                    val u = maxOf(r, 30.dp.toPx())
                    flight(from, half, k, dq.solid, u, 0.8f) { o, s -> drawCircle(dq.solid, u * 0.5f * s, o); drawCircle(dq.onSolid.copy(alpha = 0.5f), u * 0.43f * s, o, style = Stroke(1.dp.toPx(), pathEffect = dashes)); write("+${q.points}", o, u * 0.42f * s, dq.onSolid) }
                }
            }
        }
    }
}

/** A place to draw in, with what is worked out once for its size. */
@Composable
private fun Canvas0(modifier: Modifier, draw: androidx.compose.ui.draw.CacheDrawScope.() -> androidx.compose.ui.draw.DrawResult) = androidx.compose.foundation.layout.Spacer(modifier.drawWithCache(draw))

// ---- for whoever does not see the screen

private fun spokenRow(r: Row4, names: List<String>) =
    if (r.lamp) "${nameAt(names, r.by)}, lamp: ${r.letter.uppercase()} at place ${r.pos + 1}"
    else "${nameAt(names, r.by)}, " + (0 until FIVE).joinToString(", ") { "${r.char(it)?.uppercase()} ${markWords(r.mark(it))}" } + ", ${pointsOf(r.points)}"

private fun spokenLoom(w: Cloth4, typed: String?, onWay: String?, tries: Int, names: List<String>) = buildString {
    append("${w.name} in your hand. ")
    w.rows.forEachIndexed { i, r -> append("Row ${i + 1}: ${spokenRow(r, names)}. ") }
    if (!w.open) append(if (w.by >= 0) "Found by ${within(nameAt(names, w.by))}: ${w.answer.uppercase()}." else "Closed. The word was ${w.answer.uppercase()}.")
    else { append("${tries - w.rows.size} of $tries shared rows left."); if (onWay != null) append(" On its way: ${onWay.uppercase().toList().joinToString(" ")}."); if (typed != null) append(" You are typing: " + if (typed.isEmpty()) "nothing yet." else typed.uppercase().toList().joinToString(" ") + ".") }
}

private fun spokenCloth(w: Cloth4, tries: Int, names: List<String>, there: String?) = buildString {
    append("${w.name}: ")
    when { w.by >= 0 -> append("${w.answer.uppercase()}, found by ${within(nameAt(names, w.by))}"); !w.open -> append("closed, it was ${w.answer.uppercase()}"); else -> {
        append("row ${w.rows.size + 1} of $tries. ")
        val placed = w.places.withIndex().filter { it.value.first != null }
        append(if (placed.isEmpty()) "No letter in its place yet" else placed.joinToString(", ") { (i, p) -> "letter ${i + 1} is ${p.first!!.uppercase()}" })
        if (w.near.isNotEmpty()) append(". Also in the word: " + w.near.joinToString(", ") { it.first.uppercase() })
        if (there != null) append(". $there is typing here")
    } }
}

// ---- the closing page: who found what

/** For each person their points and what they are made of; then the four words, every letter in the dye of whoever was first with it. */
@Composable
internal fun FourResult(words: List<Cloth4>, players: List<JsonObject>, names: List<String>) {
    val c = Ui.c
    val finder = finders()
    Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().clip(Shape.l).background(c.surface).padding(14.dp).testTag("who found what"), Arrangement.spacedBy(12.dp)) {
        players.indices.sortedByDescending { players[it].int("points", 0) }.forEach { i ->
            val p = players[i]
            Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
                FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Arrangement.Center, itemVerticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Mark(i, 20.dp); Say(nameAt(names, i), Type.titleSmall, color = c.text, lines = 1) }
                    Say(pointsOf(p.int("points", 0)), Type.title, color = c.text, lines = 1)
                }
                // Each find is one piece: a line ends between two of them, never inside one.
                Say(listOf(count(p.int("words", 0), "word"), count(p.int("letters", 0), "letter") + " found", "${p.int("placed", 0)} placed").joinToString("\u00a0\u00b7 ") { it.replace(' ', '\u00a0') }, Type.bodySmall, color = c.text2)
            }
        }
        words.chunked(2).forEach { two ->
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) { two.forEach { w -> WordOf(w, names, finder, Modifier.weight(1f)) } }
        }
    }
}

private fun count(n: Int, what: String) = if (n == 1) "1 $what" else "$n ${what}s"

@Composable
private fun WordOf(w: Cloth4, names: List<String>, finder: (Int) -> Dye, modifier: Modifier) {
    val c = Ui.c
    val told = w.places.mapIndexed { i, (ch, by) -> "${ch?.uppercase()} " + if (by >= 0) "by ${within(nameAt(names, by))}" else if (by == LAMP) "by the lamp" else "not found" }.joinToString(", ")
    Column(modifier.semantics(mergeDescendants = true) { contentDescription = "${w.answer.uppercase()}: $told" }, Arrangement.spacedBy(4.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val side = minOf((maxWidth - 12.dp) / FIVE, 34.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                w.places.forEach { (ch, by) ->
                    val dy = finder(by)
                    Box(Modifier.size(side).clip(Shape.xs).then(if (by == -1) Modifier.border(1.2.dp, c.lineStrong, Shape.xs) else Modifier.cloth(dy.solid)), Alignment.Center) {
                        val px = with(LocalDensity.current) { (side * 0.56f).toSp() } // as large as its square, whatever the size of text
                        Say(ch?.uppercase() ?: "", Type.title.copy(fontSize = px, lineHeight = TextUnit.Unspecified), color = if (by == -1) c.text2 else dy.onSolid, lines = 1)
                    }
                }
            }
        }
        Whole(if (w.by >= 0) "${nameAt(names, w.by)}, row\u00a0${w.rows.size}" else if (w.state == "closed") "Not found" else "Left open", Type.meta, color = c.text2, lines = 2)
    }
}
