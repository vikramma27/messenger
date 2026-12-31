package app.relay.games

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import app.relay.ui.forText
import app.relay.ui.haptics
import app.relay.ui.knot
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.put

// Hushword together: one game is four hidden words, one after the other. Everybody at the table looks for the same word at the same time, on rows
// all of them share: the loom, large, with that word on it. Above it (or beside it, where that leaves the letters larger) runs the way through the
// game, four small cloths: the done ones folded and tied, with their word and whose it is, the one on the loom, and the closed ones still to come.
// One guesses after the other (at a table with an older app all at once): the row for the next guess wears the dye of whoever has the turn, their letters
// appear in it one by one, and a shuttle carries the turn over. The words of a game have four to six letters; a square is sewn on or taken off between them.
// When a word is done, its scene plays, what it brought takes the place of the keys, and the next one is strung by itself, for all at once.
// Here colour says who and form says what: everything found wears the dye of whoever found it first. In its place = full dye, plain
// weave and a closed knot; elsewhere in the word = a ring of the dye, twill and an open ring; not in the word = bare paper.
// Alone nobody has to be told apart, so there colour says what: green in its place, yellow elsewhere in the word, grey not in it. The forms stay, for eyes that do not tell the two apart.

/** What the service calls the game while four words are played. */
internal const val FOUR = "words4"
private const val WORDS = 4
/** Instead of a seat: the lamp showed it, and nobody has points for it. */
private const val LAMP = -2

/** One row that all share: a guess, or a letter the lamp showed ([pos]). [finds]: p first in its place, n first shown to be in the word. */
internal class Row4(val by: Int, val word: String, val marks: String, val finds: String, val points: Int, val pos: Int, val letter: Char) {
    val lamp get() = pos >= 0
    fun char(j: Int): Char? = if (lamp) letter.takeIf { j == pos } else word.getOrNull(j)
    fun mark(j: Int): Char = if (lamp) (if (j == pos) 'g' else ' ') else marks.getOrElse(j) { ' ' }
    fun find(j: Int): Char = finds.getOrElse(j) { '-' }
    val whole get() = !lamp && marks.isNotEmpty() && marks.all { it == 'g' }
}

/** One of the four words as everybody sees it: "coming", "open", "found", "closed" (nobody found it) or "left" (the game was over before). [places]: the letter of each place once it is known, and who found it. [near]: letters that still wait for their place. [size]: so many letters it has. */
internal class Cloth4(val n: Int, val state: String, val by: Int, val rows: List<Row4>, val places: List<Pair<Char?, Int>>, val near: List<Pair<Char, Int>>, val answer: String, val fit: Int, val lamp: Boolean, val size: Int = FIVE) {
    val open get() = state == "open"
    val name get() = "Word ${n + 1}"
    /** Whose dye the letter at [j] of row [i] wears: whoever was first with it. */
    fun owner(i: Int, j: Int): Int {
        val row = rows[i]
        if (row.mark(j) == 'g') return places[j].second.let { if (it == -1) row.by else it }
        for (r in rows.take(i + 1)) for (x in 0 until size) if (r.char(x) == row.char(j) && (r.lamp || r.find(x) != '-')) return if (r.lamp) LAMP else r.by
        return row.by
    }
    /** What is known of each letter: its mark and who found it. */
    fun letters(upTo: Int = rows.size): Map<Char, Pair<Char, Int>> {
        val m = HashMap<Char, Pair<Char, Int>>()
        fun rank(x: Char?) = when (x) { 'g' -> 3; 'y' -> 2; '-' -> 1; else -> 0 }
        rows.take(upTo).forEachIndexed { i, r -> for (j in 0 until size) { val ch = r.char(j) ?: continue; if (rank(r.mark(j)) > rank(m[ch]?.first)) m[ch] = r.mark(j) to owner(i, j) } }
        return m
    }
}

/** How many letters each of the four words has; a service from before says nothing, and there they have five. */
internal fun sizesOf(game: JsonObject): List<Int> = game.ints("letters").let { l -> List(WORDS) { (l.getOrNull(it) ?: FIVE).coerceIn(4, 6) } }

internal fun cloths(game: JsonObject, sizes: List<Int> = sizesOf(game)): List<Cloth4> = game.objs("cloths").take(WORDS).mapIndexed { n, w ->
    val size = sizes[n]
    Cloth4(
        n, w.str("state"), w.int("by"),
        w.objs("rows").map { r -> Row4(r.int("by"), r.str("word").lowercase(), r.str("marks"), r.str("finds"), r.int("points", 0), r.int("pos"), r.str("letter").firstOrNull() ?: ' ') },
        List(size) { i -> w.objs("places").getOrNull(i)?.let { it.str("letter").firstOrNull() to it.int("by") } ?: (null to -1) },
        w.objs("near").mapNotNull { x -> x.str("letter").firstOrNull()?.let { it to x.int("by") } },
        w.str("answer"), w.int("fit"), w.flag("lamp"), size,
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
    // The fifth and the sixth at the table: the colours their signs have everywhere, on the same grounds as the others'.
    val seats = List(4) { seatDye(it) } + Dye("", seatColor(4), c.onDanger, c.danger.copy(alpha = 0.16f).compositeOver(c.surface), c.bg, c.surface2, c.text) + Dye("", seatColor(5), c.bg, c.surface3, c.bg, c.surface2, c.text)
    val plain = remember(c) { Dye("", c.ink, c.onInk, c.surface3, c.bg, c.surface2, c.text) } // ink: no seat has it, and it is not the bare cloth of a letter that is not in the word
    return { by -> seats.getOrNull(by) ?: plain }
}

/** For one alone: green, yellow and grey, by what a letter is. Null for several: there colour says who. */
@Composable
internal fun rememberHue(alone: Boolean): ((Char) -> Dye)? {
    val c = Ui.c
    return remember(c, alone) {
        if (!alone) return@remember null
        fun dye(x: Color, on: Color) = Dye("", x, on, x.copy(alpha = 0.18f).compositeOver(c.surface), c.bg, x, on)
        val green = dye(c.cards.green, c.cards.onYellow); val yellow = dye(c.cards.yellow, c.cards.onYellow); val grey = dye(lerp(c.surface3, c.text2, 0.22f), c.text);
        { mark: Char -> when (mark) { 'g' -> green; 'y' -> yellow; else -> grey } }
    }
}

/**
 * The letters somebody else types, as they appear here: one after the other, also when several arrived in one sign, and for a computer
 * player, whose letters come all at once, at the uneven pace of a hand.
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
            if (shown!!.word != target.word) delay(if (slow) HAND[shown!!.word.length % HAND.size] else 60L)
        }
    }
    return if (target == null) null else shown
}
/** How long a computer player looks for the next key, in ms. All its letters stand there well before its guess lands (5 moments of 0.9 s in the service). */
private val HAND = longArrayOf(560, 510, 400, 640, 470, 520)

@Composable
fun FourWords(t: Table, names: List<String>, busy: Boolean, send: (JsonObject) -> Unit, header: @Composable () -> Unit, hints: Boolean = false) {
    val game = t.game ?: return
    val sizes = remember(game) { sizesOf(game) }
    val words = remember(game) { cloths(game, sizes) }
    val places = Draft.placesOf(sizes) // the digits of the signal that tells the letters
    if (words.size < WORDS) return
    val me = t.you
    val seats = t.seats.orEmpty()
    val players = game.objs("players")
    val others = players.indices.filter { it != me }
    val over = game.str("phase") == "over"
    val between = game.str("phase") == "between" // a word is done, and everybody looks at it until the next one begins
    val at = game.int("at", 0).coerceIn(0, WORDS - 1)
    val now = words[at]
    val mine = players.getOrNull(me)
    val playing = !over && t.status == "playing" && mine != null && !mine.flag("done")
    /** One guesses after the other: whose turn it is, and the how manieth of the game. */
    val nth = game.int("nth"); val turns = nth >= 0
    val turn = if (turns && !between && !over) game.int("turn") else -1
    val mayType = playing && now.open && (!turns || turn == me)
    val tries = game.int("tries", 7).coerceIn(1, 12)
    val par = game.int("par", tries).coerceIn(1, tries) // alone: the rows below it are extra time
    val alone = players.size == 1
    val still = Ui.still
    val tap = haptics()
    val scope = rememberCoroutineScope()
    val tell = LocalTell.current
    val skipped = LocalSkipped.current

    /** A word that is done and is looked at once more; -1: the one everybody is looking for. The next word ends it. */
    var again by rememberSaveable { mutableIntStateOf(-1) }
    var againFrom by rememberSaveable { mutableIntStateOf(at) }
    val hand = if (againFrom == at && again in 0 until at) again else at
    /** What this person has typed, and for which word: with that word it goes. It stays when the app lock closes over the table. */
    var typed by rememberSaveable { mutableStateOf("") }
    var typedFor by rememberSaveable { mutableIntStateOf(at) }
    fun letters() = if (typedFor == at && now.open) typed else ""
    fun type(s: String) { typed = s; typedFor = at }
    val held = words[hand]
    val done = players.map { it.flag("done") }

    // ---- what is on its way to the service
    var travelling by remember { mutableStateOf<Draft?>(null) }
    var queued by rememberSaveable(stateSaver = Saver<Draft?, Int>({ it?.digits(6) ?: -1 }, { Draft.of(it, 6) })) { mutableStateOf<Draft?>(null) } // sent while the last one was still on its way, or without a connection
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
    fun backTo(d: Draft) { if (d.cloth == at && now.open && letters().isEmpty()) type(d.word) }
    LaunchedEffect(game, busy, playing) {
        travelling?.let { d ->
            if (words[d.cloth].rows.any { it.by == me && it.word == d.word }) travelling = null
            else if (!busy) { travelling = null; backTo(d) } // refused, or lost: the letters come back
        }
        if (busy || !playing) return@LaunchedEffect
        val q = queued; val w = waits
        queued = null; waits = null
        if (q != null) { note = null; if (turns && !mayType) backTo(q) else if (q.cloth != at || !now.open) note = "${words[q.cloth].name} is closed already" else if (tried(q) != null) { backTo(q); refuse(triedWords(q)!!) } else go(q) }
        else if (w == "lamp" && now.lamp && mayType) send(action("lamp") { put("cloth", at) })
        else if (w == "stop") send(action("stop"))
    }
    // With the next word its own notes begin.
    LaunchedEffect(at) { if (againFrom != at) { againFrom = at; again = -1 }; if (typedFor != at) { typed = ""; typedFor = at; note = null; if (asked == 1) asked = 0 } }

    // ---- what the others type, and what they are told of my typing
    val onWay = travelling ?: queued
    val said = when { !mayType && !(turns && onWay != null) -> Draft(at, ""); letters().isEmpty() && onWay?.cloth == at -> onWay; else -> Draft(at, letters()) }
    LaunchedEffect(said, alone) { if (!alone) tell("draft", said.digits(places)) }
    val here = LocalHere.current
    LaunchedEffect(here) { if (here != null && !alone) tell("draft", -1) } // whoever comes (back) says what is typed and asks for the others'
    val heard = LocalDrafts.current
    val live = HashMap<Int, Draft>()
    for (i in others) key(i) {
        val d = heard[i]?.let { Draft.of(it, places) }?.takeIf { d -> !over && !done[i] && (!turns || i == turn) && d.cloth == at && now.open && now.rows.none { it.by == i && it.word == d.word } }
        lettersOf(d, seats.getOrNull(i)?.bot == true)?.let { live[i] = it }
    }
    /** The one whose letters stand on the loom itself, in the row they are for: whoever has the turn; where all guess at once, the other one of two. */
    val other = if (turns) (if (turn == me) -1 else turn) else if (players.size == 2) others.last() else -1
    val typists = others.filter { !done[it] && !over }

    // ---- the turn goes over: the shuttle runs once along the row for the next guess, in the dye of whoever has it now. Nobody waits for it.
    val firstTurn = remember(t.id) { nth }
    val handing = remember(t.id, nth) { Animatable(if (still || !turns || nth == firstTurn || turn < 0) 1f else 0f) }
    LaunchedEffect(handing) { if (nth != firstTurn) note = null; if (handing.value < 1f) { if (turn == me) tap.play(Tap.START); handing.animateTo(1f, tween(HANDING, easing = LinearEasing)) } else if (still && turn == me && nth != firstTurn) tap.play(Tap.START) }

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
    // While I type, my line comes first: what the others found steps back, and what is no letter loses its outline. An answer brings everything forward for as long as it is shown.
    val quiet = playing && now.open && calm && (letters().isNotEmpty() || onWay?.cloth == at)
    val hush = animateFloatAsState(if (quiet) 1f else 0f, if (still) snap() else tween(240), label = "hush")
    // The points are counted when they have arrived.
    val shownPoints by remember(stirs, players) {
        derivedStateOf {
            players.mapIndexed { i, p ->
                p.int("points", 0) - words.sumOf { w -> val r = w.rows.lastOrNull(); if (r != null && r.by == i && stirs[w.n].value < When.counts(r.whole) + When.COUNT * 0.86f) r.points else 0 }
            }
        }
    }
    // What the word brought takes the place of the keys as soon as its scene has shown it; until then nobody misses them, the word is closed.
    val carded by remember(stirs, between) { derivedStateOf { between && stirs[at].value >= now.rows.lastOrNull().let { if (it?.whole == true) Shed.ROW + 900 else Shed.ROW } } }

    fun take(k: Int) {
        if (k > at) { note = "${words[k].name} comes after ${now.name.lowercase()}"; return }
        val to = if (k == at) -1 else k
        if (hand != k) { again = to; againFrom = at; note = null; asked = 0; tap.play(Tap.PICK) }
    }
    /** The keys rest while somebody else guesses; a touch says who. */
    fun rests(): Boolean { if (mayType) return false; if (playing && turn >= 0) { again = -1; note = guessing(names, turn) }; return true }
    fun letter(ch: Char) {
        if (rests()) return
        again = -1 // whoever types is back at the word that is looked for
        if (letters().length >= now.size) return
        type(letters() + ch)
        note = null
        tap.play(Tap.PICK)
    }
    fun back() { if (rests()) return; again = -1; if (letters().isNotEmpty()) { type(letters().dropLast(1)); note = null } }
    fun enter() {
        val d = Draft(at, letters())
        when {
            between || rests() -> return
            d.word.length < now.size -> refuse("${spelt(now.size)} letters, please")
            tried(d) != null -> refuse(triedWords(d)!!)
            queued != null -> refuse("Your last guess is still on its way")
            busy -> { again = -1; queued = d; type(""); note = if (travelling != null) "Sending as soon as the last guess is in" else "Sending as soon as the connection is back"; tap.play(Tap.PICK) }
            else -> { again = -1; tap.play(Tap.SEND); type(""); go(d) }
        }
    }
    val lampOk = hints && mayType && now.lamp
    fun lamp() { asked = 0; if (busy) waits = "lamp" else if (lampOk) send(action("lamp") { put("cloth", at) }) else refuse("The lamp cannot be lit now") }
    fun stop() { asked = 0; if (busy) waits = "stop" else if (playing) send(action("stop")) }
    val fingers = remember { Hand() }
    SideEffect { fingers.letter = { letter(it) }; fingers.enter = { enter() }; fingers.back = { back() }; fingers.lamp = { lamp() }; fingers.stop = { stop() } }

    // ---- the line of what happens: after the reveal has shown it, never before
    var told by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(t.rev) {
        val e = t.events.orEmpty()
        if (e.any { it.type == "next" }) told = null
        val row = e.lastOrNull { it.type == "guess" || it.type == "lamp" }?.let { words.getOrNull(it.d.int("cloth"))?.let { w -> w.rows.getOrNull(it.d.int("row"))?.let { r -> tellOf(r, w, names) } } }
        val text = e.lastOrNull { it.type == "stopped" || it.type == "forfeit" }?.let { x -> if (x.type == "stopped") (if (x.seat == me) "You have stopped" else "${nameAt(names, x.seat)} has stopped. You play on.") else "${nameAt(names, x.seat)} left." }
            ?: e.lastOrNull { it.type == "passed" }?.let { x -> (if (x.seat == me) "Your time is up. " else "${nameAt(names, x.seat)}: time is up. ") + if (turn == me) "Now it is your turn." else if (turn >= 0) "${guessing(names, turn)}." else "" }
            ?: row?.let { if (e.any { x -> x.type == "closed" }) "$it. The rows are full: it was ${words[e.last { x -> x.type == "closed" }.d.int("cloth", 0).coerceIn(0, 3)].answer.uppercase()}" else it }
        if (text != null) { if (!still && row != null) delay(Shed.ROW - 200L); told = text }
        if (told != null) { delay(6000); told = null }
    }
    // Neither this line nor the keys know what a row has brought before its letters have turned over.
    val turned by remember(stirs) { derivedStateOf { stirs[at].value >= Shed.lands(now.size - 1) } }
    val status = note ?: told ?: when {
        over || !playing && hand == at || !turned && hand == at -> ""
        hand != at -> "${held.name}: ${held.answer.uppercase()}, ${if (held.by >= 0) "found by ${within(nameAt(names, held.by))}" else "not found"}"
        between -> ""
        now.rows.size >= par && playing -> "${now.name} of $WORDS, extra time: row ${now.rows.size + 1} of $tries"
        hints && now.fit >= 0 && now.rows.isNotEmpty() && game.flag("twist") -> (if (turns && turn == me) "Your turn \u00b7 " else "${now.name} of $WORDS: ") + if (now.fit == 1) "one word still fits" else "${now.fit} words still fit"
        else -> (if (turns && turn == me) "Your turn" else "${now.name} of $WORDS") + " \u00b7 " + if (places == 6 && now.rows.isEmpty()) "${spelt(now.size).lowercase()} letters" else "row ${now.rows.size + 1} of $tries"
    }

    val known = remember(now, turned) { now.letters(if (turned) now.rows.size else (now.rows.size - 1).coerceAtLeast(0)) }
    val finder = finders(); val hue = rememberHue(alone)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val c = Ui.c
    BoxWithConstraints(
        Modifier.fillMaxSize().focusRequester(focus).onKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
            when (e.key) {
                Key.Enter, Key.NumPadEnter -> { enter(); true }
                Key.Backspace -> { back(); true }
                Key.DirectionRight -> { if (hand < at) take(hand + 1); true }
                Key.DirectionLeft -> { if (hand > 0) take(hand - 1); true }
                else -> { val ch = e.utf16CodePoint.toChar().lowercaseChar(); if (ch in 'a'..'z') { letter(ch); true } else false }
            }
        }.focusable(),
    ) {
        // Half a screen: all of the height goes to the word. The points stand beside it, and what happens is said over the board for a moment.
        // The same on a phone that lies down as soon as the column beside the board has no room for points, news and whole keys.
        val inCall = LocalCallRoom.current != null
        val clock = LocalTurnSeconds.current > 0 || LocalTurnClock.current.let { it != null && it.total > 0 } // also between two words, when nobody has a time: the line stays
        val fs = LocalDensity.current.fontScale.coerceIn(1f, 1.5f)
        val most = if (maxHeight < 600.dp) 42.dp else if (maxHeight < 760.dp) 48.dp else 54.dp
        val lying = maxWidth > maxHeight && maxWidth >= 584.dp
        // More than two: where the points stand each has a strip with the letters they are typing. In a call the places with the faces tell them.
        val crowd = players.size > 2
        val strip = crowd && !turns // with turns only one types, and their letters stand on the loom
        val head = if (inCall) 0.dp else (if (strip) handsHigh(players.size, if (lying) sideColumn(maxWidth) else minOf(maxWidth - 16.dp, 720.dp)) else 58.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.6f)) + 8.dp
        val full = sideKeys(maxHeight, head, statusHigh, most)
        val cramped = lying && (!full.offer || full.keys < 36.dp)
        // Lying down with a crowd the line of news gives way first: the strips with the letters are worth more than it, and it is then said over the board.
        val strips = cramped && strip && !inCall && (maxHeight - 24.dp - head - (if (clock) statusHigh + 8.dp else 0.dp) - 12.dp) / 3 >= 34.dp
        val low = cramped && !strips || !lying && maxWidth < 584.dp && (maxHeight < 340.dp || strip && !inCall && maxHeight - head - statusHigh - most * 3 - 40.dp < 170.dp)
        // On a small phone the points stand beside the words and the way of the four cloths is lower, before the letters get small; the keys stay as large as they are.
        val packed = turns && !lying && !low && maxWidth < 584.dp && (maxHeight - head - statusHigh - most * 3 - 40.dp).let { (it - minOf(it * 0.15f, 72.dp) - 22.dp) / (0.55f + tries * 1.1f) } < 31.dp
        val side = if (cramped) sideKeys(maxHeight, if (strips) head else 0.dp, if (clock) statusHigh else 0.dp, most) else full
        val keyHeight = if (lying) side.keys else if (low) 34.dp else most
        val fewest = if (cramped) 126.dp + side.news + (if (clock) 8.dp else 0.dp) + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() else 250.dp + if (low && clock) statusHigh + 6.dp else 0.dp // with a timer the line of news is there too
        val asking = if (asked == 1 && lampOk || asked == 2 && playing) asked else 0
        var row by remember { mutableStateOf(Rect.Zero) } // where the places with the points stand, in the page
        val chips = players.indices.map { i -> val n = shownPoints.getOrElse(i) { 0 }; SeatChip(i, nameAt(names, i), if (strip && inCall && i != me && !live[i]?.word.isNullOrEmpty()) live[i]!!.word.uppercase().toList().joinToString(" ") else pointsOf(n) + if (players[i].flag("out")) ", left" else if (players[i].flag("done") && !over) ", stopped" else "", i == turn, if (alone || strip && inCall && i != me && !live[i]?.word.isNullOrEmpty()) null else Points(n, 0, Stuff.LETTER, pointsOf(n))) }
        val ended = over && t.status == "done"
        val keyFirst = maxHeight < 660.dp || players.size > 3 || LocalDensity.current.fontScale > 1.3f
        // The closing page tells all four words and who found what: the loom, half covered by its cards, steps back.
        val stands by animateFloatAsState(if (ended && calm && LocalEnding.current == null) 0f else 1f, tween(if (still) 0 else 420), label = "the loom steps back")
        // Lower than that it does not get smaller any more: the page is moved with a finger.
        CompositionLocalProvider(LocalCallStrip provides LocalCallStrip.current.takeIf { !lying || side.offer }) { Box(if (maxHeight < fewest && !ended) Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).height(fewest) else Modifier.fillMaxSize()) { GameStage(
            kind = "words",
            opening = if (words.all { it.rows.isEmpty() } && at == 0 && !over) t.id else null,
            cast = players.indices.map { it to nameAt(names, it) },
            ending = if (ended) (if (alone) aloneFinish(words, players[0], par) else finishOf(FOUR, game.obj("result"), names, me, winLine(players, me))) else null,
            ready = calm,
            // Where not all of it has room, the score and "Play again" come first: nobody has to look for the next round below the edge.
            header = {
                val part = LocalEndPart.current
                if (part == EndPart.MORE) return@GameStage Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) { header(); FourResult(words, players, names, LocalDensity.current.fontScale <= 1.3f, par) }
                if (part != EndPart.ALL) return@GameStage header()
                val table = (LocalLow.current || players.size > 2) && LocalDensity.current.fontScale <= 1.3f
                Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) { if (keyFirst) header(); FourResult(words, players, names, table, par); if (!keyFirst) header() }
            },
            light = if (turn >= 0) seatColor(turn) else Color.Unspecified,
            seats = if ((low || packed) && !inCall) null else { { Box(Modifier.onGloballyPositioned { row = it.boundsInRoot() }) { if (strip && !inCall) Hands(chips, names, shownPoints, { i -> if (i == me) said.word else live[i]?.word.orEmpty() }, finder, me, quiet) { hush.value } else SeatRow(chips, seats.map { it.account }) } } },
            square = false,
            stacked = true, // the loom is higher than wide: beside a column of keys an upright tablet left a third of its room empty
            closing = true,
            least = 236.dp,
            controlsHeight = (keyHeight * 3 + 12.dp) / fs, // the keys do not grow with the size of text: what they do not need is the board's
            status = if ((low || strips) && !clock) null else { { StatusLine(status, if (lying) Modifier.height(side.news) else Modifier) } },
            controls = {
                if (carded) WordDone(now, words.getOrNull(at + 1), at, par, t, players, names, finder)
                else if (playing) RestingKeys(turns && !mayType && now.open) { Keys(known.mapValues { it.value.first }, keyHeight, true, mayType && letters().length == now.size, { fingers.letter(it) }, { fingers.enter() }, { fingers.back() }, if (hue != null) known.mapValues { hue(it.value.first) } else known.filterValues { it.first != '-' }.mapValues { finder(it.value.second) }, now.size, hue != null) }
                else if (!over) Box(Modifier.fillMaxSize(), Alignment.Center) { Say("You have stopped. ${if (typists.size == 1) "${nameAt(names, typists[0])} goes on" else "The others go on"}; at the end all four words are shown.", Type.body, Modifier.padding(horizontal = 20.dp), c.text2, align = TextAlign.Center) }
            },
            over = {
                if (asking != 0) Box(Modifier.fillMaxSize(), Alignment.BottomCenter) {
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                        Controls(asking, busy, { asked = it }, { fingers.lamp() }, { fingers.stop() }, if (alone) "The lamp shows one letter of this word in its place. It takes one of the rows and earns no points." else "The lamp shows ${if (players.size == 2) "both" else "all"} of you one letter of this word in its place. It takes one of the shared rows and earns no points.", if (alone) "Stop here and see all four words? What you have found stays yours." else "Stop here? ${if (typists.size == 1) "${nameAt(names, typists[0])} goes" else "The others go"} on without you. What you have found stays yours.", "Stop")
                    }
                } else if ((low || strips) && !clock && !carded) (note ?: told?.takeIf { letters().isEmpty() })?.let { Whole(it, Type.bodySmall.copy(textAlign = TextAlign.Center), Modifier.clip(Shape.s).background(c.surface).border(1.dp, c.line, Shape.s).padding(horizontal = 12.dp, vertical = 6.dp).semantics { liveRegion = LiveRegionMode.Polite }, c.text, 0.7f, 2) }
            },
            board = {
                if (stands > 0f) Box(Modifier.fillMaxSize().graphicsLayer { alpha = stands }) { Board(
                    words, hand, at, if (mayType) letters() else null, onWay?.takeIf { d -> d.cloth == at && now.open && now.rows.none { it.by == me && it.word == d.word } }, if (turns && other >= 0 || other in typists) other else -1, live[other], me.coerceAtLeast(0), names, tries, par, players.size, stirs, { shake.value }, { row }, finder,
                    playing, asking == 0 && playing, lampOk && hand == at, !busy, typists.filter { live[it]?.word?.isNotEmpty() == true }.map { nameAt(names, it) }, turns, { handing.value }, { take(it) }, { skip() }, { fingers.enter() }, { asked = it },
                    low || packed, if (inCall) null else { { SmallPoints(players.indices.map { shownPoints.getOrElse(it) { 0 } }, names, { i -> if (!strip || i == me) "" else live[i]?.word.orEmpty() }, finder, turn, { if (players[it].flag("out")) ", left" else if (players[it].flag("done") && !over) ", stopped" else "" }, Modifier.onGloballyPositioned { row = it.boundsInRoot() }) } }, { hush.value },
                ) }
            },
        ) } }
    }
}

/** A text no larger than the height it has: for places whose room is given and must not cut anything, whatever the size of text. */
@Composable
private fun TextStyle.within(room: Dp): TextStyle = with(LocalDensity.current) { copy(fontSize = minOf(fontSize.toDp(), room / 1.3f).toSp(), lineHeight = TextUnit.Unspecified) }

/**
 * The moment between two words, in the place of the keys: the word whole, every letter in the dye of whoever was first with it, who found it, and
 * what it brought to each. A thread below runs out until the next word begins, for everybody at once.
 */
@Composable
private fun WordDone(w: Cloth4, next: Cloth4?, at: Int, par: Int, t: Table, players: List<JsonObject>, names: List<String>, finder: (Int) -> Dye) {
    val c = Ui.c; val hue = rememberHue(players.size == 1)
    val still = Ui.still
    val got = players.indices.map { i -> w.rows.filter { it.by == i }.sumOf { it.points } }
    val who = if (w.by >= 0) "${nameAt(names, w.by)} found it in row ${w.rows.size}${if (w.rows.size > par) ", extra time" else ""}" else if (players.size == 1) "Not found this time" else "Nobody found it"
    val follows = next?.let { "${it.name} comes next" + if (it.size != w.size) ", with ${spelt(it.size).lowercase()} letters." else "." }
    val rise = remember(w.n) { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(w.n) { rise.animateTo(1f, tween(300, easing = FastOutSlowInEasing)) }
    val rest = remember(t.rev) { Animatable(1f) }
    LaunchedEffect(t.rev) {
        val left = t.settlesIn - if (t.got > 0) (app.relay.core.mono() - t.got).coerceAtLeast(0) else 0L
        if (still || left <= 0) return@LaunchedEffect
        rest.snapTo((left / 5000f).coerceAtMost(1f)); rest.animateTo(0f, tween(left.toInt(), easing = LinearEasing))
    }
    BoxWithConstraints(
        Modifier.fillMaxSize().graphicsLayer { translationY = (1f - rise.value) * 28.dp.toPx(); alpha = rise.value }.clip(Shape.l).background(c.surface).border(1.dp, c.line, Shape.l).testTag("word done")
            .drawBehind { val y = size.height - 3.dp.toPx(); val x = 14.dp.toPx(); if (!still) drawLine(c.text2, Offset(x, y), Offset(x + (size.width - 2 * x) * rest.value, y), 2.dp.toPx(), StrokeCap.Round) }
            .padding(horizontal = 12.dp, vertical = 6.dp).clearAndSetSemantics { contentDescription = "${w.name} was ${w.answer.uppercase()}. $who. " + got.indices.joinToString(", ") { "${nameAt(names, it)} ${pointsOf(got[it])}" } + "." + follows?.let { " $it" }.orEmpty(); liveRegion = LiveRegionMode.Polite },
    ) {
        val high = maxHeight; val side = minOf(high * 0.36f, (maxWidth - 24.dp) / maxOf(FIVE, w.size), 52.dp)
        Column(Modifier.fillMaxSize(), Arrangement.SpaceEvenly, Alignment.CenterHorizontally) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { w.places.forEach { (ch, by) -> Tile(ch, by, side) { hue?.invoke('g') ?: finder(it) } } }
            Whole(if (follows != null) "$who. $follows" else who, Type.bodySmall.copy(textAlign = TextAlign.Center).within(high * 0.18f), color = c.text2)
            Row(horizontalArrangement = Arrangement.spacedBy(if (players.size > 3) 10.dp else 28.dp), verticalAlignment = Alignment.CenterVertically) {
                got.forEachIndexed { i, n ->
                    Row(Modifier.weight(1f, fill = false), Arrangement.spacedBy(if (players.size > 3) 4.dp else 6.dp), Alignment.CenterVertically) {
                        val dye = finder(i).solid; val size = minOf(high * 0.13f, 18.dp)
                        Canvas(Modifier.size(size)) { seatShape(i, center, this.size.minDimension * 0.45f, dye) }
                        Whole("+$n", Type.titleSmall.within(high * 0.2f), color = c.text)
                    }
                }
            }
        }
    }
}

/** One letter of a word that is told, in the dye of whoever was first with it. */
@Composable
private fun Tile(ch: Char?, by: Int, side: Dp, finder: (Int) -> Dye) {
    val c = Ui.c; val dy = finder(by)
    Box(Modifier.size(side).clip(Shape.xs).then(if (by == -1) Modifier.border(1.2.dp, c.lineStrong, Shape.xs) else Modifier.cloth(dy.solid)), Alignment.Center) {
        val px = with(LocalDensity.current) { (side * 0.56f).toSp() } // as large as its square, whatever the size of text
        Say(ch?.uppercase() ?: "", Type.title.copy(fontSize = px, lineHeight = TextUnit.Unspecified), color = if (by == -1) c.text2 else dy.onSolid, lines = 1)
    }
}

internal fun pointsOf(n: Int) = if (n == 1) "1 point" else "$n points"
private fun spelt(n: Int) = when (n) { 4 -> "Four"; 6 -> "Six"; else -> "Five" }
private fun guessing(names: List<String>, seat: Int) = "${nameAt(names, seat)} is guessing"
private fun spelled(s: List<Char>) = s.map { it.uppercaseChar() }.let { if (it.size < 2) it.joinToString("") else it.dropLast(1).joinToString(", ") + " and " + it.last() }

/** What one row brought, in a line. */
internal fun tellOf(r: Row4, w: Cloth4, names: List<String>): String {
    val who = nameAt(names, r.by)
    if (r.lamp) return "$who lit the lamp: ${r.letter.uppercase()} is letter ${r.pos + 1} of ${w.name.lowercase()}"
    if (r.whole) return "$who found ${r.word.uppercase()}: ${pointsOf(r.points)}"
    val placed = r.word.indices.filter { r.find(it) == 'p' }.map { r.word[it] }
    val near = r.word.indices.filter { r.find(it) == 'n' }.map { r.word[it] }
    if (placed.isEmpty() && near.isEmpty()) return "$who tried ${r.word.uppercase()}: nothing new"
    return "$who: ${pointsOf(r.points)}. " + listOfNotNull(
        placed.takeIf { it.isNotEmpty() }?.let { "${spelled(it)} in place" }, near.takeIf { it.isNotEmpty() }?.let { "${spelled(it)} in the word" },
    ).joinToString(", ")
}

/** The end for one alone: all four words within their rows is a win; else it says how many were found. */
@Composable
private fun aloneFinish(words: List<Cloth4>, me: JsonObject, par: Int): Finish {
    val found = words.count { it.by >= 0 }
    val won = words.all { it.by >= 0 && it.rows.size <= par }
    return Finish(if (won) Mood.WIN else Mood.DRAW, seatDye(0), seatDye(0), if (found == WORDS) "All four words found" else if (found == 0) "No word found" else "${listOf("One", "Two", "Three")[found - 1]} of four found",
        pointsOf(me.int("points", 0)) + if (found == WORDS && !won) ", ${words.count { it.rows.size > par }} of them in extra time" else "")
}

private fun winLine(players: List<JsonObject>, me: Int): String {
    val a = players.getOrNull(me)?.int("points", 0) ?: return ""
    val b = players.filterIndexed { i, _ -> i != me }.maxOfOrNull { it.int("points", 0) } ?: 0
    return if (players.any { it.flag("out") } && players.size == 2) "The other one left the table." else if (players.count { !it.flag("out") } < 2) "The others left the table." else if (a == b) "$a points each." else "$a points to $b."
}

// ---- where everything stands

/**
 * The room of the board: the way of the four cloths, the loom with the word everybody is looking for, and at its side a narrow column with the
 * small keys (in half a screen also with the points, wider for a [crowd] of more than two whose letters are seen there too). The way is slim, so that the loom gets the room: it runs above the loom, or beside it where
 * that leaves the letters larger. The cloth of the word that is on the loom takes two shares of it, every other one share. The loom has a row for
 * each guess and [under] more for the letters of the other one while they are typed. Where all of them would make the letters small, it shows fewer
 * ([rows]) and rolls: what is woven goes up onto its beam. The squares are as large as the longest word of the game, of [widest] letters, lets them
 * be, in every word: they never change their size, and a word that is shorter or longer has a square less or more, always in the middle.
 */
internal class FourGeo(size: Size, d: Density, tries: Int, under: Int = 1, val low: Boolean = false, crowd: Boolean = false, widest: Int = FIVE, turns: Boolean = false) {
    val r: Float // a letter on the loom
    val gap: Float
    val beside: Boolean
    val tools: Rect
    val loom: Rect
    /** So many rows are in sight, and so many could be. */
    val rows: Int
    val all = tries + under
    val rolls get() = rows < all
    /** The rows that are rolled up on the beam now. */
    var roll by mutableFloatStateOf(0f)
    private val middle: Float
    private val top: Float
    private val g: Float
    private val hem: Float
    private val from: Offset // where the way begins,
    private val unit: Float // how long one share of it is,
    private val thick: Float // and how much it takes across

    init {
        with(d) {
            val pad = (if (low) 4.dp else 8.dp).toPx(); g = 6.dp.toPx(); hem = 5.dp.toPx()
            val aside = (if (low && crowd) 96.dp else if (low || size.width < 600.dp.toPx()) 48.dp else 64.dp).toPx()
            val w = size.width - 2 * pad; val h = size.height - 2 * pad
            val wide = widest * 1.1f + 2.1f; val most = 84.dp.toPx()
            val fewest = minOf(if (low) 3 else 4, all)
            fun high(n: Int) = 0.55f + n * 1.1f
            val e = (h * if (low && turns) 0.11f else 0.15f).coerceIn((if (low) 30.dp else 44.dp).toPx(), 72.dp.toPx())
            val rail = (w * 0.26f).coerceIn(84.dp.toPx(), 168.dp.toPx()); val each = ((h - 3 * g) / 5).coerceAtMost((h * 0.08f).coerceIn(44.dp.toPx(), 64.dp.toPx()))
            fun above(n: Int) = minOf((w - aside - g) / wide, (h - e - g) / high(n), most)
            fun next(n: Int) = if (each < 20.dp.toPx()) 0f else minOf((w - rail - aside - 2 * g) / wide, h / high(n), most) * 0.98f
            fun best(n: Int) = maxOf(above(n), next(n))
            val enough = minOf((if (turns) 20.dp else if (low) 24.dp else 28.dp).toPx(), best(fewest)) * 0.97f
            // In turns there are more rows: they all stay in sight with squares that are a little smaller, before the loom begins to roll.
            rows = if (turns && best(all) >= 15.dp.toPx()) all else (all downTo fewest).first { it == fewest || best(it) >= enough }
            beside = next(rows) > above(rows)
            r = maxOf(best(rows), 8.dp.toPx())
            gap = r * 0.1f
            if (beside) {
                unit = each; thick = rail; from = Offset(pad, pad + (h - 5 * each - 3 * g) / 2)
                loom = Rect(pad + rail + g, pad, pad + w - aside - g, pad + h)
            } else {
                unit = (w - 3 * g) / 5; thick = e; from = Offset(pad, pad)
                loom = Rect(pad, pad + e + g, pad + w - aside - g, pad + h)
            }
            tools = Rect(pad + w - aside, loom.top, pad + w, pad + h)
            // In the middle of the board, unless the small keys stand there.
            val half = wide * r / 2
            middle = (if (beside) loom.center.x else pad + w / 2).coerceAtMost(loom.right - half).coerceAtLeast(loom.left + half)
            val spare = (loom.height - high(rows) * r) / 2
            top = loom.top + (if (beside) spare else spare.coerceAtMost(0.8f * r)) + 0.55f * r
        }
    }

    /** Where the squares of a word of [n] letters begin. */
    fun left(n: Int) = middle - (n * 1.1f + 2.1f) * r / 2 + r
    fun x(j: Int, n: Int) = left(n) + j * (r + gap)
    fun y(i: Int, rolled: Float = roll) = top + (i - rolled) * (r + gap)
    fun tile(i: Int, j: Int, n: Int, rolled: Float = roll) = Offset(x(j, n), y(i, rolled))
    fun right(n: Int) = x(n - 1, n) + r
    val beam get() = top - 0.32f * r
    /** Where the last row in sight ends. */
    val end get() = top + rows * (r + gap) - gap
    /** So far the loom has to be rolled for [used] rows to end in sight. */
    fun rolled(used: Int) = (used - rows).coerceIn(0, all - rows).toFloat()
    /** Where the guesser's sign and the points of row [i] stand. */
    fun sideOf(i: Int, n: Int, rolled: Float = roll) = Offset(left(n) - 0.55f * r, y(i, rolled) + r / 2)
    fun pointsOf(i: Int, n: Int, rolled: Float = roll) = Offset(right(n) + 0.72f * r, y(i, rolled) + r / 2)

    /** The place of cloth [k] on the way while the word [at] is looked for; between two of them while the way moves on. */
    fun cell(k: Int, at: Float): Rect {
        fun share(i: Int) = 1f + (1f - abs(i - at)).coerceAtLeast(0f)
        var before = 0f
        for (i in 0 until k) before += share(i) * unit + g
        val long = share(k) * unit
        return if (beside) Rect(Offset(from.x, from.y + before), Size(thick, long)) else Rect(Offset(from.x + before, from.y), Size(long, thick))
    }
    /** The cord on which the loom hangs from the cloth [c]: from its foot down to the beam, or from its side. */
    fun cord(c: Rect, n: Int): Path {
        val a = x(0, n) - 0.2f * r; val b = right(n) + 0.2f * r
        val way = if (beside) { val aisle = (loom.left + c.right) / 2; listOf(Offset(c.right, c.center.y), Offset(aisle, c.center.y), Offset(aisle, beam), Offset(a, beam)) }
            else { val to = c.center.x.coerceIn(a, b); val half = (c.bottom + beam) / 2; listOf(Offset(c.center.x, c.bottom), Offset(c.center.x, half), Offset(to, half), Offset(to, beam)) }
        return Path().apply { way.forEachIndexed { i, o -> if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) } }
    }

    /** Inside the cloth of the word that is looked for: its number, its [n] places, below them a ring for each letter that waits for its place, and its hem. */
    inner class Inside(val cell: Rect, n: Int) {
        private val line = cell.width > 2.2f * cell.height // flat: the number stands before the places, else below them
        private val number = if (line) cell.height * 0.44f else 0f
        val small = minOf((cell.width - number - 2.2f * hem) / (n + 0.5f), cell.height * if (line) 0.5f else 0.4f)
        private val pitch = small * 1.12f
        val across = n * pitch - small * 0.12f
        val x0 = cell.left + number + (cell.width - number - across) / 2
        private val y0 = cell.top + cell.height * 0.14f
        private val foot = y0 + small + cell.height * 0.05f
        private val space = (cell.bottom - cell.height * 0.06f - hem - foot).coerceAtLeast(0f)
        val digit = if (line) small * 0.86f else minOf(space * 0.8f, small * 1.2f)
        private val first = if (line) 0f else digit * 0.9f
        val bead = minOf(small * 0.5f, space / 2, (across - first) / (2.2f * n))
        fun place(j: Int) = Offset(x0 + j * pitch, y0)
        fun waiting(n: Int) = Offset(x0 + first + (1.1f + n * 2.2f) * bead, foot + space / 2)
        val numeral = if (line) Offset(cell.left + number * 0.66f, y0 + small / 2) else Offset(x0 + digit * 0.3f, foot + space / 2)
        /** Whose hand is at work there, on the cloth's upper corner. */
        val badge = Offset(cell.right - 0.3f * hem, cell.top + 0.3f * hem)
    }
}

// ---- the board

/** The cloth on the loom changes: [from] is folded into its place on the way, [to] is taken out of it, or, when it is [fresh], woven anew. */
private class Pass(val from: Int, val to: Int, val fresh: Boolean)

@Composable
private fun Board(
    words: List<Cloth4>, hand: Int, at: Int, typed: String?, onWay: Draft?, other: Int, draft: Draft?, me: Int, names: List<String>, tries: Int, par: Int, people: Int, stirs: List<Animatable<Float, AnimationVector1D>>,
    shake: () -> Float, seats: () -> Rect, finder: (Int) -> Dye, playing: Boolean, keys: Boolean, lampOk: Boolean, ready: Boolean, typing: List<String>,
    turns: Boolean, handing: () -> Float, take: (Int) -> Unit, skip: () -> Unit, enter: () -> Unit, ask: (Int) -> Unit, low: Boolean = false, points: (@Composable () -> Unit)? = null, hush: () -> Float = { 0f },
) {
    val c = Ui.c
    val d = LocalDensity.current
    val still = Ui.still
    val dye = gameDye("words")
    var where by remember { mutableStateOf(Offset.Zero) }
    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { where = it.boundsInRoot().topLeft }) {
        // The weaver's room: the loom stands in the light of one lamp.
        Box(Modifier.fillMaxSize().clip(Shape.l).drawBehind {
            drawRect(dye.tint.copy(alpha = 0.55f))
            val mid = Offset(size.width * 0.5f, size.height * 0.36f)
            drawCircle(Brush.radialGradient(listOf(if (c.dark) Color(0xFFFFE2B0).copy(alpha = 0.10f) else Color.White.copy(alpha = 0.75f), Color.Transparent), mid, size.maxDimension * 0.6f), size.maxDimension * 0.6f, mid)
        })
        val size = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
        // The rows below what is woven: a guess on its way, mine, and the other one's. They are reserved whether somebody types or not, so each knows where theirs will stand.
        val w = words[hand]
        var next = w.rows.size
        val sent = if (w.open && onWay != null && next <= tries) next++ else -1
        val own = if (w.open && typed != null && next < tries && (!turns || sent < 0 || typed.isNotEmpty())) next++ else -1 // in turns mine is over with the guess that is on its way
        val their = if (w.open && other >= 0 && (next < tries || !turns && next == tries && !draft?.word.isNullOrEmpty())) next++ else -1
        val used = next
        // The loom rolls so that the row where somebody types is in sight; a finger rolls it back to the rows before.
        val widest = words.maxOf { it.size }
        val g = remember(size, d, tries, people, low, widest, turns) { FourGeo(size, d, tries, if (people == 2 && !turns) 1 else 0, low, people > 2 && !turns, widest, turns).also { it.roll = it.rolled(used) } }
        val rolledFor = remember(g) { intArrayOf(-1) }
        LaunchedEffect(g, used, typed, w.rows.size, hand) {
            val to = g.rolled(used)
            if (still || rolledFor[0] != hand) g.roll = to else if (g.roll != to) animate(g.roll, to, animationSpec = tween(300, easing = FastOutSlowInEasing)) { v, _ -> g.roll = v }
            rolledFor[0] = hand
        }

        // Another cloth comes onto the loom. Until this has been noticed, in the very first frame, the one before stays there.
        val seen = remember { intArrayOf(hand, at) }
        var pass by remember { mutableStateOf(Pass(hand, hand, false)) }
        val passing = remember { Animatable(1f) }
        LaunchedEffect(hand, at) {
            if (seen[0] != hand && !still) {
                val p = Pass(seen[0], hand, seen[1] < at && hand == at)
                seen[0] = hand; seen[1] = at
                passing.snapTo(0f); pass = p
                passing.animateTo(1f, tween(if (p.fresh) 1100 else 420, easing = LinearEasing))
            } else { seen[0] = hand; seen[1] = at; pass = Pass(hand, hand, false) }
        }
        val step = remember { Animatable(at.toFloat()) }
        LaunchedEffect(at) { if (still) step.snapTo(at.toFloat()) else step.animateTo(at.toFloat(), tween(560, easing = FastOutSlowInEasing)) }

        val busyHand = !draft?.word.isNullOrEmpty()
        val breath = rememberBreath(busyHand && !still)
        Weaving(words, hand, at, typed, onWay, sent, own, their, other, draft, me, people, tries, par, stirs, shake, { pass }, { if (pass.to != hand && !still) 0f else passing.value }, { step.value }, { seats().translate(-where.x, -where.y) }, finder, breath, g, hush, handing, turns)

        // What a finger and a screen reader reach: the loom, the four cloths of the way, and the two small keys.
        val taken by rememberUpdatedState(take)
        val skips by rememberUpdatedState(skip)
        val here by rememberUpdatedState(hand to at)
        Place(g.loom, Modifier.testTag("loom").pointerInput(Unit) {
            var way = 0f
            detectHorizontalDragGestures(onDragStart = { way = 0f }, onDragEnd = { val to = here.first + if (way < 0) 1 else -1; if (abs(way) > 44.dp.toPx() && to in 0..here.second) taken(to) }) { _, by -> way += by }
        }.then(if (g.rolls) Modifier.pointerInput(g) {
            detectVerticalDragGestures { _, by -> g.roll = (g.roll - by / (g.r + g.gap)).coerceIn(0f, g.rolled(g.all)) }
        } else Modifier).pointerInput(Unit) { detectTapGestures { skips() } }.semantics {
            contentDescription = spokenLoom(w, typed.takeIf { hand == at && (own >= 0 || !turns) }, onWay?.takeIf { w.open }?.word, tries, names, if (their >= 0 && (busyHand || turns)) other to draft?.word.orEmpty() else null)
            customActions = buildList {
                if (typed?.length == w.size && playing) add(CustomAccessibilityAction("Send ${typed.uppercase()} as your guess") { enter(); true })
                if (lampOk) add(CustomAccessibilityAction("Use the lamp") { ask(1); true })
                if (keys) add(CustomAccessibilityAction("Stop looking") { ask(2); true })
            }
        })
        words.forEach { x ->
            Place(g.cell(x.n, at.toFloat()), Modifier.clip(Shape.s).clickable(role = Role.Tab) { skip(); take(x.n) }.clearAndSetSemantics {
                contentDescription = spokenCloth(x, tries, names, if (x.n == at) typing else emptyList())
                role = Role.Tab; selected = x.n == hand; onClick(if (x.n > at) "Its turn has not come" else "Look at it") { take(x.n); true }
            })
        }
        @Composable fun small(modifier: Modifier, label: String, spoken: String, icon: (DrawScope.(Color) -> Unit)?, press: () -> Unit) = Column(
            modifier.fillMaxWidth().clip(Shape.s).drawBehind { // a frame only while they are what comes next: not while a word is being typed
                val k = 1f - hush(); if (k <= 0f) return@drawBehind
                val e = 0.5f.dp.toPx(); val round = CornerRadius(12.dp.toPx())
                drawRoundRect(c.surface.copy(alpha = 0.92f * k), cornerRadius = round); drawRoundRect(c.line.copy(alpha = k), Offset(e, e), Size(this.size.width - 2 * e, this.size.height - 2 * e), round, style = Stroke(2 * e))
            }
                .clickable(enabled = ready, role = Role.Button, onClick = press).padding(horizontal = 3.dp).semantics(mergeDescendants = true) { contentDescription = spoken },
            Arrangement.spacedBy(1.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
        ) {
            val ink = c.text
            if (icon != null) Canvas(Modifier.size(16.dp)) { icon(ink) }
            if (icon == null || !low) Whole(label, Type.labelSmall.copy(textAlign = TextAlign.Center), color = c.text)
        }
        Place(g.tools) {
            Column(Modifier.fillMaxSize(), Arrangement.spacedBy(6.dp, Alignment.Bottom)) {
                if (low && points != null) Box(Modifier.weight(1.3f).fillMaxWidth(), Alignment.Center) { points() }
                @Composable fun lamp(m: Modifier) = small(m, "Lamp", "Lamp: shows one letter for one of the shared rows", { lantern(it) }) { ask(1) }
                @Composable fun stop(m: Modifier) = small(m, "Stop", "Stop looking for the words", null) { ask(2) }
                if (low && people > 2 && !turns) { if (keys) Row(Modifier.height(48.dp), Arrangement.spacedBy(4.dp)) { if (lampOk) lamp(Modifier.weight(1f).fillMaxHeight()); stop(Modifier.weight(1f).fillMaxHeight()) } }
                else {
                    val m = if (low) Modifier.weight(1f, false).height(52.dp) else Modifier.height(48.dp)
                    if (keys && lampOk) lamp(m)
                    if (keys) stop(m)
                }
            }
        }
    }
}

/** So many people stand side by side in a room of the width [wide] when there are [n] of them, more than two. */
private fun abreast(n: Int, wide: Dp) = if (n == 4) (if (wide >= 460.dp) 4 else 2) else if (n <= 3 || wide >= 680.dp) n else 3
private val HAND_TILE = 20.dp
/** Names and points on the strips: they grow with the size of text as far as three strips side by side let them. */
@Composable
private fun handStyle(): TextStyle { val fs = LocalDensity.current.fontScale; return Type.labelSmall.let { if (fs > 1.3f) it.copy(fontSize = it.fontSize * (1.3f / fs), lineHeight = it.lineHeight * (1.3f / fs)) else it } }
/** How high the strips of [Hands] are. */
@Composable
private fun handsHigh(n: Int, wide: Dp): Dp { val cols = abreast(n, wide); val lines = (n + cols - 1) / cols; return (lineHigh(handStyle()) + HAND_TILE + 13.dp) * lines + 6.dp * (lines - 1) }

/**
 * More than two at the table: for each a narrow strip with their sign, their name, their points and the word they are typing, letter by letter, in
 * their dye. My own is among them: it is what the others see of me.
 */
@Composable
private fun Hands(people: List<SeatChip>, names: List<String>, points: List<Int>, letters: (Int) -> String, finder: (Int) -> Dye, me: Int, quiet: Boolean, hush: () -> Float) = BoxWithConstraints(Modifier.fillMaxWidth().testTag("hands")) {
    val c = Ui.c
    val cols = abreast(people.size, maxWidth)
    val style = handStyle(); val probe = digitsOf(20.dp); val digits = with(LocalDensity.current) { style.fontSize.toDp() } * (0.78f * maxOf(2, points.maxOfOrNull { "$it".length } ?: 0) * probe.step / probe.high) + 1.dp
    val called = oneSize(people.map { it.name }, style, (maxWidth - 6.dp * (cols - 1)) / cols - 12.dp - 24.dp - digits)
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
        people.chunked(cols).forEach { line ->
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
                line.forEach { p ->
                    val word = letters(p.seat); val dye = finder(p.seat); val away = isAway(p.seat); val back = quiet && p.seat != me; val edge = if (word.isNotEmpty()) dye.solid else c.line
                    Column(
                        Modifier.weight(1f).graphicsLayer { alpha = if (away) 0.5f else 1f }.clip(Shape.s).drawBehind {
                            val k = if (p.seat == me) 1f else 1f - hush(); if (k <= 0f) return@drawBehind
                            val e = 0.5f.dp.toPx(); val round = CornerRadius(12.dp.toPx())
                            drawRoundRect(c.surface.copy(alpha = k), cornerRadius = round); drawRoundRect(edge.copy(alpha = k), Offset(e, e), Size(size.width - 2 * e, size.height - 2 * e), round, style = Stroke(2 * e))
                        }.padding(horizontal = 6.dp, vertical = 4.dp)
                            .clearAndSetSemantics { contentDescription = "${p.name}, ${shapeNames.getOrElse(p.seat) { "" }}, ${p.note}" + if (word.isNotEmpty()) ", typing ${word.uppercase().toList().joinToString(" ")}" else "" },
                        Arrangement.spacedBy(3.dp),
                    ) {
                        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
                            Mark(p.seat, 12.dp)
                            Text(p.name, Modifier.weight(1f), if (back) c.text2 else c.text, style = called.forText(p.name), maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                            val now = Points(points.getOrElse(p.seat) { 0 }, 0, Stuff.LETTER)
                            ScoreNumber(now, tallyOf(p.seat, now, dye.solid), dye.solid, with(LocalDensity.current) { style.fontSize.toDp() } * 0.78f)
                        }
                        BoxWithConstraints { Spelling(word, minOf((maxWidth - 8.dp) / FIVE, HAND_TILE), dye, back) }
                    }
                }
                repeat(cols - line.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** Five small places with the letters somebody is typing, edged with their dye; the place for the next one shows where they are. */
@Composable
private fun Spelling(word: String, side: Dp, dye: Dye, back: Boolean = false) = Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
    val c = Ui.c
    val px = with(LocalDensity.current) { (side * 0.66f).toSp() } // as large as its place, whatever the size of text
    for (j in 0 until FIVE) {
        val ch = word.getOrNull(j)
        Box(Modifier.size(side).clip(RoundedCornerShape(4.dp)).background(if (ch != null) dye.tint else Color.Transparent).border(if (ch != null) 1.4.dp else 1.dp, if (back) Color.Transparent else if (ch != null || word.isNotEmpty() && j == word.length) dye.solid else c.line, RoundedCornerShape(4.dp)), Alignment.Center) {
            if (ch != null) Say(ch.uppercase(), Type.label.copy(fontSize = px, lineHeight = TextUnit.Unspecified), color = if (back) c.text2 else c.text, lines = 1)
        }
    }
}

/** In half a screen: everybody's points, one below the other, each with their sign, as large as their share of the height allows; for whoever is typing the letters stand there. */
@Composable
private fun SmallPoints(points: List<Int>, names: List<String>, letters: (Int) -> String, finder: (Int) -> Dye, turn: Int, out: (Int) -> String, modifier: Modifier) = BoxWithConstraints(modifier.testTag("small points"), Alignment.Center) {
    val c = Ui.c
    val each = (maxHeight - 2.dp * (points.size - 1)) / points.size
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        points.forEachIndexed { i, n ->
            val word = letters(i)
            Row((if (i == turn) Modifier.clip(Shape.xs).background(finder(i).tint).border(1.4.dp, finder(i).solid, Shape.xs).padding(horizontal = 5.dp) else Modifier).heightIn(max = each).clearAndSetSemantics { contentDescription = "${nameAt(names, i)}, ${shapeNames.getOrElse(i) { "" }}, ${pointsOf(n)}${out(i)}" + (if (i == turn) ", playing now" else "") + if (word.isNotEmpty()) ", typing ${word.uppercase().toList().joinToString(" ")}" else "" }, Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                val dye = finder(i).solid
                Canvas(Modifier.size(minOf(10.dp, each * 0.6f))) { seatShape(i, center, size.minDimension * 0.45f, dye) }
                if (word.isEmpty()) Whole("$n", Type.label.within(each), color = c.text) else Spelling(word, minOf(each, (this@BoxWithConstraints.maxWidth - 22.dp) / FIVE), finder(i))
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
    words: List<Cloth4>, hand: Int, at: Int, typed: String?, onWay: Draft?, sent: Int, own: Int, their: Int, other: Int, draft: Draft?, me: Int, people: Int, tries: Int, par: Int, stirs: List<Animatable<Float, AnimationVector1D>>,
    shake: () -> Float, pass: () -> Pass, passing: () -> Float, step: () -> Float, seats: () -> Rect, finder: (Int) -> Dye, breath: () -> Float, g: FourGeo, hush: () -> Float, handing: () -> Float, turns: Boolean,
) {
    val c = Ui.c
    val measurer = rememberTextMeasurer(128)
    val style = Type.title; val hue = rememberHue(people == 1)
    fun dyeAt(mark: Char, by: Int) = hue?.invoke(mark) ?: finder(by)
    val warm = List(4) { c.players[it] }
    Canvas0(Modifier.fillMaxSize().graphicsLayer {
        // The whole room leans in to the row that is shown.
        val w = words[hand]; val x = stirs[hand].value
        val l = lean(x, w.rows.lastOrNull()?.whole == true) * if (w.rows.lastOrNull()?.by == me) 1f else 0.6f
        rotationX = 3.2f * l; cameraDistance = 14f * density
        scaleX = 1f + 0.018f * l; scaleY = scaleX
    }) {
        val r = g.r
        val round = CornerRadius(minOf(6.dp.toPx(), r * 0.16f))
        val hair = 1.2.dp.toPx()
        val dashes = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 3.dp.toPx()))
        val made = HashMap<Pair<String, Int>, TextLayoutResult>()
        fun word(s: String, px: Float) = made.getOrPut(s to (px * 4).toInt()) { measurer.measure(s, style.copy(fontSize = px.toSp(), lineHeight = TextUnit.Unspecified, letterSpacing = 0.sp), maxLines = 1, softWrap = false) }
        fun DrawScope.write(s: String, mid: Offset, px: Float, color: Color) { val l = word(s, px); drawText(l, color, Offset(mid.x - l.size.width / 2f, mid.y - l.size.height / 2f)) }
        /** A word no wider than [room]. */
        fun DrawScope.fitted(s: String, mid: Offset, px: Float, room: Float, color: Color) { val l = word(s, px).size.width; write(s, mid, if (l > room) px * room / l else px, color) }

        /** A letter that is what [mark] says, found by whoever [by] is, on a square of the side [u]. [soft] up to 1: it steps back to about 60 % and has no outline; its letter stays as easy to read. */
        fun DrawScope.woven(tl: Offset, u: Float, corner: CornerRadius, mark: Char, ch: Char?, by: Int, lamp: Boolean, turn: Float = 0f, soft: Float = 0f) {
            val dy = dyeAt(mark, by); val s = Size(u, u); val mid = tl + Offset(u / 2, u / 2)
            when (mark) {
                'g' -> {
                    val on = lerp(dy.onSolid, c.text, soft)
                    drawRoundRect(lerp(dy.solid, c.bg, 0.4f * soft), tl, s, corner)
                    if (u > 14.dp.toPx()) texture(tl, s, corner, 'g', dy.onSolid.copy(alpha = 0.14f * (1f - soft)))
                    if (lamp || by == LAMP) flame(Offset(tl.x + u * 0.8f, tl.y + u * 0.2f), u * 0.1f, on) else drawCircle(on, u * 0.065f, Offset(tl.x + u * 0.82f, tl.y + u * 0.18f))
                    if (ch != null) write(ch.uppercase(), mid, u * 0.5f, on)
                }
                'y' -> withTransform({ rotate(turn, Offset(mid.x, tl.y)) }) {
                    drawRoundRect(if (hue != null) dy.solid else dy.tint, tl, s, corner)
                    texture(tl, s, corner, 'y', (if (hue != null) dy.onSolid else dy.solid).copy(alpha = 0.16f))
                    val b = (u * 0.055f).coerceAtLeast(1.6.dp.toPx())
                    if (soft < 1f) drawRoundRect(dy.solid.copy(alpha = 1f - soft), tl + Offset(b / 2, b / 2), Size(u - b, u - b), corner, style = Stroke(b))
                    drawCircle(if (hue != null) dy.onSolid else dy.solid, u * 0.075f, Offset(tl.x + u * 0.80f, tl.y + u * 0.20f), style = Stroke(u * 0.035f))
                    if (ch != null) write(ch.uppercase(), mid, u * 0.5f, if (hue != null) dy.onSolid else c.text)
                }
                '-' -> { drawRoundRect((if (hue != null) dy.solid else c.surface3).copy(alpha = 1f - 0.4f * soft), tl, s, corner); if (ch != null) write(ch.uppercase(), mid, u * 0.5f, if (hue != null) dy.onSolid else c.text2) }
                else -> drawRoundRect(c.lineStrong.copy(alpha = 0.6f), tl, s, corner, style = Stroke(hair, pathEffect = dashes))
            }
        }

        /** A letter that somebody is typing: on paper, edged with their dye. [next]: the place for the next one. */
        fun DrawScope.typing(tl: Offset, u: Float, corner: CornerRadius, ch: Char?, dy: Dye, next: Boolean, refused: Boolean = false, lifted: Float = 0f, waits: Boolean = false, soft: Float = 0f) {
            val p = tl - Offset(0f, lifted * u * 0.06f)
            if (lifted > 0f) drawRoundRect(Color.Black.copy(alpha = 0.12f), tl + Offset(0f, u * 0.05f), Size(u, u), corner)
            drawRoundRect(if (ch != null) c.surface else c.surface.copy(alpha = if (waits) 0.4f else 0.7f), p, Size(u, u), corner)
            val b = (u * 0.05f).coerceAtLeast(if (ch != null) 1.6.dp.toPx() else hair)
            if (soft < 1f) drawRoundRect(if (refused) c.danger else (if (ch != null || next) dy.solid else if (waits) dy.solid.copy(alpha = 0.55f) else c.lineStrong).let { it.copy(alpha = it.alpha * (1f - soft)) }, p + Offset(b / 2, b / 2), Size(u - b, u - b), corner, style = Stroke(b, pathEffect = if (waits && ch == null && !next) dashes else null))
            if (ch != null) write(ch.uppercase(), p + Offset(u / 2, u / 2), u * 0.5f, c.text)
        }

        /** The loom with the word [n] on it, [roll] rows of it on the beam. [grown] below 1: it is only being strung, thread by thread, and then its empty rows come. */
        fun DrawScope.loom(n: Int, roll: Float, grown: Float) {
            val w = words[n]; val m = w.size
            val ms = stirs[n].value
            val last = w.rows.lastIndex
            val lit = w.rows.lastOrNull()
            val whole = lit?.whole == true
            val stirring = ms < When.ends(whole)
            val quiet = if (n == at) hush() else 0f
            fun strung(from: Float, long: Float) = ((grown - from) / long).coerceIn(0f, 1f)
            // The word before had fewer letters or more: the threads stand as they stood there, then a square is sewn on at the end, or untied and gone.
            val was = if (grown < 1f && n > 0) words[n - 1].size else m
            val slid = inOut(strung(0.42f, 0.22f)); val shift = (g.left(was) - g.left(m)) * (1f - slid)
            fun col(j: Int) = g.x(j, m) + shift
            fun sewn(j: Int) = if (j < was) 0f else 0.3f + 0.08f * (j - was)
            val wide = g.right(m) - g.x(0, m) + (was - m) * (r + g.gap) * (1f - slid)
            val foot = g.y(maxOf(tries, if (n == at && w.open) their + 1 else 0) - 1, roll) + r + 0.18f * r // the threads end below the last letters, also when the other one's stand under the last row
            val under = if (g.rolls) g.end + 0.1f * r else size.height
            for (j in 0 until m) {
                val x = col(j) + r / 2; val e = g.beam + (minOf(foot, under) - g.beam) * inOut(strung(0.1f + j * 0.07f + sewn(j), 0.38f - 0.6f * sewn(j)))
                drawLine(c.lineStrong.copy(alpha = 0.5f), Offset(x, g.beam), Offset(x, e), hair, StrokeCap.Round)
                if (grown < 1f && e < minOf(foot, under)) drawCircle(c.text, 2.dp.toPx(), Offset(x, e))
                if (foot <= under && grown >= 1f) drawCircle(c.lineStrong, 2.4.dp.toPx(), Offset(x, foot))
            }
            for (j in m until was) { // untied: it lets go of the beam and falls
                val k = inOut(strung(0.3f + 0.06f * (was - 1 - j), 0.34f)); if (k >= 1f) continue
                val x = col(j) + r / 2; val y = g.beam + (g.end - g.beam) * 0.5f * k * k; val a = 1f - k
                drawLine(c.lineStrong.copy(alpha = 0.5f * a), Offset(x, y), Offset(x + r * 0.3f * k, y + (minOf(foot, under) - g.beam) * (1f - 0.5f * k)), hair, StrokeCap.Round)
                withTransform({ rotate(34f * k, Offset(x, y)) }) { drawRoundRect(c.lineStrong.copy(alpha = a), Offset(x - r / 2, y + 0.55f * r), Size(r, r), round, style = Stroke(hair, pathEffect = dashes)) }
            }
            // What is rolled up lies round the beam, a turn for each row, in the dyes of those who wove it.
            if (roll > 0f) {
                val thick = r * (0.10f + 0.05f * roll.coerceAtMost(4f)); val turns = kotlin.math.ceil(roll).toInt()
                drawRoundRect(c.surface3, Offset(g.x(0, m) - 0.12f * r, g.beam - thick / 2), Size(g.right(m) - g.x(0, m) + 0.24f * r, thick), CornerRadius(thick / 2))
                for (i in 0 until turns.coerceAtMost(w.rows.size)) { val y = g.beam - thick / 2 + thick * (i + 0.5f) / turns; drawLine(finder(w.rows[i].by).solid, Offset(g.x(0, m), y), Offset(g.right(m), y), hair, StrokeCap.Round) }
            }
            val open = inOut(strung(0f, 0.25f)); val mid = col(0) + wide / 2; val half = wide / 2 + 0.35f * r
            cord(Path().apply { moveTo(mid - half * open, g.beam); lineTo(mid + half * open + 0.1f, g.beam) }, c.text, (0.08f * r).coerceIn(2.4.dp.toPx(), 4.6.dp.toPx()))
            // On the beam, over each place that is known, its knot in the finder's dye.
            for (j in 0 until m) {
                val by = w.places[j].second
                val coming = stirring && lit != null && lit.find(j) == 'p' && ms < Shed.lands(j) + 420
                if (grown >= 1f || strung(0.1f + j * 0.07f + sewn(j), 0.1f) > 0f) drawCircle(if (by != -1 && !coming) dyeAt('g', by).solid else c.text, if (by != -1 && !coming) r * 0.11f else r * 0.055f, Offset(col(j) + r / 2, g.beam))
            }

            fun row(i: Int) {
                val q = w.rows[i]; val shown = i == last && stirring; val y = g.y(i, roll) + r / 2
                val dq = finder(q.by); val soft = if (q.by == me || shown) 0f else quiet
                val share = if (shown) out3((ms / Shed.lands(m - 1)).coerceIn(0f, 1f)) else 1f
                drawLine(dq.solid.copy(alpha = 0.7f - 0.35f * soft), Offset(g.x(0, m) - 0.2f * r, y), Offset(g.x(0, m) - 0.2f * r + (g.right(m) - g.x(0, m) + 0.4f * r) * share, y), 1.6.dp.toPx(), StrokeCap.Round)
                val tied = shown && whole && ms > Shed.ROW - 260 // the cord's ends take the places at both sides
                if (!tied) seatShape(q.by, g.sideOf(i, m, roll), r * 0.17f, lerp(dq.solid, c.bg, 0.4f * soft))
                val before = if (shown) ms else 1e6f
                val box = Rect(g.x(0, m), g.y(i, roll), g.right(m), g.y(i, roll) + r)
                if (shown && whole) wholeWord(box, ms, listOf(dq.solid) + warm, c.text, c.bg, true)
                for (j in 0 until m) {
                    val by = w.owner(i, j)
                    turning(g.tile(i, j, m, roll), r, round, before, j, if (shown && whole) leap(ms, j, r) else 0f, { typing(it, r, round, q.char(j), dq, false) }) { woven(it, r, round, q.mark(j), q.char(j), by, q.lamp && j == q.pos, if (shown && q.mark(j) == 'y') swing(ms, j) else 0f, soft) }
                }
                if (shown) {
                    for (j in 0 until m) if (!q.lamp || j == q.pos) sign(q.mark(j), g.tile(i, j, m, roll), r, ms, j, dyeAt(q.mark(j), w.owner(i, j)).solid, c.text, q.lamp || q.find(j) != '-')
                    for (j in 0 until m) if (q.mark(j) == 'g' && (q.lamp || q.find(j) == 'p')) upTheWarp(Offset(g.x(j, m) + r / 2, g.y(i, roll)), Offset(g.x(j, m) + r / 2, g.beam), ms, j, dyeAt('g', w.owner(i, j)).solid, 1.6.dp.toPx())
                    val k = (ms / Shed.lands(m - 1)).coerceIn(0f, 1f)
                    if (k < 1f) shuttle(Offset(g.x(0, m) - 0.4f * r + (g.right(m) - g.x(0, m) + 0.8f * r) * k, y), r * 0.5f, dq.solid, c.bg)
                    if (whole) wholeWord(box, ms, listOf(dq.solid) + warm, c.text, c.bg, false)
                }
                if (q.points > 0 && !tied && (!shown || ms >= Shed.ROW - 260)) write("+${q.points}", g.pointsOf(i, m, roll), r * 0.36f, lerp(if (c.dark) dq.onCloth else c.text, c.text2, soft))
            }
            fun near(i: Int) = !g.rolls || i > roll - 1f && i < roll + g.rows
            fun kept(draw: () -> Unit) = if (g.rolls) clipRect(-size.width, g.beam + 0.1f * r, 2 * size.width, under) { draw() } else draw()
            kept {
                for (i in 0 until last) if (near(i)) row(i)
                if (lit != null && !stirring && near(last)) row(last)
                // Alone: a tied line, and below it extra time.
                if (par < tries && grown >= 1f && near(par)) {
                    val y = g.y(par, roll) - g.gap / 2; val a = g.x(0, m) - 0.12f * r; val b = g.right(m) + 0.12f * r
                    drawLine(c.text, Offset(a, y), Offset(b, y), 1.6.dp.toPx(), StrokeCap.Round); drawCircle(c.text, 2.6.dp.toPx(), Offset(a, y)); drawCircle(c.text, 2.6.dp.toPx(), Offset(b, y))
                }
                // Rows nobody has woven yet.
                if (w.open) for (i in w.rows.size until tries) if (near(i)) {
                    val from = 0.42f + i * 0.38f / tries; if (strung(from, 0.2f) <= 0f) continue
                    for (j in 0 until m) { val k = out3(strung(from + (if (j < was) 0f else 0.2f - 0.2f * i / tries), 0.2f)); if (k <= 0f) continue; val o = Offset(col(j), g.y(i, roll) + (1f - k) * r * 0.3f); drawRoundRect(c.surface.copy(alpha = 0.55f * k), o, Size(r, r), round); drawRoundRect(c.line.copy(alpha = k * (1f - quiet)), o, Size(r, r), round, style = Stroke(hair, pathEffect = if (i >= par) dashes else null)) }
                }
            }
            if (lit != null && stirring) {
                dusk(Rect(g.x(0, m) - 0.4f * r, g.y(last, roll), g.right(m) + 0.4f * r, g.y(last, roll) + r), lean(ms, whole) * if (lit.by == me) 1f else 0.6f, c.bg, c.dark)
                row(last)
            }
            // Which word it is, while it is strung.
            if (grown < 1f) {
                val k = strung(0.18f, 0.8f); val a = (k * 5f).coerceAtMost(1f) * (1f - ((k - 0.55f) / 0.45f).coerceIn(0f, 1f))
                val waits = typed.isNullOrEmpty() && draft?.word.isNullOrEmpty()
                if (a > 0f && waits) write("Word ${n + 1}", Offset(mid, g.y(1, 0f) + r * (1.1f - 0.25f * out3(k))), r * (0.9f + 0.12f * k), c.text.copy(alpha = a))
                if (a > 0f && waits && words.any { it.size != m }) write("${spelt(m).lowercase()} letters", Offset(mid, g.y(2, 0f) + r * 0.72f), r * 0.5f, c.text2.copy(alpha = a))
                if (waits) return // whoever types at once sees it at once
            }
            // Letters on their way and letters being typed, each in the row they are for: mine first, below them the other one's.
            if (w.open && n == at) kept {
                val k = if (turns) handing() else 1f; val to = if (own >= 0) own else their
                if (k < 1f && to >= 0) passOn(g, w, to, m, roll, k, finder(if (own >= 0) me else other), if (to > 0 && !w.rows[to - 1].lamp) finder(w.rows[to - 1].by).solid else c.lineStrong)
                /** How far the shuttle has dyed the square [j] on its way along the row. */
                fun dyed(j: Int) = if (k >= 1f) 1f else ((k * 1.35f * m - j) / 1.2f).coerceIn(0f, 1f)
                if (sent >= 0 && onWay != null) { for (j in 0 until m) typing(g.tile(sent, j, m, roll), r, round, onWay.word.getOrNull(j), finder(me), false, lifted = 1f); shuttle(Offset(g.x(0, m) - 0.4f * r, g.y(sent, roll) + r / 2), r * 0.5f, finder(me).solid, c.bg) }
                if (own >= 0 && typed != null) {
                    val sh = shake().dp.toPx()
                    for (j in 0 until m) typing(g.tile(own, j, m, roll) + Offset(sh, 0f), r, round, typed.getOrNull(j), finder(me), j == typed.length && dyed(j) >= 1f, abs(sh) > 0.4f && j < typed.length)
                    if (turns) for (j in typed.length until m) { val a = dyed(j); if (a > 0f) drawRoundRect(finder(me).solid.copy(alpha = 0.75f * a), g.tile(own, j, m, roll) + Offset(hair / 2, hair / 2), Size(r - hair, r - hair), round, style = Stroke(hair * 1.3f)) }
                    seatShape(me, g.sideOf(own, m, roll), r * (if (turns) 0.2f else 0.17f) * settle(((k - 0.15f) / 0.6f).coerceIn(0f, 1f)), finder(me).solid)
                }
                if (their >= 0) {
                    val s = draft?.word.orEmpty(); val o = g.sideOf(their, m, roll); val dt = finder(other)
                    for (j in 0 until m) typing(g.tile(their, j, m, roll), r, round, s.getOrNull(j), dt, (s.isNotEmpty() || turns) && j == s.length && dyed(j) >= 1f, waits = dyed(j) > 0.5f, soft = if (turns) 0f else quiet)
                    if (s.isNotEmpty() || turns) drawCircle(dt.solid.copy(alpha = 0.14f + 0.2f * breath()), r * 0.3f, o)
                    seatShape(other, o, r * (if (turns) 0.2f else 0.17f) * settle(((k - 0.15f) / 0.6f).coerceIn(0f, 1f)), dt.solid.copy(alpha = if (s.isEmpty() && !turns) 0.6f else 1f))
                }
            }
        }

        /** What is drawn is folded towards the place [to] of the way: [k] 0 as it is, 1 gone into it. */
        fun DrawScope.folded(to: Rect, k: Float, draw: DrawScope.() -> Unit) {
            if (k <= 0f) return draw()
            if (k >= 1f) return
            val mid = Offset((g.x(0, FIVE) + g.right(FIVE)) / 2, (g.beam + g.end) / 2)
            val s = 1f + (minOf(to.width / (g.right(FIVE) - g.x(0, FIVE)), to.height / (g.end - g.beam)) - 1f) * k
            drawContext.canvas.saveLayer(Rect(Offset.Zero, size), androidx.compose.ui.graphics.Paint().apply { alpha = 1f - k * k })
            withTransform({ translate((to.center.x - mid.x) * k, (to.center.y - mid.y) * k); scale(s, s, mid) }) { draw() }
            drawContext.canvas.restore()
        }

        onDrawBehind {
            val on = step()
            val corner = CornerRadius(10.dp.toPx())
            val p = pass(); val k = passing()
            val moving = k < 1f && (p.from != p.to || hand != p.to)
            val shownNow = if (hand != p.to && k < 1f) p.to else hand // the first frame after a change: nothing has moved yet
            drawPath(g.cord(g.cell(shownNow, on), words[shownNow].size), c.text.copy(alpha = 0.55f), style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.cornerPathEffect(8.dp.toPx())))

            // ---- the way: what is done, what is looked for, what is still to come
            for (w in words) {
                val cell = g.cell(w.n, on); val ms = stirs[w.n].value
                val row = w.rows.lastOrNull(); val whole = row?.whole == true
                val stirring = ms < When.ends(whole)
                val held = w.n == hand
                val shut = !w.open && w.state != "coming" && (!stirring || ms > if (whole) When.arrives(w.size - 1) else Shed.ROW)
                val sway = if (stirring && !held) sin(ms / 110f) * 2.4f * (1f - ms / When.ends(whole)) else 0f
                withTransform({ rotate(sway, Offset(cell.center.x, cell.top)) }) {
                    val dy = dyeAt('g', w.by)
                    if (held) drawRoundRect(Color.Black.copy(alpha = if (c.dark) 0.4f else 0.14f), cell.topLeft + Offset(0f, 2.5f.dp.toPx()), cell.size, corner)
                    if (shut) {
                        // Done: the word, in the dye of whoever found it, folded and tied.
                        val found = w.by >= 0
                        drawRoundRect(if (found) dy.tint else c.surface.copy(alpha = 0.82f), cell.topLeft, cell.size, corner)
                        if (found) texture(cell.topLeft, cell.size, corner, 'g', dy.solid.copy(alpha = 0.10f))
                        drawRoundRect(if (held) c.text else if (found) dy.solid else c.lineStrong, cell.topLeft, cell.size, corner, style = Stroke((if (held) 2f else 1.4f).dp.toPx(), pathEffect = if (found || held) null else dashes))
                        val flat = cell.width > 2.2f * cell.height; val sign = if (flat) cell.height * 0.55f else 0f
                        val px = minOf(cell.height * if (flat) 0.5f else 0.36f, 26.dp.toPx())
                        fitted(w.answer.uppercase(), Offset(cell.center.x + sign / 2, if (flat || !found) cell.center.y else cell.top + cell.height * 0.42f), px, cell.width - 8.dp.toPx() - sign, if (found) c.text else c.text2)
                        if (found) {
                            seatShape(w.by, if (flat) Offset(cell.left + sign * 0.75f, cell.center.y) else Offset(cell.center.x, cell.top + cell.height * 0.78f), minOf(5.dp.toPx(), cell.height * 0.11f), dy.solid)
                            knot(Offset(cell.right - 9.dp.toPx(), cell.top + 1.dp.toPx()), dy.solid, c.bg, 5.dp.toPx() * settle(((ms - When.arrives(w.size - 1)) / 400f).coerceIn(0f, 1f)))
                        }
                    } else if (w.state == "coming" || w.state == "left") {
                        // Still to come: folded over, only its number is on it.
                        drawRoundRect(c.surface.copy(alpha = 0.5f), cell.topLeft, cell.size, corner)
                        drawRoundRect(c.line, cell.topLeft, cell.size, corner, style = Stroke(1.dp.toPx()))
                        val f = minOf(cell.width, cell.height) * 0.26f
                        drawPath(Path().apply { moveTo(cell.right - f, cell.bottom); lineTo(cell.right - f, cell.bottom - f); lineTo(cell.right, cell.bottom - f); close() }, c.lineStrong.copy(alpha = 0.5f))
                        write("${w.n + 1}", cell.center, minOf(cell.height * 0.42f, 20.dp.toPx()), c.text2)
                        // Where the words differ in length: a stitch for each letter it will have.
                        if (words.any { it.size != w.size }) { val p1 = minOf(cell.width / 9f, 6.dp.toPx()); val y = cell.top + cell.height * 0.84f; for (j in 0 until w.size) { val x = cell.center.x + (j - (w.size - 1) / 2f) * p1; drawLine(c.text2, Offset(x - p1 * 0.27f, y), Offset(x + p1 * 0.27f, y), 1.6.dp.toPx(), StrokeCap.Round) } }
                    } else {
                        // The one that is looked for: its places as they become known, and a ring for each letter that waits for its place.
                        val i = g.Inside(cell, w.size); val less = CornerRadius(i.small * 0.18f); val edge = if (held) c.text else c.lineStrong
                        drawRoundRect(c.surface, cell.topLeft, cell.size, corner)
                        drawRoundRect(edge, cell.topLeft, cell.size, corner, style = Stroke(2.dp.toPx()))
                        for (j in 0 until w.size) {
                            val (ch, by) = w.places[j]
                            val coming = stirring && row != null && !row.lamp && row.find(j) == 'p' && ms < When.arrives(j)
                            if (ch == null || coming || by == -1) drawRoundRect(c.lineStrong, i.place(j), Size(i.small, i.small), less, style = Stroke(hair, pathEffect = dashes)) else woven(i.place(j), i.small, less, 'g', ch, by, false)
                        }
                        write("${w.n + 1}", i.numeral, i.digit, c.text)
                        val hidden = if (stirring && row != null) (0 until w.size).filter { row.find(it) == 'n' && ms < When.arrives(it) }.map { row.word[it] }.toMutableList() else mutableListOf()
                        w.near.take(w.size).forEachIndexed { n, (ch, by) ->
                            if (row != null && by == row.by && hidden.remove(ch)) return@forEachIndexed
                            val o = i.waiting(n); val dn = dyeAt('y', by)
                            // Where a ring round the letter would leave no room for it, the letter stands alone, in the dye of its finder.
                            if (i.bead >= 6.dp.toPx()) { drawCircle(dn.tint, i.bead, o); drawCircle(dn.solid, i.bead * 0.9f, o, style = Stroke((i.bead * 0.2f).coerceAtLeast(1.4.dp.toPx()))); write(ch.uppercase(), o, i.bead * 1.25f, c.text) }
                            else { if (hue != null) drawCircle(dn.solid, i.bead * 1.3f, o); write(ch.uppercase(), o, i.bead * 2.1f, if (hue != null) dn.onSolid else dn.solid) }
                        }
                        // The rows that are used, along its hem, each in the dye of whoever wove it.
                        val each = i.across / tries; val y = cell.bottom - cell.height * 0.055f - 1.dp.toPx()
                        for (q in 0 until tries) {
                            val by = w.rows.getOrNull(q)?.by
                            drawLine(if (by == null) c.line else finder(by).solid, Offset(i.x0 + q * each + each * 0.14f, y), Offset(i.x0 + (q + 1) * each - each * 0.14f, y), if (by == null) hair else 2.6.dp.toPx(), StrokeCap.Round)
                        }
                        if (their >= 0 && !draft?.word.isNullOrEmpty()) {
                            val u = (cell.height * 0.14f).coerceIn(5.5f.dp.toPx(), 7.dp.toPx()); val dt = finder(other)
                            drawCircle(dt.solid.copy(alpha = 0.16f + 0.2f * breath()), u * (1.1f + 0.25f * breath()), i.badge); drawCircle(c.surface, u, i.badge); drawCircle(dt.solid, u, i.badge, style = Stroke(1.4.dp.toPx())); seatShape(other, i.badge, u * 0.55f, dt.solid)
                        }
                    }
                }
            }

            // ---- the loom
            if (!moving) loom(hand, g.roll, 1f)
            else if (hand != p.to) loom(p.to, g.rolled(words[p.to].rows.size), 1f)
            else {
                val out = inOut((k / 0.55f).coerceAtMost(1f)); val born = ((k - 0.3f) / 0.7f).coerceIn(0f, 1f)
                if (p.fresh && born > 0f) loom(p.to, 0f, born.coerceAtMost(0.999f)) else if (!p.fresh && k > 0.25f) folded(g.cell(p.to, on), 1f - out3((k - 0.25f) / 0.75f)) { loom(p.to, g.roll, 1f) }
                folded(g.cell(p.from, on), out) { loom(p.from, g.rolled(words[p.from].rows.size), 1f) }
                if (k == 0f) return@onDrawBehind
            }

            // ---- what was found flies to its cloth, and the points to whoever found it
            for (x in words) {
                val t = stirs[x.n].value; val q = x.rows.lastOrNull() ?: continue
                if (t >= When.ends(q.whole)) continue
                val i = x.rows.lastIndex; val held = x.n == hand && !moving; val dq = finder(q.by)
                if (held && !q.lamp) {
                    val to = g.Inside(g.cell(x.n, on), x.size)
                    var n = x.near.size - q.finds.count { it == 'n' }.coerceAtMost(x.near.size)
                    for (j in 0 until x.size) {
                        val f = ((t - When.flies(j)) / When.FLY).coerceIn(0f, 1f)
                        val start = g.tile(i, j, x.size) + Offset(r / 2, r / 2)
                        if (q.find(j) == 'p') flight(start, to.place(j) + Offset(to.small / 2, to.small / 2), f, dyeAt('g', q.by).solid, r, to.small / r) { o, s -> woven(o - Offset(r * s / 2, r * s / 2), r * s, CornerRadius(round.x * s), 'g', q.char(j), q.by, false) }
                        else if (q.find(j) == 'n') flight(start, to.waiting(n++.coerceIn(0, x.size - 1)), f, dyeAt('y', q.by).solid, r, to.bead * 2 / r) { o, s -> val dn = dyeAt('y', q.by); drawCircle(dn.tint, r * s / 2, o); drawCircle(dn.solid, r * s * 0.46f, o, style = Stroke(r * s * 0.08f)); write(q.char(j)!!.uppercase(), o, r * s * 0.55f, c.text) }
                    }
                }
                if (q.points > 0) {
                    val f = ((t - When.counts(q.whole)) / When.COUNT).coerceIn(0f, 1f)
                    val place = seats(); val seen = place.width > 1f && place.height > 1f
                    val cols = if (seen && place.height > place.width * 0.6f) 1 else if (people < 3) people else abreast(people, place.width.toDp())
                    val lines = (people + cols - 1) / cols
                    val home = if (seen) Offset(place.left + place.width * (q.by % cols + 0.5f) / cols, place.top + place.height * (q.by / cols + 0.5f) / lines) else Offset(size.width * (q.by + 0.5f) / people, -14.dp.toPx())
                    val start = if (held) g.pointsOf(i, x.size) else g.cell(x.n, on).center
                    val u = maxOf(r, 30.dp.toPx())
                    flight(start, home, f, dq.solid, u, 0.8f) { o, s -> drawCircle(dq.solid, u * 0.5f * s, o); drawCircle(dq.onSolid.copy(alpha = 0.5f), u * 0.43f * s, o, style = Stroke(1.dp.toPx(), pathEffect = dashes)); write("+${q.points}", o, u * 0.42f * s, dq.onSolid) }
                }
            }
        }
    }
}

/** How long the turn takes to go over, in ms: shorter than the way of a finger to the first key. */
private const val HANDING = 520

/** The turn goes over: a thread runs from whoever wove the row before to the row [i], and the shuttle carries it along there, in the dye of whoever has it now. */
private fun DrawScope.passOn(g: FourGeo, w: Cloth4, i: Int, n: Int, roll: Float, k: Float, to: Dye, from: Color) {
    val y = g.y(i, roll) + g.r / 2; val a = g.x(0, n) - 0.4f * g.r; val x = a + (g.right(n) - g.x(0, n) + 0.8f * g.r) * inOut((k * 1.1f).coerceAtMost(1f)); val away = 1f - ((k - 0.7f) / 0.3f).coerceIn(0f, 1f)
    if (i > 0 && w.rows.size >= i) { val s = g.sideOf(i - 1, n, roll); val e = g.sideOf(i, n, roll); drawLine(from.copy(alpha = 0.8f * away), s, s + (e - s) * (k * 3f).coerceAtMost(1f), 2.dp.toPx(), StrokeCap.Round) }
    drawLine(to.solid.copy(alpha = 0.9f * away), Offset(a, y), Offset(x, y), 2.4.dp.toPx(), StrokeCap.Round)
    if (away > 0f) shuttle(Offset(x, y), g.r * 0.5f * (0.4f + 0.6f * away), to.solid, to.onSolid)
}

/** The keys while somebody else guesses: they lie a little lower and paler, and rise when the turn comes. Only their picture moves, never the place a finger meets. */
@Composable
private fun RestingKeys(on: Boolean, keys: @Composable () -> Unit) {
    val k = animateFloatAsState(if (on) 1f else 0f, if (Ui.still) snap() else tween(260), label = "the keys rest")
    Box(Modifier.testTag(if (on) "keys rest" else "keys").graphicsLayer { alpha = 1f - 0.48f * k.value; translationY = 3.dp.toPx() * k.value }) { keys() }
}

/** A place to draw in, with what is worked out once for its size. */
@Composable
private fun Canvas0(modifier: Modifier, draw: androidx.compose.ui.draw.CacheDrawScope.() -> androidx.compose.ui.draw.DrawResult) = androidx.compose.foundation.layout.Spacer(modifier.drawWithCache(draw))

// ---- for whoever does not see the screen

private fun spokenRow(r: Row4, names: List<String>) =
    if (r.lamp) "${nameAt(names, r.by)}, lamp: ${r.letter.uppercase()} at place ${r.pos + 1}"
    else "${nameAt(names, r.by)}, " + r.word.indices.joinToString(", ") { "${r.char(it)?.uppercase()} ${markWords(r.mark(it))}" } + ", ${pointsOf(r.points)}"

private fun spokenLoom(w: Cloth4, typed: String?, onWay: String?, tries: Int, names: List<String>, theirs: Pair<Int, String>?) = buildString {
    fun letters(x: String) = x.uppercase().toList().joinToString(" ")
    append("${w.name} on the loom. "); if (w.size != FIVE) append("It has ${spelt(w.size).lowercase()} letters. ")
    w.rows.forEachIndexed { i, r -> append("Row ${i + 1}: ${spokenRow(r, names)}. ") }
    if (!w.open) append(if (w.by >= 0) "Found by ${within(nameAt(names, w.by))}: ${w.answer.uppercase()}." else "Closed. The word was ${w.answer.uppercase()}.")
    else {
        append("${tries - w.rows.size} of $tries ${if (names.size == 1) "" else "shared "}rows left.")
        if (theirs != null) append(if (theirs.second.isEmpty()) " ${guessing(names, theirs.first)}." else " ${nameAt(names, theirs.first)} is typing: ${letters(theirs.second)}.")
        if (onWay != null) append(" On its way: ${letters(onWay)}.")
        if (typed != null) append(" You are typing: " + if (typed.isEmpty()) "nothing yet." else letters(typed) + ".")
    }
}

private fun spokenCloth(w: Cloth4, tries: Int, names: List<String>, there: List<String>) = buildString {
    append("${w.name}: ")
    when {
        w.by >= 0 -> append("${w.answer.uppercase()}, found by ${within(nameAt(names, w.by))}")
        w.state == "coming" -> append("still to come" + if (w.size != FIVE) ", ${spelt(w.size).lowercase()} letters" else "")
        !w.open -> append("closed, it was ${w.answer.uppercase()}")
        else -> {
            append("row ${w.rows.size + 1} of $tries. ")
            val placed = w.places.withIndex().filter { it.value.first != null }
            append(if (placed.isEmpty()) "No letter in its place yet" else placed.joinToString(", ") { (i, p) -> "letter ${i + 1} is ${p.first!!.uppercase()}" })
            if (w.near.isNotEmpty()) append(". Also in the word: " + w.near.joinToString(", ") { it.first.uppercase() })
            if (there.isNotEmpty()) append(". ${there.joinToString(" and ")} ${if (there.size == 1) "is" else "are"} typing")
        }
    }
}

// ---- the closing page: who found what

/** For each person their points and what they are made of; then the four words, every letter in the dye of whoever was first with it. */
@Composable
internal fun FourResult(words: List<Cloth4>, players: List<JsonObject>, names: List<String>, table: Boolean = false, par: Int = 9) {
    val c = Ui.c
    val finder = finders()
    Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().clip(Shape.l).background(c.surface).padding(if (table) 12.dp else 14.dp).testTag("who found what"), Arrangement.spacedBy(if (table) 8.dp else 12.dp)) {
        if (table) FoundTable(players, names) else players.indices.sortedByDescending { players[it].int("points", 0) }.forEach { i ->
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
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) { two.forEach { w -> WordOf(w, names, par, finder, Modifier.weight(1f)) } }
        }
    }
}

/** The same in a line for each person: for several people, and for phones where the cards of the end have little room. */
@Composable
private fun FoundTable(players: List<JsonObject>, names: List<String>) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val c = Ui.c
    val each = (maxWidth * 0.175f).coerceAtMost(76.dp); val rest = maxWidth - each * 4
    val called = oneSize(players.indices.map { nameAt(names, it) }, Type.label, rest - 24.dp)
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(3.dp)) {
        Row(Modifier.fillMaxWidth().clearAndSetSemantics { }) {
            Spacer(Modifier.width(rest))
            listOf("words", "letters", "placed", "points").forEach { Whole(it, Type.meta.copy(textAlign = TextAlign.End), Modifier.width(each).padding(start = 4.dp), c.text2) }
        }
        players.indices.sortedByDescending { players[it].int("points", 0) }.forEach { i ->
            val p = players[i]; val n = listOf(p.int("words", 0), p.int("letters", 0), p.int("placed", 0), p.int("points", 0))
            Row(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "${nameAt(names, i)}: ${pointsOf(n[3])}. ${count(n[0], "word")}, ${count(n[1], "letter")} found, ${n[2]} placed" }, verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.width(rest), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Mark(i, 16.dp); Say(nameAt(names, i), called, color = c.text, lines = 1) }
                n.forEachIndexed { k, x -> Say("$x", if (k == 3) Type.titleSmall else Type.label, Modifier.width(each), if (k == 3) c.text else c.text2, 1, TextAlign.End) }
            }
        }
    }
}

private fun count(n: Int, what: String) = if (n == 1) "1 $what" else "$n ${what}s"

@Composable
private fun WordOf(w: Cloth4, names: List<String>, par: Int, finder: (Int) -> Dye, modifier: Modifier) {
    val c = Ui.c; val hue = rememberHue(names.size == 1)
    val told = w.places.mapIndexed { i, (ch, by) -> "${ch?.uppercase()} " + if (by >= 0) "by ${within(nameAt(names, by))}" else if (by == LAMP) "by the lamp" else "not found" }.joinToString(", ")
    Column(modifier.semantics(mergeDescendants = true) { contentDescription = "${w.answer.uppercase()}: $told" }, Arrangement.spacedBy(4.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val side = minOf((maxWidth - 3.dp * (w.places.size - 1)) / w.places.size, 34.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                w.places.forEach { (ch, by) -> Tile(ch, by, side) { hue?.invoke('g') ?: finder(it) } }
            }
        }
        Whole(if (w.by >= 0 && names.size == 1) "Row\u00a0${w.rows.size}" + (if (w.rows.size > par) ", extra\u00a0time" else "") else if (w.by >= 0) "${nameAt(names, w.by)}, row\u00a0${w.rows.size}" else if (w.state == "closed") "Not found" else "Left open", Type.meta, color = c.text2, lines = 2)
    }
}
