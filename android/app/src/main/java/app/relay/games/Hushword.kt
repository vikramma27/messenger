package app.relay.games

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.relay.core.Room as Table
import app.relay.ui.Btn
import app.relay.ui.Button
import app.relay.ui.Dye
import app.relay.ui.Knot
import app.relay.ui.Pluck
import app.relay.ui.Say
import app.relay.ui.Shape
import app.relay.ui.Tap
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.Whole
import app.relay.ui.forText
import app.relay.ui.cloth
import app.relay.ui.cord
import app.relay.ui.future
import app.relay.ui.haptics
import app.relay.ui.knot
import app.relay.ui.rememberPluck
import app.relay.ui.thread
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.put

// Hushword: everybody looks for the same hidden word of five letters at once.
// Each guess is woven into a small cloth: five warp threads hang from a beam, every row is one pass of the weft.
// Below row six (par) the warp runs dashed, as the future runs dashed in a conversation: that is extra time.
// Colour never speaks alone: right place = closed knot and plain weave, elsewhere = open ring and twill, not there = bare paper.

internal const val FIVE = 5
/** When all five letters of a guess are turned and signed; how it looks until then is in Reveal.kt. */
private const val TURNED = Shed.ROW

/** One row as the server sends it. A lamp row has [pos]; other players' rows come without letters. */
private data class WordRow(val word: String, val marks: String, val pos: Int, val letter: String) {
    val lamp get() = pos >= 0
    fun mark(i: Int): Char = if (lamp) (if (i == pos) 'g' else ' ') else marks.getOrElse(i) { ' ' }
    fun char(i: Int): Char? = if (lamp) letter.firstOrNull()?.takeIf { i == pos } else word.getOrNull(i)
    val found get() = !lamp && marks.length == FIVE && marks.all { it == 'g' }
}

private fun rowsOf(p: JsonObject?): List<WordRow> = p?.objs("rows").orEmpty().map { r ->
    if (r.containsKey("pos")) WordRow("", "", r.int("pos").coerceIn(0, FIVE - 1), r.str("letter").lowercase())
    else WordRow(r.str("word").lowercase(), r.str("marks"), -1, "")
}

internal fun markWords(m: Char) = when (m) { 'g' -> "right place"; 'y' -> "in the word, other place"; '-' -> "not in the word"; else -> "unknown" }
private fun rank(m: Char) = when (m) { 'g' -> 3; 'y' -> 2; '-' -> 1; else -> 0 }

private class Hues(val right: Color, val onRight: Color, val near: Color, val onNear: Color, val miss: Color, val onMiss: Color)

@Composable
private fun hues(): Hues { val c = Ui.c; return Hues(c.dyes[2].solid, c.dyes[2].onSolid, c.dyes[1].solid, c.dyes[1].onSolid, c.surface3, c.text2) }

@Composable
fun Hushword(t: Table, names: List<String>, busy: Boolean, send: (JsonObject) -> Unit, header: @Composable () -> Unit, hints: Boolean = false) {
    val game = t.game ?: return
    val me = t.you
    val tries = game.int("tries", 8).coerceIn(1, 12)
    val par = game.int("par", 6).coerceIn(1, tries)
    val players = game.objs("players")
    // Live signs are read here, at the top, and handed down: reads deep inside nested layouts did not follow a change.
    val typingBy = players.map { it.int("seat") }.filter { it != me }.associateWith { signOf(it, "typing")?.value ?: -1 }
    val hereTop = LocalHere.current
    val mine = players.firstOrNull { it.int("seat") == me }
    val rows = rowsOf(mine)
    val legal = game.objs("legal")
    fun can(type: String) = legal.any { it.str("type") == type }
    val canGuess = can("guess") && rows.size < tries
    val lampOk = hints && game.flag("lamp") && can("lamp") && rows.size < tries
    val stopOk = can("stop")
    val over = game.str("phase") == "over"
    val answer = game.str("answer").lowercase()
    val found = mine?.flag("found") == true || rows.lastOrNull()?.found == true
    val done = mine != null && (mine.flag("done") || found || (!canGuess && (over || rows.size >= tries)))
    val gaveUp = done && !found && rows.size < tries
    val others = players.filter { it.int("seat") != me }
    val waiting = others.count { !it.flag("done") && !it.flag("out") && !it.flag("found") }
    val events = t.events.orEmpty()
    val still = Ui.still
    val tap = haptics()
    val scope = rememberCoroutineScope()

    // Typing is local. A refused guess keeps its letters; the next own row clears them.
    // A sent word leaves the typing row at once, so the next one can be typed while it travels;
    // if the service refuses it, it comes back.
    var typed by rememberSaveable { mutableStateOf("") } // also when the app lock closes over the table
    TellOnChange("typing", typed.length, true)
    var travelling by remember { mutableStateOf<String?>(null) }
    var sentAt by remember { mutableIntStateOf(-1) }
    LaunchedEffect(rows.size, busy) {
        val w = travelling ?: return@LaunchedEffect
        if (rows.size > sentAt) travelling = null
        else if (!busy) { if (typed.isEmpty()) typed = w; travelling = null }
    }
    var note by remember(rows.size) { mutableStateOf<String?>(null) }
    var asked by remember { mutableIntStateOf(0) } // 1: the lamp, 2: giving up
    // A press while the last guess is still on its way is kept and sent the moment the answer is in, never dropped.
    var waitingSend by remember { mutableStateOf<String?>(null) } // "guess", "lamp" or "stop"
    val ask = if (asked == 1 && lampOk || asked == 2 && stopOk) asked else 0

    // The row that was just woven turns tile after tile; a found row is tied off.
    val woven = events.lastOrNull { it.seat == me && (it.type == "guess" || it.type == "lamp") }
    // It belongs to the row, not to the state of the table: what the others do meanwhile must not end it.
    val revealRow = remember(t.id, rows.size) { if (woven != null && !still) rows.lastIndex else -1 }
    val reveal = remember(t.id, rows.size) { Animatable(if (revealRow < 0) TURNED.toFloat() else 0f) }
    val tied = remember(t.id, rows.size) { events.any { it.seat == me && it.type == "found" } }
    val tie = remember(t.id, rows.size) { Animatable(if (still || !tied) 1f else 0f) }
    val glory = remember(t.id, rows.size) { Animatable(if (still || !tied) 1f else 0f) }
    val shown by remember(reveal) { derivedStateOf { reveal.value >= TURNED } }
    LaunchedEffect(reveal) {
        if (reveal.value < TURNED) reveal.animateTo(TURNED.toFloat(), tween(TURNED, easing = LinearEasing))
        if (tie.value < 1f) {
            launch { glory.animateTo(1f, tween(Shed.WORD, easing = LinearEasing)) }
            tie.animateTo(1f, tween(1200, easing = FastOutSlowInEasing))
        }
    }
    val skipped = LocalSkipped.current
    fun skip() { if (reveal.value < TURNED || glory.value < 1f) { skipped?.longValue = t.rev; scope.launch { reveal.snapTo(TURNED.toFloat()); tie.snapTo(1f); glory.snapTo(1f) } } }
    // A new round: the warp threads run down from the beam before the first row is woven.
    val fresh = rows.isEmpty() && events.none { it.seat == me } && !still
    val warp = remember(t.id, rows.isEmpty()) { Animatable(if (fresh) 0f else 1f) }
    LaunchedEffect(warp) { if (warp.value < 1f) warp.animateTo(1f, tween(820, easing = FastOutSlowInEasing)) }
    val shake = remember { Animatable(0f) }
    val pluck = rememberPluck()
    var plucked by remember { mutableIntStateOf(-1) }
    val pluckJob = remember { arrayOfNulls<Job>(1) }

    fun refuse(why: String) {
        note = why
        tap.play(Tap.ERROR)
        if (!still) scope.launch { shake.snapTo(0f); shake.animateTo(0f, keyframes { durationMillis = 380; 9f at 50; -7f at 120; 5f at 190; -2.5f at 270 }) }
    }
    fun letter(ch: Char) {
        if (!(canGuess || busy && mine != null && !done) || typed.length >= FIVE) return
        typed += ch
        note = null
        tap.play(Tap.PICK)
        if (!still) { plucked = typed.length - 1; pluckJob[0]?.cancel(); pluckJob[0] = scope.launch { pluck.go() } }
    }
    fun back() { if (typed.isNotEmpty()) { typed = typed.dropLast(1); note = null } }
    fun enter() {
        when {
            typed.length < FIVE -> refuse("Five letters, please")
            rows.any { !it.lamp && it.word == typed } -> refuse("You tried ${typed.uppercase()} already")
            busy -> { waitingSend = "guess"; note = "Sending as soon as the last guess is in"; tap.play(Tap.PICK) }
            !canGuess -> refuse("No more rows")
            else -> { waitingSend = null; tap.play(Tap.SEND); val w = typed; travelling = w; sentAt = rows.size; typed = ""; send(action("guess") { put("word", w) }) }
        }
    }
    fun lamp() { asked = 0; if (busy) { waitingSend = "lamp"; note = "The lamp lights as soon as the last guess is in" } else if (lampOk) { waitingSend = null; send(action("lamp")) } else refuse("The lamp cannot be lit now") }
    fun stop() { asked = 0; if (busy) { waitingSend = "stop"; note = "Giving up as soon as the last guess is in" } else if (stopOk) { waitingSend = null; send(action("stop")) } else refuse("This cannot be done now") }
    // What a finger reaches is asked for at the moment of the touch. A reference such as ::enter equals the older one of the same name, so Compose
    // would keep that one, together with the busy moment it was made in.
    val hand = remember { Hand() }
    SideEffect { hand.skip = { skip() }; hand.letter = { letter(it) }; hand.enter = { enter() }; hand.back = { back() }; hand.lamp = { lamp() }; hand.stop = { stop() } }
    LaunchedEffect(busy, rows.size) {
        val w = waitingSend ?: return@LaunchedEffect
        if (busy) return@LaunchedEffect
        waitingSend = null
        note = null
        when (w) { "guess" -> if (typed.length == FIVE) enter(); "lamp" -> lamp(); "stop" -> stop() }
    }

    val news = events.lastOrNull { it.seat != me && it.type in setOf("found", "missed", "stopped", "forfeit") }?.let { e ->
        val who = nameAt(names, e.seat)
        when (e.type) { "found" -> "$who found it in ${e.d.int("used", 0)}."; "missed" -> "$who ran out of rows."; "stopped" -> "$who gave up."; else -> "$who left." }
    }
    val fit = game.int("fit", -1).takeIf { hints && game.flag("twist") && canGuess && it >= 0 }
    val status = note ?: when {
        fit != null -> if (!shown) "" else if (fit == 1) "One word still fits" else "$fit words still fit"
        news != null -> news
        !canGuess -> ""
        rows.size >= par -> "Extra time · row ${rows.size + 1} of $tries"
        else -> "Row ${rows.size + 1} of $tries"
    }

    // The keys know a letter when its row has turned over, not before.
    val states = remember(rows, shown) {
        val m = HashMap<Char, Char>()
        (if (shown) rows else rows.dropLast(1)).forEach { r -> for (i in 0 until FIVE) { val ch = r.char(i) ?: continue; val k = r.mark(i); if (rank(k) > rank(m[ch] ?: ' ')) m[ch] = k } }
        m
    }

    // The word that was sent stands in its row until the answer turns it over, or until the next one is typed.
    val onWay = travelling?.takeIf { rows.size == sentAt && typed.isEmpty() }
    // While I type, my line comes first: the others and the lamp step back. An answer brings them forward again.
    val quiet = shown && !done && !over && (typed.isNotEmpty() || onWay != null)
    val hush = animateFloatAsState(if (quiet) 1f else 0f, if (still) snap() else tween(240), label = "hush")
    val spoken = buildString {
        append("Your cloth: $tries rows, the first $par within par. ")
        rows.forEachIndexed { i, r ->
            if (r.lamp) append("Row ${i + 1}, lamp: ${r.letter.uppercase().ifEmpty { "a letter" }} at place ${r.pos + 1}. ")
            else append("Row ${i + 1}, ${r.word.uppercase().toList().joinToString(" ")}: " + (0 until FIVE).joinToString(", ") { "${r.word.getOrNull(it)?.uppercase() ?: ""} ${markWords(r.mark(it))}" } + ". ")
        }
        if (onWay != null) append("Row ${rows.size + 1}, ${onWay.uppercase().toList().joinToString(" ")}: on its way. ")
        else if (canGuess) append("Row ${rows.size + 1}, typing: " + (if (typed.isEmpty()) "nothing yet" else typed.uppercase().toList().joinToString(" ")) + ". ")
        if (canGuess) append("${tries - rows.size} rows left.")
    }
    val actions = buildList {
        if (canGuess && typed.length == FIVE) add(CustomAccessibilityAction("Send ${typed.uppercase()} as your guess") { enter(); true })
        if (lampOk) add(CustomAccessibilityAction("Use the lamp. It shows one letter and costs one guess") { lamp(); true })
        if (stopOk) add(CustomAccessibilityAction("Give up and see the word") { stop(); true })
    }

    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    val c = Ui.c
    BoxWithConstraints(
        Modifier.fillMaxSize().focusRequester(focus).onKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
            when (e.key) {
                Key.Enter, Key.NumPadEnter -> { enter(); true }
                Key.Backspace -> { back(); true }
                else -> { val ch = e.utf16CodePoint.toChar().lowercaseChar(); if (ch in 'a'..'z') { letter(ch); true } else false }
            }
        }.focusable(),
    ) {
        val compact = maxHeight < 600.dp
        val most = if (compact) 40.dp else if (maxHeight < 760.dp) 46.dp else 52.dp
        val lying = maxWidth > maxHeight && maxWidth >= 584.dp // then the keys stand beside the board, and have to be whole there
        val beside = sideKeys(maxHeight, 0.dp, statusHigh, most)
        val keyHeight = if (lying) beside.keys else most
        val playing = mine != null && !over && !done
        val ended = t.status == "done" || over
        // The found word has its scene first; the card with its name comes when that is nearly over, so that it never covers the row that is shown.
        val carded by remember(reveal, glory) { derivedStateOf { reveal.value >= TURNED && glory.value >= CARD } }
        val settled by remember(reveal, glory) { derivedStateOf { reveal.value >= TURNED && glory.value >= 1f } }
        // Nobody's own rows are worth half a look: when the word was not found, the card of the end tells it, and the loom under the cards steps back.
        val lost = mine != null && !found && ended && t.status == "done"
        val stands by animateFloatAsState(if (lost && settled && LocalEnding.current == null) 0f else 1f, tween(if (still) 0 else 420), label = "the loom steps back")
        CompositionLocalProvider(LocalCallStrip provides LocalCallStrip.current.takeIf { !lying || beside.offer }) { GameStage(
            kind = "words",
            closing = lost,
            opening = if (rows.isEmpty() && events.none { it.seat == me } && !over) t.id else null,
            cast = players.map { it.int("seat") to nameAt(names, it.int("seat")) },
            ending = if (ended && t.status == "done") finishOf("words", game.obj("result"), names, me, if (found) "Found in ${rows.size}." else "The word is out.")
                ?.let { if (lying && !found && mine != null && answer.isNotEmpty()) Finish(it.mood, it.dye, it.other, it.title, "The word was ${answer.uppercase()}.") else it } else null,
            ready = settled,
            header = {
                if (LocalEndPart.current != EndPart.ALL) header() // the facts say the word
                else Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                    // On a phone lying down only one card is in sight: the one with the way on; the banner beside it says the word.
                    if (lying) header()
                    if (!found && mine != null) EndingCard(false, rows.size, par, gaveUp, answer, { 1f }, null)
                    if (!lying) header()
                }
            },
            seats = { CallFaces(t.seats.orEmpty().map { it.account }, players.map { it.int("seat") }, -1, me, names) },
            square = false,
            controlsHeight = (keyHeight * 3 + 12.dp) / LocalDensity.current.fontScale.coerceIn(1f, 1.5f), // the keys do not grow with the size of text: what they do not need is the board's
            status = { StatusLine(if (done && shown) "" else status, if (lying) Modifier.height(beside.news) else Modifier) },
            controls = {
                if (playing || mine != null && !over && !shown) Keys(states, keyHeight, canGuess || busy, typed.length == FIVE, { hand.letter(it) }, { hand.enter() }, { hand.back() })
                else if (others.isNotEmpty() && !over) Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
                    Waiting(others.size, waiting)
                    Say(if (waiting == 1) "Waiting for one more player." else if (waiting > 1) "Waiting for $waiting more players." else "", Type.bodySmall, color = c.text2)
                }
            },
            over = {
                // My own end while the others still play; the end of the whole game is the stage's finale.
                if (ask != 0 && playing || done && carded && t.status != "done") Box(Modifier.fillMaxSize(), Alignment.BottomCenter) {
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(8.dp), Arrangement.spacedBy(10.dp)) {
                        if (ask != 0 && playing) Controls(ask, busy, { asked = it }, { hand.lamp() }, { hand.stop() })
                        if (done && carded) Ending(found, rows.size, par, gaveUp, answer, over, { ((glory.value - CARD) / (1f - CARD)).coerceIn(0f, 1f) })
                    }
                }
            },
            board = {
                // The weaver's room: the loom stands in the light of one lamp; the others weave at its sides.
                val dye = gameDye("words")
                if (stands > 0f) BoxWithConstraints(Modifier.fillMaxSize().graphicsLayer { alpha = stands }.clip(Shape.l).drawBehind {
                    val up = warp.value.coerceIn(0f, 1f)
                    drawRect(dye.tint.copy(alpha = 0.55f))
                    drawCircle(Brush.radialGradient(listOf((if (c.dark) Color(0xFFFFE2B0).copy(alpha = 0.10f) else Color.White.copy(alpha = 0.75f)).copy(alpha = (if (c.dark) 0.10f else 0.75f) * up), Color.Transparent), Offset(size.width / 2, size.height * 0.3f), size.maxDimension * 0.6f), size.maxDimension * 0.6f, Offset(size.width / 2, size.height * 0.3f))
                }) {
                    val side = if (maxWidth >= 600.dp) 96.dp else 68.dp
                    val called = oneSize(others.map { nameAt(names, it.int("seat")) }, Type.meta, side - 18.dp)
                    val tight = maxHeight < 260.dp && LocalDensity.current.fontScale > 1.3f // the words of the lamp stay whole; its picture gives way
                    val left = others.filterIndexed { i, _ -> i % 2 == 0 }
                    val right = others.filterIndexed { i, _ -> i % 2 == 1 }
                    val rowShare = ((revealRow.takeIf { it >= 0 } ?: rows.lastIndex).coerceAtLeast(0) + 0.5f) / (tries + 1f)
                    WordCloth(
                        rows, tries, par, if (canGuess || onWay != null) rows.size else -1, onWay ?: typed, found, revealRow, { reveal.value }, { tie.value }, { glory.value }, { shake.value }, pluck, { plucked },
                        { warp.value },
                        Modifier.fillMaxSize().padding(horizontal = side).graphicsLayer {
                            // The board leans in to the row that is shown, and further to a found word.
                            val by = if (revealRow < 0) 0f else lean(revealMs(reveal.value, glory.value, tied), tied)
                            scaleX = 1f + 0.03f * by; scaleY = scaleX
                            rotationX = 3.5f * by; cameraDistance = 14f * density
                            transformOrigin = TransformOrigin(0.5f, rowShare + 0.04f)
                        }.pointerInput(Unit) { detectTapGestures { hand.skip() } }.semantics { contentDescription = spoken; customActions = actions },
                    )
                    Column(Modifier.align(Alignment.TopStart).width(side).fillMaxHeight().padding(vertical = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
                        left.forEach { p -> Swatch(p, nameAt(names, p.int("seat")), called, tries, par, compact, typingBy[p.int("seat")] ?: -1, hereTop?.let { p.int("seat") !in it } ?: false, quiet) { hush.value } }
                        Spacer(Modifier.weight(1f))
                        if (lampOk && ask == 0) SideKey("Lamp", "Costs a guess", { 1f - hush.value }, !busy, if (tight) null else ({ onLamp -> lantern(onLamp) })) { asked = 1 }
                    }
                    Column(Modifier.align(Alignment.TopEnd).width(side).fillMaxHeight().padding(vertical = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
                        right.forEach { p -> Swatch(p, nameAt(names, p.int("seat")), called, tries, par, compact, typingBy[p.int("seat")] ?: -1, hereTop?.let { p.int("seat") !in it } ?: false, quiet) { hush.value } }
                        Spacer(Modifier.weight(1f))
                        if (stopOk && ask == 0 && playing) SideKey("Give up", null, { 0f }, !busy, null) { asked = 2 }
                    }
                }
            },
        ) }
    }
}

/** A small key at the side of the loom: the lamp, or giving up. [frame]: how plain its edge is; it has none while a word is being typed. */
@Composable
private fun SideKey(label: String, note: String?, frame: () -> Float, enabled: Boolean, icon: (DrawScope.(Color) -> Unit)?, press: () -> Unit) {
    val c = Ui.c
    Column(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(Shape.s).drawBehind {
            val k = frame(); if (k <= 0f) return@drawBehind
            val e = 0.6f.dp.toPx(); val round = CornerRadius(12.dp.toPx())
            drawRoundRect(c.surface.copy(alpha = k), cornerRadius = round); drawRoundRect(c.line.copy(alpha = k), Offset(e, e), Size(size.width - 2 * e, size.height - 2 * e), round, style = Stroke(2 * e))
        }
            .clickable(enabled = enabled, role = Role.Button, onClick = press).padding(horizontal = 4.dp, vertical = 6.dp),
        Arrangement.Center, Alignment.CenterHorizontally,
    ) {
        if (icon != null) { val ink = c.text; Canvas(Modifier.size(18.dp)) { icon(ink) } }
        Whole(label, Type.label.copy(textAlign = TextAlign.Center), color = c.text)
        if (note != null) Whole(note, Type.meta.copy(textAlign = TextAlign.Center), color = c.text2, lines = 2)
    }
}

// ---- the cloth

/** Where the rows stand. Between row [par] and extra time there is always so much room as the words there need at least: [words]. */
internal class WordGeo(size: Size, tries: Int, par: Int, max: Float, words: Float = 0f) {
    val extra: Float
    val gap: Float
    val u: Float
    val left: Float
    val beam: Float
    private val top: Float
    val par = par
    init {
        val hasExtra = tries > par
        val high = 0.55f + tries + (tries - 1) * 0.14f + (if (hasExtra) 0.55f else 0f) + 0.45f
        val free = minOf(size.width / 6.5f, size.height / high, max)
        u = if (hasExtra && free * 0.69f < words) minOf(size.width / 6.5f, (size.height - words) / (high - 0.69f), max) else free
        gap = u * 0.14f
        extra = if (hasExtra) maxOf(u * 0.55f, words - gap) else 0f
        left = (size.width - (FIVE * u + 4 * gap)) / 2
        top = (size.height - high * u - (if (hasExtra) extra - u * 0.55f else 0f)) / 2 + 0.55f * u
        beam = top - 0.3f * u
    }
    fun x(col: Int) = left + col * (u + gap)
    fun y(row: Int) = top + row * (u + gap) + if (row >= par) extra else 0f
    val right get() = x(FIVE - 1) + u
    val boundary get() = y(par) - (extra + gap) / 2
    fun end(tries: Int) = y(tries - 1) + u + 0.3f * u
}

@Composable
private fun WordCloth(
    rows: List<WordRow>, tries: Int, par: Int, typingRow: Int, typed: String, found: Boolean, revealRow: Int,
    reveal: () -> Float, tie: () -> Float, glory: () -> Float, shake: () -> Float, pluck: Pluck, plucked: () -> Int, warp: () -> Float, modifier: Modifier,
) {
    val c = Ui.c
    val h = hues()
    val measurer = rememberTextMeasurer(64)
    val letterStyle = Type.title
    val labelStyle = Type.labelSmall
    Spacer(
        modifier.drawWithCache {
            val g = WordGeo(size, tries, par, 64.dp.toPx(), 19.dp.toPx())
            val u = g.u
            val corner = CornerRadius(min(6.dp.toPx(), u * 0.16f))
            val letters = HashMap<Char, TextLayoutResult>()
            fun glyph(ch: Char) = letters.getOrPut(ch) { measurer.measure(ch.uppercase(), letterStyle.copy(fontSize = (u * 0.5f).toSp(), lineHeight = TextUnit.Unspecified, letterSpacing = 0.sp)) }
            // Between two rows, never over them: the largest letters are as large as that room lets them be.
            val label = measurer.measure("EXTRA TIME", labelStyle.copy(letterSpacing = 0.14.em)).let { l ->
                val room = g.extra + g.gap - 5.dp.toPx()
                if (l.size.height <= room) l else measurer.measure("EXTRA TIME", labelStyle.copy(letterSpacing = 0.14.em, lineHeight = TextUnit.Unspecified, fontSize = (labelStyle.fontSize.toPx() * room / l.size.height).toSp()))
            }
            val hair = 1.2.dp.toPx()
            val dashes = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))
            val dots = PathEffect.dashPathEffect(floatArrayOf(1.2.dp.toPx(), 3.dp.toPx()))
            val bottom = g.end(tries)

            fun DrawScope.letterAt(ch: Char?, tl: Offset, color: Color) {
                ch ?: return
                val l = glyph(ch)
                drawText(l, color, Offset(tl.x + (u - l.size.width) / 2f, tl.y + (u - l.size.height) / 2f))
            }

            fun DrawScope.marked(tl: Offset, m: Char, ch: Char?, lampTile: Boolean) {
                val s = Size(u, u)
                when (m) {
                    'g' -> {
                        drawRoundRect(h.right, tl, s, corner)
                        texture(tl, s, corner, 'g', h.onRight.copy(alpha = 0.13f))
                        if (lampTile) flame(Offset(tl.x + u * 0.8f, tl.y + u * 0.2f), u * 0.1f, h.onRight)
                        else drawCircle(h.onRight, u * 0.065f, Offset(tl.x + u * 0.81f, tl.y + u * 0.19f))
                        letterAt(ch, tl, h.onRight)
                    }
                    'y' -> {
                        drawRoundRect(h.near, tl, s, corner)
                        texture(tl, s, corner, 'y', h.onNear.copy(alpha = 0.16f))
                        drawCircle(h.onNear, u * 0.07f, Offset(tl.x + u * 0.81f, tl.y + u * 0.19f), style = Stroke(u * 0.03f))
                        letterAt(ch, tl, h.onNear)
                    }
                    '-' -> {
                        drawRoundRect(h.miss, tl, s, corner)
                        letterAt(ch, tl, h.onMiss)
                    }
                    else -> drawRoundRect(c.lineStrong.copy(alpha = 0.6f), tl, s, corner, style = Stroke(hair, pathEffect = dots)) // the lamp skipped this place
                }
            }

            onDrawBehind {
                // Warp: five threads from the beam to the last row; dashed through extra time.
                val pl = plucked()
                val wv = warp()
                for (j in 0 until FIVE) {
                    val x = g.x(j) + u / 2
                    val split = if (tries > par) g.boundary else bottom
                    val k = (wv * 1.4f - j * 0.08f).coerceIn(0f, 1f) // the threads drop one after the other
                    val reach = g.beam + (bottom - g.beam) * (1f - (1f - k) * (1f - k))
                    thread(Offset(x, g.beam), Offset(x, minOf(split, reach)), c.lineStrong.copy(alpha = 0.55f), hair, if (j == pl) pluck else null, 4.dp.toPx(), 1f)
                    if (tries > par && reach > split) drawLine(c.lineStrong.copy(alpha = 0.55f), Offset(x, split), Offset(x, reach), hair, StrokeCap.Round, future())
                    if (k >= 1f) knot(Offset(x, bottom), c.lineStrong, c.bg, 2.6.dp.toPx(), ring = 1.5.dp.toPx())
                    else drawCircle(c.lineStrong, 2.dp.toPx(), Offset(x, reach)) // the weight that pulls it down
                }
                // The beam they hang from.
                val beam = Path().apply { moveTo(g.left - 0.4f * u, g.beam); lineTo(g.right + 0.4f * u, g.beam) }
                cord(beam, c.text, (0.08f * u).coerceIn(3.dp.toPx(), 5.dp.toPx()))
                for (j in 0 until FIVE) drawCircle(c.text, u * 0.06f, Offset(g.x(j) + u / 2, g.beam))
                knot(Offset(g.left - 0.4f * u, g.beam), c.text, c.bg, u * 0.09f)
                knot(Offset(g.right + 0.4f * u, g.beam), c.text, c.bg, u * 0.09f)

                // Weft: every woven row has its pass of thread behind the tiles; the newest one runs in with the reveal.
                rows.forEachIndexed { i, r ->
                    if (i >= tries) return@forEachIndexed
                    val y = g.y(i) + u / 2
                    val from = g.left - 0.28f * u; val to = g.right + 0.28f * u
                    val share = if (i == revealRow) out3((reveal() / Shed.lands(FIVE - 1)).coerceIn(0f, 1f)) else 1f
                    if (found && i == rows.lastIndex && (i != revealRow || glory() >= 1f)) { // until then the scene of the found word draws its cord
                        val along = from + (to - from) * min(share, tie())
                        cord(Path().apply { moveTo(from, y); lineTo(along, y) }, c.text, 3.dp.toPx())
                        knot(Offset(from, y), c.text, c.bg, 4.dp.toPx())
                        if (tie() >= 1f) knot(Offset(to, y), c.text, c.bg, 4.dp.toPx())
                    } else drawLine(c.text.copy(alpha = 0.42f), Offset(from, y), Offset(from + (to - from) * share, y), 1.4.dp.toPx(), StrokeCap.Round, if (r.lamp) dots else null)
                }

                // Par: a tied line, and the words for what lies below it.
                if (tries > par) {
                    val y = g.boundary
                    drawLine(c.text, Offset(g.left - 0.4f * u, y), Offset(g.right + 0.4f * u, y), 1.6.dp.toPx(), StrokeCap.Round)
                    knot(Offset(g.left - 0.4f * u, y), c.text, c.bg, 3.dp.toPx(), ring = 1.8.dp.toPx())
                    knot(Offset(g.right + 0.4f * u, y), c.text, c.bg, 3.dp.toPx(), ring = 1.8.dp.toPx())
                    val pad = 8.dp.toPx()
                    val lx = (g.left + g.right) / 2 - label.size.width / 2f
                    drawRoundRect(c.bg, Offset(lx - pad, y - label.size.height / 2f - 2.dp.toPx()), Size(label.size.width + 2 * pad, label.size.height + 4.dp.toPx()), CornerRadius(label.size.height.toFloat()))
                    drawText(label, c.text2, Offset(lx, y - label.size.height / 2f))
                }

                // Tiles: all others first, then the dusk that lies over them while a row is shown, then that row and the one being typed.
                val ms = if (revealRow < 0) 1e6f else revealMs(reveal(), glory(), found)
                val whole = found && revealRow == rows.lastIndex
                val scene = ms < TURNED + if (whole) Shed.WORD else 0
                val lit = Rect(g.x(0), g.y(revealRow.coerceAtLeast(0)), g.right, g.y(revealRow.coerceAtLeast(0)) + u)
                fun hue(m: Char) = when (m) { 'g' -> h.right; 'y' -> h.near; else -> c.lineStrong }
                fun row(i: Int) {
                    val r = rows.getOrNull(i)
                    val sh = if (i == typingRow) shake() else 0f
                    val dx = sh.dp.toPx()
                    for (j in 0 until FIVE) {
                        val tl = Offset(g.x(j) + dx, g.y(i))
                        val s = Size(u, u)
                        when {
                            r != null -> {
                                val m = r.mark(j)
                                val swung = if (i == revealRow && m == 'y') swing(ms, j) else 0f
                                turning(tl, u, corner, if (i == revealRow) ms else 1e6f, j, if (i == revealRow && whole) leap(ms, j, u) else 0f, { at ->
                                    drawRoundRect(c.surface, at, s, corner)
                                    drawRoundRect(c.text, at, s, corner, style = Stroke(2.dp.toPx()))
                                    letterAt(r.char(j), at, c.text)
                                }) { at -> rotate(swung, Offset(at.x + u / 2, at.y)) { marked(at, m, r.char(j), r.lamp && j == r.pos) } }
                            }
                            i == typingRow -> {
                                val ch = typed.getOrNull(j)
                                drawRoundRect(c.surface, tl, s, corner)
                                val refused = abs(sh) > 0.4f
                                if (ch != null) { drawRoundRect(if (refused) c.danger else c.text, tl, s, corner, style = Stroke(2.dp.toPx())); letterAt(ch, tl, c.text) }
                                else drawRoundRect(if (j == typed.length) c.text else c.lineStrong, tl, s, corner, style = Stroke(if (j == typed.length) 1.6.dp.toPx() else hair))
                            }
                            i >= par -> drawRoundRect(c.lineStrong.copy(alpha = 0.7f), tl, s, corner, style = Stroke(hair, pathEffect = dashes))
                            else -> { drawRoundRect(c.surface, tl, s, corner); drawRoundRect(c.line, tl, s, corner, style = Stroke(hair)) }
                        }
                    }
                }

                for (i in 0 until tries) if (i != typingRow && !(scene && i == revealRow)) row(i)
                if (scene) {
                    dusk(Rect(g.left - 0.4f * u, lit.top, g.right + 0.4f * u, lit.bottom), lean(ms, whole), c.bg, c.dark)
                    val r = rows[revealRow]
                    if (whole) wholeWord(lit, ms, listOf(h.right, h.near) + c.players, c.text, c.bg, true)
                    row(revealRow)
                    for (j in 0 until FIVE) if (!r.lamp || j == r.pos) sign(r.mark(j), Offset(g.x(j), lit.top), u, ms, j, hue(r.mark(j)), c.text)
                    for (j in 0 until FIVE) if (r.mark(j) == 'g') upTheWarp(Offset(g.x(j) + u / 2, lit.top), Offset(g.x(j) + u / 2, g.beam), ms, j, h.right, 1.8.dp.toPx())
                    if (whole) wholeWord(lit, ms, listOf(h.right, h.near) + c.players, c.text, c.bg, false)
                }
                // A place that is known keeps its knot on the beam, over its thread.
                for (j in 0 until FIVE) if (rows.withIndex().any { (i, r) -> r.mark(j) == 'g' && (i != revealRow || ms >= Shed.lands(j) + 420) }) drawCircle(h.right, u * 0.1f, Offset(g.x(j) + u / 2, g.beam))
                if (typingRow in 0 until tries) row(typingRow)

                // The shuttle waits at the row being woven, and crosses it while the row turns.
                val shuttleRow = if (revealRow >= 0 && reveal() < TURNED) revealRow else typingRow
                if (shuttleRow in 0 until tries) {
                    val y = g.y(shuttleRow) + u / 2
                    val run = if (shuttleRow == revealRow) (reveal() / Shed.lands(FIVE - 1)).coerceIn(0f, 1f) else 0f
                    val x = g.left - 0.3f * u + (g.right - g.left + 0.6f * u) * run
                    shuttle(Offset(x, y), u * 0.42f, c.text, c.bg)
                }
            }
        },
    )
}

/** Plain weave for a letter in its place, twill for one that belongs elsewhere. */
internal fun DrawScope.texture(tl: Offset, s: Size, corner: CornerRadius, kind: Char, color: Color) {
    val clip = Path().apply { addRoundRect(RoundRect(Rect(tl, s), corner)) }
    val step = 3.5.dp.toPx()
    val w = 0.8.dp.toPx()
    clipPath(clip) {
        if (kind == 'g') {
            var x = tl.x + step / 2
            while (x < tl.x + s.width) { drawLine(color, Offset(x, tl.y), Offset(x, tl.y + s.height), w); x += step }
            var y = tl.y + step / 2
            while (y < tl.y + s.height) { drawLine(color, Offset(tl.x, y), Offset(tl.x + s.width, y), w); y += step }
        } else {
            var k = -s.height
            while (k < s.width) { drawLine(color, Offset(tl.x + k, tl.y + s.height), Offset(tl.x + k + s.height, tl.y), w * 1.6f); k += step * 1.5f }
        }
    }
}

/** A small flame: the lamp lit this letter. */
internal fun DrawScope.flame(at: Offset, r: Float, color: Color) {
    val p = Path().apply {
        moveTo(at.x, at.y - r * 1.5f)
        cubicTo(at.x + r * 0.9f, at.y - r * 0.4f, at.x + r, at.y + r * 0.2f, at.x, at.y + r)
        cubicTo(at.x - r, at.y + r * 0.2f, at.x - r * 0.9f, at.y - r * 0.4f, at.x, at.y - r * 1.5f)
        close()
    }
    drawPath(p, color)
}

/** The weaver's shuttle: a boat with pointed ends and its bobbin. */
internal fun DrawScope.shuttle(at: Offset, len: Float, color: Color, hole: Color) {
    val h = len * 0.2f
    val p = Path().apply {
        moveTo(at.x - len / 2, at.y)
        cubicTo(at.x - len * 0.25f, at.y - h, at.x + len * 0.25f, at.y - h, at.x + len / 2, at.y)
        cubicTo(at.x + len * 0.25f, at.y + h, at.x - len * 0.25f, at.y + h, at.x - len / 2, at.y)
        close()
    }
    drawPath(p, color)
    // the bobbin's yarn, wound along it and running out of its back
    drawLine(hole, Offset(at.x - len * 0.22f, at.y), Offset(at.x + len * 0.22f, at.y), len * 0.07f, StrokeCap.Round)
    drawLine(color, Offset(at.x - len * 0.5f, at.y), Offset(at.x - len * 0.95f, at.y + h * 0.6f), len * 0.05f, StrokeCap.Round)
}

/** The lamp on its button: a lantern hanging from a thread. */
internal fun DrawScope.lantern(color: Color) {
    val w = size.minDimension
    val cx = size.width / 2
    drawLine(color, Offset(cx, 0f), Offset(cx, w * 0.22f), w * 0.07f, StrokeCap.Round)
    drawRoundRect(color, Offset(cx - w * 0.24f, w * 0.26f), Size(w * 0.48f, w * 0.6f), CornerRadius(w * 0.14f), style = Stroke(w * 0.08f))
    flame(Offset(cx, w * 0.6f), w * 0.1f, color)
}

// ---- the others: small swatches of their colours, live

/** One size for all [names] beside a board: the largest in which each of them stands whole in [room], never below six tenths of the usual one. */
@Composable
internal fun oneSize(names: List<String>, style: TextStyle, room: Dp): TextStyle {
    val measurer = rememberTextMeasurer()
    val d = LocalDensity.current
    return remember(names, style, room, d) {
        with(d) {
            // Measured at each size: the room between the letters does not shrink with them.
            fun widest(s: TextStyle) = names.maxOfOrNull { measurer.measure(it, s.forText(it), maxLines = 1, softWrap = false).size.width } ?: 0
            if (widest(style) <= room.toPx()) style else generateSequence(0.98f) { it * 0.97f }.takeWhile { it > 0.6f }.plus(0.6f).map { style.copy(fontSize = (style.fontSize.toPx() * it).toSp(), lineHeight = TextUnit.Unspecified) }.let { all -> all.firstOrNull { widest(it) <= room.toPx() } ?: all.last() }
        }
    }
}

@Composable
private fun Swatch(p: JsonObject, name: String, called: TextStyle, tries: Int, par: Int, compact: Boolean, typingNow: Int = -1, away: Boolean = false, quiet: Boolean = false, hush: () -> Float = { 0f }) {
    val c = Ui.c
    val h = hues()
    val seat = p.int("seat")
    val rows = rowsOf(p)
    val used = p.int("used", rows.size)
    val state = when {
        p.flag("out") -> "Left"
        p.flag("found") -> if (used <= par) "Found in $used" else "Found late"
        p.flag("done") -> if (used >= tries) "Out of rows" else "Gave up"
        else -> "Row ${minOf(used + 1, tries)}"
    }
    // Live: a new row of theirs weaves in tile by tile; when they finish, a knot is tied on their swatch.
    val still = Ui.still
    val grown = remember(seat) { Animatable(rows.size.toFloat()) }
    LaunchedEffect(rows.size) { if (still) grown.snapTo(rows.size.toFloat()) else grown.animateTo(rows.size.toFloat(), tween(760, easing = LinearEasing)) }
    val ended = p.flag("found") || p.flag("done")
    // Live: blank tiles come into their next row as they type (how many letters, never which), and they dim when away.
    val typing = if (ended) -1 else typingNow
    val tieOff = remember(seat) { Animatable(if (ended) 1f else 0f) }
    LaunchedEffect(ended) { if (!ended) tieOff.snapTo(0f) else if (still) tieOff.snapTo(1f) else { delay(420); tieOff.animateTo(1f, tween(520)) } }
    val told = rows.mapIndexed { i, r ->
        if (r.lamp) "row ${i + 1} lamp" else "row ${i + 1}: ${r.marks.count { it == 'g' }} in place, ${r.marks.count { it == 'y' }} elsewhere" +
            (if (r.word.isNotEmpty()) ", ${r.word.uppercase()}" else "")
    }.joinToString("; ")
    Column(
        Modifier.widthIn(min = 52.dp).alpha(if (p.flag("out")) 0.45f else if (away) 0.55f else 1f).semantics(mergeDescendants = true) { contentDescription = "$name, ${shapeNames[seat.coerceIn(0, 5)]}: $state${if (typing > 0) ", typing" else ""}. $told" },
        Arrangement.spacedBy(3.dp), Alignment.CenterHorizontally,
    ) {
        Canvas(Modifier.size(32.dp, if (compact) 44.dp else 54.dp)) {
            val gapK = 0.32f
            val cell = minOf(size.width / (FIVE + (FIVE - 1) * gapK), (size.height - 3.dp.toPx()) / (tries + (tries - 1) * gapK))
            val gap = cell * gapK
            val left = (size.width - (FIVE * cell + (FIVE - 1) * gap)) / 2
            fun y(i: Int) = i * (cell + gap) + if (i >= par) 3.dp.toPx() else 0f
            val r = CornerRadius(cell * 0.2f)
            if (tries > par) drawLine(c.text2, Offset(0f, y(par) - gap / 2 - 1.5.dp.toPx()), Offset(size.width, y(par) - gap / 2 - 1.5.dp.toPx()), 1.dp.toPx())
            val woven = grown.value; val soft = hush(); val full = 1f - 0.4f * soft; val edge = 1f - soft // stepped back: about 60 %, and no outlines
            for (i in 0 until tries) for (j in 0 until FIVE) {
                val tl = Offset(left + j * (cell + gap), y(i))
                val s = Size(cell, cell)
                val there = i < rows.size && (i + 1 <= woven || (woven - i) * FIVE > j)
                when (if (there) rows.getOrNull(i)?.mark(j) else null) {
                    'g' -> drawRoundRect(h.right, tl, s, r, alpha = full)
                    'y' -> { drawRoundRect(h.near, tl, s, r, style = Stroke(1.dp.toPx()), alpha = edge); drawPath(Path().apply { moveTo(tl.x, tl.y); lineTo(tl.x, tl.y + cell); lineTo(tl.x + cell, tl.y + cell); close() }, h.near, full) }
                    '-' -> { drawRoundRect(c.lineStrong, tl, s, r, style = Stroke(0.9.dp.toPx()), alpha = edge); if (soft > 0f) drawCircle(c.lineStrong, cell * 0.24f, tl + Offset(cell / 2, cell / 2), 0.6f * soft) }
                    ' ' -> drawRoundRect(c.lineStrong.copy(alpha = 0.5f * edge), tl, s, r, style = Stroke(0.8.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(1.dp.toPx(), 1.5.dp.toPx()))))
                    else -> if (i == rows.size && j < typing) drawRoundRect(c.text2, tl, s, r, style = Stroke(1.2f.dp.toPx()), alpha = full)
                        else drawCircle(c.line, cell * 0.22f, tl + Offset(cell / 2, cell / 2))
                }
            }
            val k = tieOff.value
            if (k > 0f) {
                val at = Offset(size.width - 4.dp.toPx(), 4.dp.toPx())
                val r = 4.5f.dp.toPx() * settle(k)
                drawCircle(c.bg, r + 1.5f.dp.toPx(), at)
                if (p.flag("found")) drawCircle(h.right, r, at) else drawCircle(c.text2, r * 0.8f, at, style = Stroke(1.5f.dp.toPx()))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) { Mark(seat, 12.dp); Say(name, called, color = if (quiet) c.text2 else c.text, lines = 1) }
        if (!compact) Whole(state, Type.meta, color = c.text3)
    }
}

// ---- lamp, giving up, and what just happened

@Composable
internal fun Controls(
    ask: Int, busy: Boolean, onAsk: (Int) -> Unit, lamp: () -> Unit, stop: () -> Unit,
    lampSays: String = "The lamp shows one letter in its place. It costs one guess.", stopSays: String = "Give up and see the word? Your rows stay as they are.", stopName: String = "Give up",
) {
    val c = Ui.c
    Column(
        Modifier.fillMaxWidth().clip(Shape.m).background(c.surface).border(1.dp, c.line, Shape.m).padding(horizontal = 14.dp, vertical = 10.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        Arrangement.spacedBy(6.dp),
    ) {
        Say(if (ask == 1) lampSays else stopSays, Type.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (ask == 1) Button("Light the lamp", small = true, enabled = !busy, onClick = lamp) else Button(stopName, kind = Btn.DANGER, small = true, enabled = !busy, onClick = stop)
            Button(if (ask == 1) "Not now" else "Keep going", kind = Btn.TEXT, small = true) { onAsk(0) }
        }
    }
}

// ---- the keyboard

private val keyRows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")

/** The newest of what the keys and buttons do. */
internal class Hand {
    var letter: (Char) -> Unit = {}
    var enter: () -> Unit = {}
    var back: () -> Unit = {}
    var lamp: () -> Unit = {}
    var stop: () -> Unit = {}
    var skip: () -> Unit = {}
}

/** The share of a found word's scene after which its card comes. */
private const val CARD = 0.62f

/** Where a reveal stands, in ms: its row, then the scene of a found word. */
private fun revealMs(row: Float, glory: Float, found: Boolean) = if (row < TURNED || !found) row else TURNED + glory * Shed.WORD

@Composable
internal fun Keys(states: Map<Char, Char>, height: Dp, enabled: Boolean, ready: Boolean, letter: (Char) -> Unit, enter: () -> Unit, back: () -> Unit, dyes: Map<Char, Dye> = emptyMap(), size: Int = FIVE, /** Colour says what a letter is, not who found it. */ full: Boolean = false) {
    val d = LocalDensity.current
    val px = with(d) { (19f * min(d.fontScale, 1.3f)).dp.toSp() }
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
        keyRows.forEachIndexed { k, row ->
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(5.dp)) {
                if (k == 1) Spacer(Modifier.weight(0.5f))
                if (k == 2) KeyCap(Modifier.weight(1.5f), height, "Send the guess", if (ready) "ready" else "needs ${when (size) { 4 -> "four"; 6 -> "six"; else -> "five" }} letters", enabled, if (ready) 'k' else 'e', null, px, press = enter)
                row.forEach { ch -> KeyCap(Modifier.weight(1f), height, "${ch.uppercaseChar()}", states[ch]?.let { markWords(it) } ?: "", enabled, states[ch] ?: ' ', ch, px, dyes[ch], full) { letter(ch) } }
                if (k == 2) KeyCap(Modifier.weight(1.5f), height, "Delete the last letter", "", enabled, 'b', null, px, press = back)
                if (k == 1) Spacer(Modifier.weight(0.5f))
            }
        }
    }
}

/** [kind]: a mark, ' ' for a letter not yet used, 'e' Enter, 'k' Enter when five letters wait, 'b' Backspace. [dye]: where colour says who found the letter. */
@Composable
private fun RowScope.KeyCap(modifier: Modifier, height: Dp, label: String, state: String, enabled: Boolean, kind: Char, ch: Char?, size: TextUnit, dye: Dye? = null, full: Boolean = false, press: () -> Unit) {
    val c = Ui.c
    val h = hues()
    val (bg, fg) = when (kind) {
        'g' -> (dye?.solid ?: h.right) to (dye?.onSolid ?: h.onRight)
        'y' -> if (full && dye != null) dye.solid to dye.onSolid else (dye?.tint ?: h.near) to (if (dye != null) c.text else h.onNear)
        '-' -> (dye?.solid ?: Color.Transparent) to (dye?.onSolid ?: c.text3)
        'k' -> c.ink to c.onInk
        else -> Color.Transparent to c.text
    }
    // What was found, and the guess that is ready, are keys with travel and weight: they stand on a darker lip, and under the finger the face goes down onto it.
    // Everything else is only its letter on the ground, so that the finds are what is seen; a place to touch shows itself under the finger.
    val fingers = remember { mutableIntStateOf(0) }
    val down = fingers.intValue > 0
    val plain = bg == Color.Transparent
    val lip = if (plain) Color.Transparent else Color.Black.copy(alpha = 0.28f)
    Box(modifier.height(height).drawBehind { drawRoundRect(lip, Offset(0f, 3.dp.toPx()), Size(this.size.width, this.size.height - 3.dp.toPx()), CornerRadius(6.dp.toPx())) }) {
    Box(
        Modifier.fillMaxWidth().height(height - 3.dp).graphicsLayer { translationY = if (down && enabled) 2.5f.dp.toPx() else 0f }.clip(Shape.xs).background(if (plain && down && enabled) c.surface3 else bg)
            .then(if (kind == 'y' && dye != null) Modifier.border(1.6.dp, dye.solid, Shape.xs) else Modifier)
            .onLand(enabled, fingers, press) // the letter counts when the finger lands, never lost to an update before it lifts
            .clearAndSetSemantics { contentDescription = label; if (state.isNotEmpty()) stateDescription = state; role = Role.Button; if (!enabled) disabled(); onClick { press(); true } }
            .drawBehind {
                val k = this.size.minDimension
                when (kind) {
                    'g' -> drawCircle(fg, 2.2.dp.toPx(), Offset(this.size.width - 6.dp.toPx(), 6.dp.toPx()))
                    'y' -> drawCircle(fg, 2.4.dp.toPx(), Offset(this.size.width - 6.dp.toPx(), 6.dp.toPx()), style = Stroke(1.dp.toPx()))
                    'e', 'k' -> {
                        val cx = this.size.width / 2; val cy = this.size.height / 2; val s = k * 0.2f
                        val p = Path().apply { moveTo(cx + s, cy - s * 0.9f); lineTo(cx + s, cy + s * 0.2f); lineTo(cx - s, cy + s * 0.2f) }
                        drawPath(p, fg, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                        drawPath(Path().apply { moveTo(cx - s * 0.45f, cy - s * 0.35f); lineTo(cx - s, cy + s * 0.2f); lineTo(cx - s * 0.45f, cy + s * 0.75f) }, fg, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
                    }
                    'b' -> {
                        val cx = this.size.width / 2; val cy = this.size.height / 2; val s = k * 0.2f
                        val p = Path().apply { moveTo(cx - s * 1.3f, cy); lineTo(cx - s * 0.5f, cy - s * 0.8f); lineTo(cx + s * 1.2f, cy - s * 0.8f); lineTo(cx + s * 1.2f, cy + s * 0.8f); lineTo(cx - s * 0.5f, cy + s * 0.8f); close() }
                        drawPath(p, fg, style = Stroke(1.8.dp.toPx(), join = androidx.compose.ui.graphics.StrokeJoin.Round))
                        drawLine(fg, Offset(cx - s * 0.05f, cy - s * 0.35f), Offset(cx + s * 0.65f, cy + s * 0.35f), 1.8.dp.toPx(), StrokeCap.Round)
                        drawLine(fg, Offset(cx + s * 0.65f, cy - s * 0.35f), Offset(cx - s * 0.05f, cy + s * 0.35f), 1.8.dp.toPx(), StrokeCap.Round)
                    }
                }
            },
        Alignment.Center,
    ) {
        if (ch != null) Say(ch.uppercase(), Type.label.copy(fontSize = size, lineHeight = TextUnit.Unspecified), color = fg, lines = 1)
        if (down && enabled) Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.08f)))
    }
    }
}

// ---- the end of my game

@Composable
private fun Ending(found: Boolean, used: Int, par: Int, gaveUp: Boolean, answer: String, over: Boolean, tie: () -> Float) {
    val c = Ui.c
    val wait: String? = null
    val still = Ui.still
    val rise = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(Unit) { rise.animateTo(1f, app.relay.ui.Motion.tie(still)) }
    Box(Modifier.graphicsLayer { translationY = (1f - rise.value) * 60.dp.toPx(); alpha = rise.value.coerceIn(0f, 1f) }) { EndingCard(found, used, par, gaveUp, answer, tie, wait) }
}

@Composable
private fun EndingCard(found: Boolean, used: Int, par: Int, gaveUp: Boolean, answer: String, tie: () -> Float, wait: String?) {
    val c = Ui.c
    if (found) {
        val dye = c.dyes[5] // the game's own colour
        Column(
            Modifier.fillMaxWidth().clip(Shape.l).cloth(dye.cloth).padding(vertical = 18.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally,
        ) {
            val on = dye.onCloth
            Canvas(Modifier.fillMaxWidth().height(58.dp)) {
                val s = size.height / 7.6f
                val k = Knot.running(size.width / 2, size.height / 2 - s * 0.4f, s, 5.dp.toPx(), 0f, size.width)
                k.upTo(tie()).forEach { cord(it, on, 5.dp.toPx()) }
            }
            Say(answer.uppercase(), Type.display.copy(letterSpacing = 0.22.em), color = on, lines = 1)
            Say(if (used <= par) "Found in $used" else "Found late, in $used", Type.title, color = on)
            Say(
                (if (used <= par) "Within $par rows: a win." else "Rows ${par + 1} and up are extra time: neither won nor lost.") + (wait?.let { " $it" } ?: ""),
                Type.bodySmall, Modifier.padding(horizontal = 20.dp), on, align = TextAlign.Center,
            )
        }
    } else {
        Column(
            Modifier.fillMaxWidth().clip(Shape.l).background(c.surface).border(1.dp, c.line, Shape.l).padding(18.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally,
        ) {
            Say(if (gaveUp) "You stopped here" else "The word hid well", Type.title)
            Say(if (gaveUp) "The word was" else "All rows woven. It was", Type.bodySmall, color = c.text2)
            if (answer.length == FIVE) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.semantics { contentDescription = answer.uppercase() }) {
                answer.forEach { ch ->
                    Box(Modifier.size(44.dp).clip(Shape.xs).background(c.bg).border(1.6.dp, c.text, Shape.xs), Alignment.Center) { Say(ch.uppercase(), Type.title, color = c.text) }
                }
            }
            Say("A good word for another round." + (wait?.let { " $it" } ?: ""), Type.bodySmall, color = c.text2, align = TextAlign.Center)
        }
    }
}

// ---- the emblem: two rows of a guess and a found row, tied off

/** The rows of a small Hushword. In its scene ([p] from 0 to 1) the cells go blank and turn over one after the other, and the thread is drawn under them. */
internal fun DrawScope.hushwordEmblem(color: Color, p: Float = 1f) {
    val w = size.minDimension
    val o = Offset((size.width - w) / 2, (size.height - w) / 2)
    val s = w * 0.14f
    val g = w * 0.03f
    val x0 = o.x + (w - (FIVE * s + 4 * g)) / 2
    val rows = listOf("-y--g", "gy-g-", "ggggg")
    val r = CornerRadius(s * 0.22f)
    rows.forEachIndexed { k, marks ->
        val y = o.y + w * (0.16f + k * 0.2f)
        marks.forEachIndexed { i, m ->
            val tl = Offset(x0 + i * (s + g), y)
            val f = if (p >= 1f) 1f else part(p, 0.12f + 0.045f * (k * FIVE + i), 0.26f + 0.045f * (k * FIVE + i))
            val before = if (p >= 1f) 0f else 1f - part(p, 0f, 0.1f)
            val color = if (f >= 0.5f) color else color.copy(alpha = before)
            if (f < 0.5f) scale(1f, 1f - 2 * f, tl + Offset(s / 2, s / 2)) { drawRoundRect(color.copy(alpha = 0.4f * (1 - before)), tl, Size(s, s), r, style = Stroke(w * 0.02f)) }
            if (f >= 0.5f || before > 0f) scale(1f, if (f >= 0.5f) 2 * f - 1 else 1f, tl + Offset(s / 2, s / 2)) { when (m) {
                'g' -> drawRoundRect(color, tl, Size(s, s), r)
                'y' -> { drawRoundRect(color, tl, Size(s, s), r, style = Stroke(w * 0.022f)); drawPath(Path().apply { moveTo(tl.x, tl.y); lineTo(tl.x, tl.y + s); lineTo(tl.x + s, tl.y + s); close() }, color) }
                else -> drawRoundRect(color.copy(alpha = color.alpha * 0.4f), tl, Size(s, s), r, style = Stroke(w * 0.02f))
            } }
        }
    }
    val y = o.y + w * 0.84f
    val from = x0 - w * 0.04f; val to = from + (FIVE * s + 4 * g + w * 0.08f) * if (p >= 1f) 1f else part(p, 0.86f, 0.99f)
    if (to > from) drawLine(color, Offset(from, y), Offset(to, y), w * 0.03f, StrokeCap.Round)
    drawCircle(color, w * 0.045f, Offset(from, y))
    if (to > from) drawCircle(color, w * 0.045f, Offset(to, y))
}

/** Waiting for the others: one knot for each, open until they finish; the newest closes before the eyes. */
@Composable
private fun Waiting(total: Int, waiting: Int) {
    val c = Ui.c
    val still = Ui.still
    val done = (total - waiting).coerceIn(0, total)
    val close = remember { Animatable(1f) }
    var seen by remember { mutableIntStateOf(done) }
    LaunchedEffect(done) { if (done > seen && !still) { close.snapTo(0f); close.animateTo(1f, tween(480)) }; seen = done }
    Canvas(Modifier.fillMaxWidth().height(22.dp).semantics { contentDescription = "$done of $total others have finished" }) {
        val gap = minOf(36.dp.toPx(), size.width / (total + 1))
        val x0 = size.width / 2 - gap * (total - 1) / 2
        val y = size.height / 2
        drawLine(c.lineStrong, Offset(x0 - gap * 0.6f, y), Offset(x0 + gap * (total - 1) + gap * 0.6f, y), 1.5f.dp.toPx(), StrokeCap.Round)
        for (i in 0 until total) {
            val at = Offset(x0 + gap * i, y)
            val shut = i < done
            val k = if (shut && i == done - 1) close.value else if (shut) 1f else 0f
            drawCircle(c.bg, 7.dp.toPx(), at)
            if (k > 0f) drawCircle(c.text, 5.dp.toPx() * settle(k), at)
            if (k < 1f) drawCircle(c.text2, 5.dp.toPx(), at, style = Stroke(1.6f.dp.toPx()))
        }
    }
}
