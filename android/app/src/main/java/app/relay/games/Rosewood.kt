package app.relay.games

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.relay.R
import app.relay.ui.Btn
import app.relay.ui.Button
import app.relay.ui.IconBtn
import app.relay.ui.Say
import app.relay.ui.Shape
import app.relay.ui.Tap
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.haptics
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.put
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import app.relay.core.Room as Table

// Rosewood: an evening lamp over a polished board, seen from straight above. Coins are turned buttons, the striker is a large
// disc in the seat's colour, and a thread throws it like a sling: slide it along the line, pull back, let go. My side is
// always at the bottom. What is drawn is the act the reel is playing (RosewoodPlan.kt); this file is the table and the hand.

/** What the hand is doing with the striker. */
private enum class Hold { REST, SLIDE, PULL, GONE }

/** My hand on the striker. Read while drawing only; [hold] and [step] change rarely and the words of the table follow them. */
@Stable
internal class RoseHand(at: Int) {
    var place by mutableFloatStateOf(at.toFloat())
    /** Where it aims, as I see it: to the right and ahead, one unit long. */
    var right by mutableFloatStateOf(0f)
    var ahead by mutableFloatStateOf(1f)
    /** 0 to 1. */
    var strength by mutableFloatStateOf(0f)
    /** How far the finger has pulled, in the board's units, as I see it. */
    var pullX by mutableFloatStateOf(0f)
    var pullY by mutableFloatStateOf(0f)
}

private val REACH_F = LINE_REACH.toFloat()
private val BASE_F = BASE.toFloat()

/** Where on this side's line the striker touches no coin, as the service reckons it: it tells only the one whose turn it is. */
internal fun freeOn(side: Int, xy: IntArray, on: BooleanArray): List<Int> {
    val touch = (COIN + DISC).toLong()
    val shut = ArrayList<IntArray>()
    for (i in 0 until ROSE_COINS) {
        if (!on[i]) continue
        val x = xy[2 * i].toFloat(); val y = xy[2 * i + 1].toFloat()
        val up = aheadOf(side, x, y).toLong() + BASE
        val room = touch * touch - up * up
        if (room <= 0) continue
        var h = floor(sqrt(room.toDouble())).toInt()
        while (h.toLong() * h >= room) h--
        val right = rightOf(side, x, y).toInt()
        shut += intArrayOf(right - h, right + h)
    }
    shut.sortBy { it[0] }
    val out = ArrayList<Int>()
    var from = -LINE_REACH
    for ((a, b) in shut) {
        if (a > LINE_REACH) break
        if (a - 1 >= from) { out += from; out += a - 1 }
        if (b + 1 > from) from = b + 1
    }
    if (from <= LINE_REACH) { out += from; out += LINE_REACH }
    return out.ifEmpty { listOf(-LINE_REACH, LINE_REACH) }
}

/** The nearest place to [want] where the striker touches no coin; [free] is the service's list of stretches. */
internal fun nearestFree(free: List<Int>, want: Float): Float {
    var best = want.coerceIn(-REACH_F, REACH_F)
    var far = Float.MAX_VALUE
    for (i in 0 until free.size / 2) {
        val p = want.coerceIn(free[2 * i].toFloat(), maxOf(free[2 * i], free[2 * i + 1]).toFloat())
        if (abs(p - want) < far) { far = abs(p - want); best = p }
    }
    return best
}

/** The action for a shot: whole numbers, the longer of the two as long as it may be, never wider than the arrows. */
internal fun shootAction(place: Float, right: Float, ahead: Float, power: Int, powder: Boolean): JsonObject {
    val most = maxOf(ahead, abs(right) / WIDEST, 1e-6f)
    val dy = floor(ahead / most * LONGEST).toInt().coerceIn(1, LONGEST)
    val dx = (right / most * LONGEST).roundToInt().coerceIn(-WIDEST * dy, WIDEST * dy)
    return action("shoot") { put("place", place.roundToInt()); put("dx", dx); put("dy", dy); put("power", power.coerceIn(1, 100)); if (powder) put("powder", true) }
}

/** The live aim in one small number: 64 places, 64 directions, 8 strengths. */
internal fun flickCode(place: Float, right: Float, ahead: Float, strength: Float): Int {
    val p = ((place + REACH_F) / (2 * REACH_F) * 63).roundToInt().coerceIn(0, 63)
    val a = ((atan2(right, ahead.coerceAtLeast(1e-6f)) / WIDE + 1f) / 2 * 63).roundToInt().coerceIn(0, 63)
    return p * 512 + a * 8 + (strength * 7).roundToInt().coerceIn(0, 7)
}
/** Half of the angle between the arrows. */
private val WIDE = atan2(WIDEST.toFloat(), 1f)
internal fun flickPlace(code: Int) = (code / 512) / 63f * 2 * REACH_F - REACH_F
internal fun flickAngle(code: Int) = ((code / 8 % 64) / 63f * 2 - 1f) * WIDE
internal fun flickStrength(code: Int) = code % 8 / 7f

/** Where a straight shot goes: up to the first coin or, after one cushion, the next. In units, as the shooter sees it (ahead is up). */
internal class RoseWay {
    /** Corners of the way: start, perhaps a cushion, the end. x to the right, y ahead. */
    val at = FloatArray(6)
    var points = 0
    /** The coin it meets, or -1; the last point is then the place of the striker as they touch. */
    var hit = -1
    /** Where that coin is sent, one unit long, and how far it can go before a cushion or a pocket. */
    var goX = 0f; var goY = 0f; var go = 0f

    fun look(side: Int, table: RoseTable, place: Float, right: Float, ahead: Float) {
        var x = place; var y = -BASE_F
        var dx = right; var dy = ahead
        hit = -1; points = 0
        put(x, y)
        val lim = (HALF - DISC).toFloat()
        repeat(2) {
            // The nearest coin on this stretch, and the cushion.
            var best = Float.MAX_VALUE
            var which = -1
            for (i in 0 until ROSE_COINS) if (table.on[i]) {
                val cx = rightOf(side, table.xy[2 * i].toFloat(), table.xy[2 * i + 1].toFloat()) - x
                val cy = aheadOf(side, table.xy[2 * i].toFloat(), table.xy[2 * i + 1].toFloat()) - y
                val along = cx * dx + cy * dy
                if (along <= 0f) continue
                val off = cx * cx + cy * cy - along * along
                val reach = (COIN + DISC).toFloat()
                if (off >= reach * reach) continue
                val d = along - sqrt(reach * reach - off)
                if (d < best && d > -400f) { best = d; which = i }
            }
            val wx = if (dx > 0) (lim - x) / dx else if (dx < 0) (-lim - x) / dx else Float.MAX_VALUE
            val wy = if (dy > 0) (lim - y) / dy else if (dy < 0) (-lim - y) / dy else Float.MAX_VALUE
            val wall = minOf(wx, wy).coerceAtLeast(0f)
            if (which >= 0 && best <= wall) {
                val d = maxOf(0f, best)
                x += dx * d; y += dy * d; put(x, y); hit = which
                val cx = rightOf(side, table.xy[2 * which].toFloat(), table.xy[2 * which + 1].toFloat())
                val cy = aheadOf(side, table.xy[2 * which].toFloat(), table.xy[2 * which + 1].toFloat())
                val l = sqrt((cx - x) * (cx - x) + (cy - y) * (cy - y)).coerceAtLeast(1f)
                goX = (cx - x) / l; goY = (cy - y) / l
                val room = (HALF - COIN).toFloat()
                val gx = if (goX > 0) (room - cx) / goX else if (goX < 0) (-room - cx) / goX else Float.MAX_VALUE
                val gy = if (goY > 0) (room - cy) / goY else if (goY < 0) (-room - cy) / goY else Float.MAX_VALUE
                go = minOf(gx, gy).coerceIn(0f, 2 * WHOLE)
                return
            }
            x += dx * wall; y += dy * wall; put(x, y)
            if (wx < wy) dx = -dx else dy = -dy
        }
    }
    private fun put(x: Float, y: Float) { if (points < 3) { at[2 * points] = x; at[2 * points + 1] = y; points++ } }
}

/** Words for where a coin lies, as I see it. */
internal fun roseWhere(side: Int, x: Int, y: Int): String {
    val r = rightOf(side, x.toFloat(), y.toFloat()); val a = aheadOf(side, x.toFloat(), y.toFloat())
    val h = HOLE.toFloat()
    val corner = sqrt((abs(r) - h) * (abs(r) - h) + (abs(a) - h) * (abs(a) - h)) < 9000f
    val up = if (a > 12_000f) "upper" else if (a < -12_000f) "lower" else ""
    val beside = if (r > 12_000f) "right" else if (r < -12_000f) "left" else ""
    return when {
        corner -> "by the $up $beside pocket"
        up.isEmpty() && beside.isEmpty() -> "near the middle"
        up.isEmpty() -> "on the $beside"
        beside.isEmpty() -> if (up == "upper") "at the top" else "at the bottom"
        else -> "$up $beside"
    }
}

internal fun roseCoin(i: Int) = if (i == 0) "the queen" else if (i < 10) "a pale coin" else "a dark coin"

/** The coins the striker can reach in a straight line from where it stands, from the left to the right, mine first. */
internal fun roseReach(side: Int, seat: Int, table: RoseTable, place: Float): List<Int> {
    val way = RoseWay()
    fun mine(i: Int) = table.seats > 2 || i in (if (seat == 0) 1..9 else 10..18)
    return (0 until ROSE_COINS).filter { table.on[it] }.mapNotNull { i ->
        val x = rightOf(side, table.xy[2 * i].toFloat(), table.xy[2 * i + 1].toFloat()) - place
        val y = aheadOf(side, table.xy[2 * i].toFloat(), table.xy[2 * i + 1].toFloat()) + BASE_F
        val l = sqrt(x * x + y * y)
        if (y <= 0f || abs(x) > WIDEST * y * 0.999f || l < 1f) return@mapNotNull null
        way.look(side, table, place, x / l, y / l)
        if (way.hit == i && way.points == 2) i to x / l else null
    }.sortedWith(compareBy({ if (mine(it.first) && it.first != 0) 0 else if (it.first == 0) 1 else 2 }, { it.second })).map { it.first }
}

private val strengths = listOf("Soft" to 24, "Firm" to 52, "Hard" to 88)

@Composable
fun Rosewood(t: Table, names: List<String>, busy: Boolean, send: (JsonObject) -> Unit, header: @Composable () -> Unit, hints: Boolean = false) {
    val newest = t.game ?: return
    val reel = reelFor(t)
    val act = reel.act
    val game = act.game ?: newest
    val me = t.you
    val plan = remember(act.id, act.rev) { RosePlan.of(act) }
    val table = plan.after
    val seats = table.seats
    val side = if (me >= 0) sideOf(me, seats) else 0
    val live = reel.current && !reel.playing
    val turn = game.int("turn")
    val over = game.str("phase") == "over"
    val framed = LocalEnding.current != null // the finished board stays in the page as a photograph: it is not left in the dark
    val twist = newest.flag("twist")
    // While a shot runs, the seats still show what was before it: the score is news only when the coins hang in their nets.
    val told = (if (reel.playing) reel.before?.game else null) ?: game
    val players = told.objs("players")
    val legal = if (live) newest.objs("legal").firstOrNull { it.str("type") == "shoot" } else null
    val mineNow = legal != null
    val ready = mineNow && !busy
    val free = legal?.ints("free")?.takeIf { it.size >= 2 && it.size % 2 == 0 } ?: listOf(-LINE_REACH, LINE_REACH)
    val events = act.events.orEmpty()
    val still = Ui.still
    val tap = haptics()
    val scope = rememberCoroutineScope()
    val c = Ui.c
    val dyes = listOf(seatColor(0), seatColor(1), seatColor(2), seatColor(3))
    val rose = c.dyes[7].solid
    val ink = remember(c) { RoseInk(c.dark, dyes, rose) }

    /** With large text the one line of the table is too short for a sentence: it stands in the wide row of the controls then, and the line says whose turn it is. */
    val large = LocalDensity.current.fontScale > 1.25f
    val roomy = remember { mutableStateOf(false) }

    // Where the striker stood last on my line is kept over turns and over a phone that was turned.
    var kept by rememberSaveable(t.id) { mutableIntStateOf(0) }
    val hand = remember(t.id) { RoseHand(kept) }
    var hold by remember(t.rev) { mutableStateOf(Hold.REST) }
    var dusted by remember(t.rev) { mutableStateOf(false) }
    /** "Aim at": the coin it aims at, or -1 while the hand aims. */
    var target by remember(t.rev) { mutableIntStateOf(-1) }
    /** How hard my last shot was, in percent; the bar shows it, so that it can be found again. */
    var lastForce by rememberSaveable(t.id) { mutableIntStateOf(0) }
    LaunchedEffect(mineNow, t.rev) { if (mineNow) { hand.place = nearestFree(free, hand.place); hand.strength = 0f } }
    // Let go, but the service did not take it (or there is no connection any more): the striker is back on the line.
    LaunchedEffect(hold, busy) { if (hold == Hold.GONE && !busy) { delay(700); hold = Hold.REST; hand.strength = 0f } }

    fun shoot(right: Float, ahead: Float, power: Int) {
        if (!ready || hold == Hold.GONE) return
        kept = hand.place.roundToInt()
        hand.right = right; hand.ahead = ahead; hand.strength = power / 100f
        hold = Hold.GONE; target = -1; lastForce = power
        tap.play(Tap.SEND)
        send(shootAction(hand.place, right, ahead, power, dusted && legal?.flag("powder") == true))
    }
    fun aimAt(i: Int): Boolean {
        val x = rightOf(side, table.xy[2 * i].toFloat(), table.xy[2 * i + 1].toFloat()) - hand.place
        val y = aheadOf(side, table.xy[2 * i].toFloat(), table.xy[2 * i + 1].toFloat()) + BASE_F
        val l = sqrt(x * x + y * y)
        if (!table.on[i] || y <= 0f || l < 1f) return false
        hand.right = x / l; hand.ahead = y / l; hand.strength = 0f; target = i
        return true
    }
    fun moveTo(want: Float) {
        hand.place = nearestFree(free, want); kept = hand.place.roundToInt()
        if (target >= 0) (roseReach(side, me, table, hand.place).let { r -> if (target in r) target else r.firstOrNull() })?.let { aimAt(it) } ?: run { target = -1 }
    }
    val placeNow by remember(hand) { derivedStateOf { hand.place.roundToInt() } }
    val standing = hold != Hold.SLIDE && hold != Hold.PULL
    val reachable = remember(t.rev, act.rev, mineNow, standing, if (standing) placeNow else 0) { if (mineNow && standing) roseReach(side, me, table, hand.place) else emptyList() }

    // ---- the words of the table

    fun coins(n: Int) = if (n == 1) "a coin" else "$n coins"
    val doer = events.firstOrNull { it.type == "shot" }?.seat ?: -1
    val who = nameAt(names, doer)
    val my = doer == me && me >= 0
    val pocketed = events.filter { it.type == "pocket" }
    val said = if (reel.playing && !plan.quiet) (if (my) "The striker is on its way." else "$who ${if (plan.powder) "powders the board and shoots" else "shoots"}.") else buildList {
        events.firstOrNull { it.type == "time_up" }?.let { add(if (it.seat == me) "Your time ran out." else "${nameAt(names, it.seat)}'s time ran out.") }
        val back = events.filter { it.type == "back" }.map { it.d.str("why") }
        val foul = events.any { it.type == "foul" }
        val own = pocketed.count { it.d.int("coin") != 0 && it.d.int("to") == doer }
        val others = pocketed.count { it.d.int("coin") != 0 && it.d.int("to") != doer }
        val queen = pocketed.any { it.d.int("coin") == 0 }
        val has = if (my) "You" else who
        if (foul) add("The striker fell in" + when { events.any { it.type == "owes" } -> ": ${if (my) "you owe" else "$who owes"} a coin." ; "fine" in back -> ". One coin goes back." else -> "." })
        else if (events.any { it.type == "covered" }) add(if (my) "You covered the queen: thirty points." else "$who covered the queen: thirty points.")
        else if (queen) add(if (my) "Cover the queen: pocket a coin of yours." else "$who must cover the queen now.")
        else if ("last" in back) add("First the queen: the last coin goes back.")
        else if ("queen" in back) add("The queen was not covered and goes back.")
        else if (own > 0) add("$has pocketed ${coins(own)}.")
        else if (others > 0) add("$has pocketed ${coins(others)} for ${within(nameAt(names, pocketed.first { it.d.int("to") != doer }.d.int("to")))}.")
        else if (events.any { it.type == "miss" } && !my) add("$who touched nothing.")
        events.firstOrNull { it.type == "run" }?.let { add("${runWords(it.d.int("count", 2), null).dropLast(1)}.") }
        if ("debt" in back) add("The coin that was owed goes back.")
        events.lastOrNull { it.type == "forfeit" }?.let { add("${nameAt(names, it.seat)} left the game.") }
        if (events.any { it.type == "quiet" }) add("The shots are used up: the points decide.")
    }.joinToString(" ")
    val shownTurn = if (reel.playing && doer >= 0) doer else turn
    val left = game.int("left", 99)
    val cover = game.int("cover")
    val theirs = !over && turn >= 0 && turn != me
    val words = when {
        hold == Hold.GONE -> "The striker is on its way."
        hold == Hold.PULL -> "Let go to shoot, or go back to stop."
        hold == Hold.SLIDE -> "Slide the striker along the line."
        target >= 0 -> if (large) "How hard?" else "${roseCoin(target).replaceFirstChar { it.uppercase() }} ${roseWhere(side, table.xy[2 * target], table.xy[2 * target + 1])}. How hard?"
        over -> said
        mineNow && dusted -> "Powder: this shot runs much further."
        said.isNotEmpty() && !(mineNow && events.any { it.type == "miss" }) -> said + if (live && left in 1..6) " ${shotsLeft(left)}" else ""
        left in 1..6 -> shotsLeft(left)
        mineNow && cover == me -> "Cover the queen: pocket a coin of yours."
        mineNow -> START
        theirs -> "${nameAt(names, turn)} ${if (nameAt(names, turn) == "You") "are" else "is"} choosing a shot."
        else -> ""
    }
    val headline = when {
        target >= 0 -> "How hard?"
        over && !reel.playing -> "The game is over"
        mineNow -> if (cover == me) "Cover the queen" else "Your turn"
        shownTurn >= 0 -> turnWords(names, shownTurn)
        else -> "Waiting"
    }
    val spoken = buildString {
        append("The board of Rosewood, my side at the bottom. ")
        if (seats == 2 && me in 0..1) append("${if (me == 0) "Pale" else "Dark"} coins are yours. ")
        if (target >= 0) append("You aim at ${roseCoin(target)} ${roseWhere(side, table.xy[2 * target], table.xy[2 * target + 1])}. ")
        for (i in 0 until ROSE_COINS) if (table.on[i]) append("${roseCoin(i).replaceFirstChar { it.uppercase() }} ${roseWhere(side, table.xy[2 * i], table.xy[2 * i + 1])}. ")
        if (!table.on[0]) append(if (table.covered) "The queen is covered by ${within(nameAt(names, table.net[0]))}." else if (table.net[0] >= 0) "The queen waits to be covered by ${within(nameAt(names, table.net[0]))}." else "")
    }
    val actions = if (!ready) emptyList() else reachable.map { i ->
        CustomAccessibilityAction("Shoot at ${roseCoin(i)} ${roseWhere(side, table.xy[2 * i], table.xy[2 * i + 1])}, firm") { if (aimAt(i)) shoot(hand.right, hand.ahead, strengths[1].second); true }
    }

    // The opening: when the cloth is gone the coins roll out of the corners and lie down as the rose of the middle.
    val fresh = !LocalCameBack.current && events.isEmpty() && !over && table.lying == ROSE_COINS && game.int("left", 0) == 20 * seats
    val begun = rememberSaveable(t.id) { mutableStateOf(!fresh || still) }
    val roll = remember(t.id) { Animatable(if (begun.value) 1f else 0f) }
    LaunchedEffect(t.id) {
        if (roll.value >= 1f) return@LaunchedEffect
        // Under the cloth of a common opening they set out a little before it parts, and lie there soon after it.
        val count = t.starts - app.relay.core.mono()
        delay(if (count > 0) (count - 550).coerceIn(0L, 10_000L) else 1100L)
        begun.value = true
        roll.animateTo(1f, tween(1250, easing = LinearEasing))
    }
    LaunchedEffect(fresh) { if (!fresh) { begun.value = true; roll.snapTo(1f) } }

    // ---- the hand on the board

    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerSize
    val rev by rememberUpdatedState(t.rev)
    var above by remember { mutableIntStateOf(0) } // the free room over the board, in its own place on the stage
    val under = remember { floatArrayOf(0f) } // how much room there is under the board, down to the edge of the window
    // Asked for only when a finger lands: the one that was there when the last finger left still knows the table from before that shot, and would take no other.
    val gesture = rememberUpdatedState<suspend AwaitPointerEventScope.(PointerInputChange) -> Unit>(gesture@{ down ->
        if (!live) { reel.skip(); return@gesture }
        if (!ready || hold == Hold.GONE) return@gesture
        if (roll.value < 1f) { scope.launch { roll.snapTo(1f) }; return@gesture }
        val k = size.width / (2 * WHOLE)
        val mid = size.width / 2f
        val slop = with(density) { 7.dp.toPx() }
        val at = down.position
        val lineY = mid + BASE_F * k
        val far = at.x - (mid + hand.place * k)
        val near = maxOf(with(density) { 26.dp.toPx() }, S_UNITS * k * 1.5f)
        if (at.y < lineY - near) { // up on the board: a touched coin is aimed at
            while (true) { val e = awaitPointerEvent(); val ch = e.changes.firstOrNull { it.id == down.id } ?: return@gesture; if (ch.isConsumed) return@gesture; if (!ch.pressed) { if ((ch.position - at).getDistance() > 3 * slop) return@gesture; break } }
            val px = (at.x - mid) / k; val py = -(at.y - mid) / k
            var best = -1; var d = with(density) { 24.dp.toPx() } / k
            for (i in reachable) { val x = rightOf(side, table.xy[2 * i].toFloat(), table.xy[2 * i + 1].toFloat()) - px; val y = aheadOf(side, table.xy[2 * i].toFloat(), table.xy[2 * i + 1].toFloat()) - py; val l = sqrt(x * x + y * y); if (l < d) { d = l; best = i } }
            if (best >= 0 && aimAt(best)) tap.play(Tap.PICK) else target = -1
            return@gesture
        }
        var from = at
        // A finger that lands beside the striker takes it along; one that lands further off calls it.
        val grab = if (abs(far) > near) 0f else -far
        var mode = Hold.REST
        // Pulled as far as this, the shot is as hard as it can be: there must be room for it under the line.
        val room = (size.height - lineY + under[0] - with(density) { 10.dp.toPx() }).coerceIn(with(density) { 60.dp.toPx() }, with(density) { 128.dp.toPx() })
        val dead = with(density) { 14.dp.toPx() }
        var notch = 0
        fun off() { hold = Hold.REST; hand.strength = 0f; hand.pullX = 0f; hand.pullY = 0f }
        while (true) {
            val e = awaitPointerEvent()
            val ch = e.changes.firstOrNull { it.id == down.id } ?: break
            if (ch.isConsumed || rev != t.rev) { off(); return@gesture } // the system took the finger away, or the table went on meanwhile: no shot
            if (!ch.pressed) break
            val dx = ch.position.x - from.x; val dy = ch.position.y - from.y
            if (mode == Hold.REST) {
                if (dy > slop && dy > abs(dx) * 0.5f) { mode = Hold.PULL; target = -1; tap.play(Tap.PICK) }
                else if (abs(dx) > slop) { mode = Hold.SLIDE; target = -1; tap.play(Tap.PICK) }
                else continue
                hold = mode
            }
            ch.consume() // the striker is in the hand: nothing around the board may take this finger away
            if (mode == Hold.SLIDE) {
                hand.place = nearestFree(free, (ch.position.x - mid + grab) / k)
                if (dy > dead * 2.2f) { from = Offset(ch.position.x, from.y + dead); mode = Hold.PULL; hold = mode; tap.play(Tap.PICK) }
            }
            if (mode == Hold.PULL) {
                val px = ch.position.x - from.x; val py = ch.position.y - from.y
                val l = sqrt(px * px + py * py)
                if (py <= 0f || l < dead) { hand.strength = 0f; hand.pullX = px / k; hand.pullY = maxOf(0f, py) / k; notch = 0 }
                else {
                    // Straight back is straight ahead; further to the side than the arrows it does not go.
                    val side1 = (-px).coerceIn(-py * WIDEST, py * WIDEST)
                    val n = sqrt(side1 * side1 + py * py)
                    hand.right = side1 / n; hand.ahead = py / n
                    hand.strength = ((l - dead) / (room - dead)).coerceIn(0f, 1f).pow(1.25f).coerceAtLeast(0.01f)
                    val shown = minOf(l, room)
                    hand.pullX = -hand.right * shown / k; hand.pullY = hand.ahead * shown / k
                    val now = (hand.strength * 4).toInt()
                    if (now != notch) { if (now > notch) tap.play(if (now == 4) Tap.THRESHOLD else Tap.PICK); notch = now }
                }
            }
        }
        val power = hand.strength
        if (mode == Hold.PULL && power > 0f) shoot(hand.right, hand.ahead, (power * 100).roundToInt())
        else {
            if (mode == Hold.REST && abs(far) > near && abs(at.y - lineY) < near) { hand.place = nearestFree(free, (at.x - mid) / k); tap.play(Tap.PICK) } // a touch on the line puts the striker there
            kept = hand.place.roundToInt()
            off()
        }
    })

    // Live: where my striker stands, where it aims and how hard, at most four times a second; theirs as a soft light.
    val tell = LocalTell.current
    val telling = live && !over && (hold == Hold.SLIDE || hold == Hold.PULL || target >= 0)
    LaunchedEffect(telling) {
        if (!telling) return@LaunchedEffect
        var last = -1; var since = 0
        while (true) {
            val v = flickCode(hand.place, hand.right, hand.ahead, hand.strength)
            if (v != last || since >= 5) { tell("flick", v); last = v; since = 0 }
            since++
            delay(260)
        }
    }
    // A striker that waits stands beside the coins on its line, also somebody else's and also before their first sign.
    val gaps = remember(act.id, act.rev) { freeOn(sideOf(turn.coerceAtLeast(0), seats), table.xy, table.on) }
    val sign = if (theirs) signOf(turn, "flick")?.value?.takeIf { it >= 0 } else null
    val theirPlace = remember(t.id) { Animatable(0f) }
    val theirAngle = remember(t.id) { Animatable(0f) }
    val theirPull = remember(t.id) { Animatable(0f) }
    val theirLight = remember(t.id) { Animatable(0f) }
    LaunchedEffect(turn, t.id) { theirPlace.snapTo(0f); theirAngle.snapTo(0f); theirPull.snapTo(0f) }
    LaunchedEffect(sign) {
        val how = tween<Float>(260, easing = LinearEasing)
        if (sign == null) { launch { theirPull.animateTo(0f, how) }; theirLight.animateTo(0f, how) }
        else if (still) { theirPlace.snapTo(flickPlace(sign)); theirAngle.snapTo(flickAngle(sign)); theirPull.snapTo(flickStrength(sign)); theirLight.snapTo(1f) }
        else { launch { theirPlace.animateTo(flickPlace(sign), how) }; launch { theirAngle.animateTo(flickAngle(sign), how) }; launch { theirPull.animateTo(flickStrength(sign), how) }; theirLight.animateTo(1f, how) }
    }

    val way = remember { RoseWay() }
    val spot = remember { Spot() }
    val wins = game.obj("result")?.let { r -> if ("winners" in r) r.ints("winners").firstOrNull() ?: -1 else r.int("winner") } ?: -1

    val winning = when {
        seats == 2 && wins >= 0 && table.net.count { it == wins } >= 9 && table.covered -> "All nine are in, and the queen is covered."
        players.count { !it.flag("out") } <= 1 -> "Nobody else is left at the board."
        else -> "The most points on the board."
    }

    // The force of the shot, for the bar beside the field: my hand, somebody else's as far as it is told, and every shot that is shown.
    val runs = game.int("run", 0)
    val ranBefore = (reel.before?.game?.int("run", 0) ?: 0).takeIf { reel.playing } ?: runs
    val forceSeat = if (reel.playing && plan.shooter >= 0) plan.shooter else turn.coerceAtLeast(0)
    fun force(): Float { val ms = reel.ms; return when {
        ms != REST -> if (plan.track == null) -1f else if (ms < plan.goAt) plan.drawn(ms).coerceAtLeast(0f) else plan.power / 100f
        hold == Hold.PULL || hold == Hold.GONE -> hand.strength
        theirs -> theirPull.value
        else -> -1f
    } }
    fun forceShine(): Float { val ms = reel.ms; return when {
        ms != REST -> if (plan.track == null) 0f else (if (plan.mine) 1f else span(ms, plan.goAt - 480, plan.goAt - 380)) * (1f - span(ms, plan.goAt + 520, plan.goAt + 820))
        hold == Hold.PULL || hold == Hold.GONE -> if (hand.strength > 0f) 1f else 0.55f
        theirs -> theirLight.value * (theirPull.value * 6f).coerceAtMost(1f)
        else -> 0f
    } }
    // The bar stands where the hand is not: decided when the striker is taken, never in the middle of a pull.
    val barLeft = remember(hold == Hold.PULL || hold == Hold.GONE, act.rev) { (if (reel.playing && plan.mine) plan.place else hand.place) > 0f }

    GameStage(
        kind = "carrom",
        light = if (!over && shownTurn >= 0) seatColor(shownTurn) else c.text2,
        opening = if (fresh) t.id else null,
        cast = players.map { it.int("seat") to nameAt(names, it.int("seat")) },
        ending = if (over && t.status == "done") finishOf("carrom", newest.obj("result"), names, me, winning) else null,
        ready = !reel.playing,
        givesWay = true,
        header = header,
        controlsHeight = 108.dp,
        slimHeight = slimControls("carrom"),
        seats = {
            SeatRow(players.map { p ->
                val seat = p.int("seat")
                val n = p.ints("coins").size
                val note = t.presence(seat).ifEmpty { if (p.flag("out")) "Left" else "" }.ifEmpty {
                    // Two people count their coins, and points only when these are about to decide; more people count points.
                    val points = "${p.int("points", 0)} points"
                    val owes = if (p.int("owes", 0) > 0) "owes ${p.int("owes")}" else null
                    val score = "${if (seat == 0) "Pale" else "Dark"} $n of 9"
                    (if (large) listOf(owes?.replaceFirstChar { it.uppercase() } ?: if (seats > 2 || told.int("left", 99) in 0..12 || told.str("phase") == "over") points else score) // room for one thing only; the rest hangs in the nets
                    else if (seats > 2) listOfNotNull(points, owes ?: (if (n == 1) "1 coin" else "$n coins").takeIf { seats == 4 })
                    else if (told.int("left", 99) in 0..12 || told.str("phase") == "over") listOfNotNull("$n of 9", points, owes)
                    else listOfNotNull(score, if (p.flag("queen")) "queen" else null, owes)).joinToString(" · ")
                }
                val worth = p.int("points", 0)
                val from = { size: Size -> val k = size.width / (2 * WHOLE); Offset(size.width / 2 + rightOf(side, plan.lastX, plan.lastY) * k, size.height / 2 - aheadOf(side, plan.lastX, plan.lastY) * k) } // out of the pocket the last coin fell into
                val living = if (seats == 2) Points(n, 9, Stuff.COIN, if (note.startsWith("$n of 9")) "$n of 9" else "${if (seat == 0) "Pale" else "Dark"} $n of 9", near = !over && n == 8, from = from)
                    else Points(worth, 0, Stuff.COIN, "$worth points", from = from)
                SeatChip(seat, nameAt(names, seat), note, seat == shownTurn && !over, living)
            }, t.seats.orEmpty().map { it.account }, reel)
        },
        status = { StatusLine(if (roomy.value) headline else words, color = if (cover == me && mineNow && hold == Hold.REST && target < 0) c.text else c.text2) },
        board = { BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { under[0] = maxOf(0f, window.height - it.positionInWindow().y - it.size.height); above = it.freeAbove() }) {
            val whole = maxWidth
            val unit = whole / (2 * WHOLE)
            val sides = remember(seats, side) { (0..3).map { rel -> (0 until seats).firstOrNull { (sideOf(it, seats) - side + 4) % 4 == rel } ?: -1 } }
            Spacer(Modifier.fillMaxSize().drawBehind { val k = size.width / (2 * WHOLE); withTransform({ translate(size.width / 2, size.height / 2); scale(k, k, Offset.Zero) }) { boardShadow(ink) } })
            // The board under its lamp: drawn once and kept as a picture, whatever moves on it.
            Spacer(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithCache {
                val k = size.width / (2 * WHOLE)
                onDrawBehind { withTransform({ translate(size.width / 2, size.height / 2); scale(k, k, Offset.Zero) }) { roseBoard(ink, sides, seats) } }
            })
            Canvas(
                Modifier.fillMaxSize().graphicsLayer {
                    if (still) return@graphicsLayer
                    val j = jolt(reel.ms, plan)
                    if (j != 0f) { val a = if (plan.side == side) -1f else 1f; val l = sqrt(plan.dx * plan.dx + plan.dy * plan.dy).coerceAtLeast(1f); translationY = a * j * 7.dp.toPx(); translationX = -a * j * 7.dp.toPx() * plan.dx / l }
                }.testTag("rosewood")
                    .semantics { contentDescription = spoken; customActions = actions }
                    // Keyed on nothing: a room update never takes the striker out of the hand; each touch reads the newest table.
                    .pointerInput(Unit) { awaitEachGesture { val down = awaitFirstDown(); gesture.value(this, down) } },
            ) {
                val k = size.width / (2 * WHOLE)
                val ms = reel.ms
                withTransform({ translate(size.width / 2, size.height / 2); scale(k, k, Offset.Zero) }) {
                    val dp = 1.dp.toPx() / k // one dp in the board's units
                    fun sx(x: Float, y: Float) = rightOf(side, x, y)
                    fun sy(x: Float, y: Float) = -aheadOf(side, x, y)
                    val rolling = roll.value
                    // One cord round the field for every coin in a row. A miss, and they come loose.
                    val holder = if (reel.playing && doer >= 0) doer else turn
                    if (holder in 0 until seats && rolling >= 1f) {
                        val dye = dyes[holder]
                        if (ms == REST) cords(runs, dye)
                        else if (plan.runAt in 0..ms && ms < plan.runAt + RUN_SHOWN) Unit // they are laid anew over the dark (runLight)
                        else if (ms < plan.restAt) cords(ranBefore, dye)
                        else if (runs > 0) cords(runs, dye)
                        else cords(ranBefore, dye, span(ms, plan.restAt, plan.restAt + 520))
                    }
                    if (ms != REST && plan.powder) powder(ms, plan, ink)
                    // The way of a coin that runs glitters behind it.
                    if (ms != REST && plan.track != null && ms > plan.goAt) glitter(ms, plan, side, ink)

                    // The hand of whoever is on turn, under the coins.
                    val mineStands = mineNow && ms == REST && rolling >= 1f
                    if (mineStands && hold != Hold.GONE) {
                        val sights = hold == Hold.PULL && hand.strength > 0f || target >= 0
                        arrows(hand.place, dp, if (hold == Hold.PULL) 0.9f else 0.45f)
                        if (sights) sight(way, side, table, hand, hints, target, dp, dyes[me.coerceIn(0, 3)])
                    }
                    if (theirs && ms == REST && theirLight.value > 0f) withTransform({ rotate(((sideOf(turn, seats) - side + 4) % 4) * 90f, Offset.Zero) }) { beam(nearestFree(gaps, theirPlace.value), theirAngle.value, theirPull.value, theirLight.value, dyes[turn.coerceIn(0, 3)]) }

                    // Coins: first those that lie, then those that are held over them.
                    for (pass in 0..1) for (i in ROSE_COINS - 1 downTo 0) {
                        plan.coin(i, ms, spot)
                        if (spot.over != (pass == 1)) continue
                        if (rolling < 1f) rollOut(i, rolling, spot, side)
                        coin(ink, i, sx(spot.x, spot.y), sy(spot.x, spot.y), spot.size, spot.dark, spot.alpha, spot.over)
                        if (i == 0) queenThread(ms, plan, sx(spot.x, spot.y), sy(spot.x, spot.y), ink)
                    }

                    // The striker: running, in somebody's hand, or waiting on the line of whoever is next.
                    if (ms != REST && plan.striker(ms, theirPlace.value, spot)) {
                        val a = plan.drawn(ms)
                        if (a >= 0f) withTransform({ rotate(((plan.side - side + 4) % 4) * 90f, Offset.Zero) }) { sling(if (plan.mine || ms >= plan.goAt) plan.place else rightOf(plan.side, spot.x, spot.y), plan.dx, plan.dy, a, ms - plan.goAt, dp, dyes[plan.shooter.coerceIn(0, 3)], ink) }
                        striker(ink, plan.shooter, sx(spot.x, spot.y), sy(spot.x, spot.y), spot.size, spot.dark, spot.alpha)
                    } else if (!over && turn >= 0 && rolling >= 1f) {
                        val hand0 = reel.pace.handAt
                        val come = if (ms == REST) 1f else if (hand0 >= 0) span(ms, hand0 + 250, hand0 + HANDOVER) else span(ms, plan.length - 180, plan.length)
                        if (come > 0f) {
                            if (turn == me) {
                                val pulled = hold == Hold.PULL && ms == REST
                                if (pulled) { glowUnder(Offset(hand.place, BASE_F), hand.strength, dyes[me.coerceIn(0, 3)]); slingInHand(hand, dp, dyes[me.coerceIn(0, 3)], ink) }
                                // Let go, and the answer is not here yet: the thread stays drawn until the shot runs.
                                else if (hold == Hold.GONE && ms == REST) sling(hand.place, hand.right, hand.ahead, hand.strength, -1, dp, dyes[me.coerceIn(0, 3)], ink)
                                striker(ink, me, nearestFree(gaps, hand.place), BASE_F, 1f + 0.25f * (1 - come), 0f, come)
                            } else {
                                val s = sideOf(turn, seats)
                                val at = nearestFree(gaps, theirPlace.value)
                                val x = boardX(s, at, -BASE_F); val y = boardY(s, at, -BASE_F)
                                striker(ink, turn, sx(x, y), sy(x, y), 1f + 0.25f * (1 - come), 0f, come)
                            }
                        }
                    }
                    if (ms != REST && plan.shooter >= 0) { blow(ms, plan, side, dyes[plan.shooter]); if (plan.run >= 2) runLight(ms, plan, side, dyes[plan.shooter]) }
                    if (over && wins in 0 until seats) lamp(ms, plan, (sideOf(wins, seats) - side + 4) % 4, ink, if (framed) 0.12f else 0.34f)
                }
            }
            ForceBar(whole, with(LocalDensity.current) { above.toDp() }, barLeft, dyes[forceSeat.coerceIn(0, 3)], if (mineNow && hold != Hold.REST) lastForce else 0, { reel.ms != REST || !theirs }, { force() }, { forceShine() })
            if (plan.run >= 2 && reel.playing && plan.shooter >= 0) RunNumber(plan, dyes[plan.shooter], if (plan.mine) null else nameAt(names, plan.shooter), whole) { reel.ms }
            // The striker as a thing that can be named and moved without a finger on the board.
            if (mineNow) Spacer(
                Modifier.offset { IntOffset((whole / 2 + unit * hand.place - 24.dp).roundToPx(), (whole / 2 + unit * BASE_F - 24.dp).roundToPx()) }.size(48.dp).testTag("striker").semantics {
                    contentDescription = "Your striker"
                    stateDescription = placeWords(hand.place)
                    progressBarRangeInfo = ProgressBarRangeInfo((hand.place + REACH_F) / (2 * REACH_F), 0f..1f)
                    setProgress { v -> if (ready) { moveTo(v * 2 * REACH_F - REACH_F); true } else false }
                    customActions = if (!ready) emptyList() else listOf(
                        CustomAccessibilityAction("Further to the left") { moveTo(hand.place - 1000f); true },
                        CustomAccessibilityAction("Further to the right") { moveTo(hand.place + 1000f); true },
                    )
                },
            )
        } },
        controls = { slim ->
            val aiming = target >= 0 && ready
            SideEffect { roomy.value = large && !slim }
            val next: (Int) -> Unit = { by -> if (reachable.isNotEmpty()) { val at = reachable.indexOf(target); aimAt(reachable[(at + by + reachable.size) % reachable.size]); tap.play(Tap.PICK) } }
            Column(Modifier.fillMaxSize(), Arrangement.spacedBy(6.dp)) {
                if (!slim) Row(Modifier.fillMaxWidth().weight(1f).clip(Shape.l).background(c.surface).border(1.dp, c.line, Shape.l).padding(horizontal = if (aiming) 2.dp else 12.dp), Arrangement.spacedBy(if (aiming) 0.dp else 10.dp), Alignment.CenterVertically) {
                    if (aiming) {
                        IconBtn(R.drawable.ic_close, "Cancel") { target = -1 }
                        Say("Coin ${reachable.indexOf(target) + 1} of ${reachable.size}", Type.titleSmall, Modifier.weight(1f), lines = 1, align = TextAlign.Center)
                        IconBtn(R.drawable.ic_chevron_right, "Left", Modifier.rotate(180f), enabled = reachable.size > 1) { next(-1) }
                        IconBtn(R.drawable.ic_chevron_right, "Right", enabled = reachable.size > 1) { next(1) }
                    } else {
                        val seat = if (shownTurn >= 0) shownTurn else maxOf(me, 0)
                        Canvas(Modifier.size(30.dp)) { val r = size.minDimension / (2.5f * S_UNITS); withTransform({ translate(size.width / 2, size.height / 2); scale(r, r, Offset.Zero) }) { striker(ink, seat, 0f, 0f) } }
                        if (large) Say(words.ifEmpty { headline }, Type.bodySmall, Modifier.weight(1f), lines = 3)
                        else Say(headline, Type.titleSmall, Modifier.weight(1f), lines = 1)
                        if (!over && !large && left in 1..12) Say(if (left == 1) "1 shot left" else "$left shots left", Type.meta, color = c.text2, lines = 1)
                    }
                }
                Row(Modifier.fillMaxWidth().height(52.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.2f)), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    if (aiming) {
                        if (slim) IconBtn(R.drawable.ic_close, "Cancel") { target = -1 }
                        for ((name, power) in strengths) {
                            if (slim) SlimKey(name, power == 52, Modifier.weight(1f)) { shoot(hand.right, hand.ahead, power) }
                            else Button(name, Modifier.weight(1f), if (power == 52) Btn.TONAL else Btn.OUTLINE) { shoot(hand.right, hand.ahead, power) }
                        }
                        if (slim) IconBtn(R.drawable.ic_chevron_right, "Next coin", enabled = reachable.size > 1) { next(1) }
                    } else {
                        if (twist) Button(if (dusted) "Powdered" else "Powder", Modifier.weight(1f), if (dusted) Btn.PRIMARY else Btn.TONAL, enabled = ready && legal?.flag("powder") == true && hold != Hold.GONE) { dusted = !dusted; tap.play(Tap.PICK) }
                        Button("Aim at", Modifier.weight(1f), Btn.TONAL, enabled = ready && reachable.isNotEmpty() && hold != Hold.GONE) { aimAt(reachable.first()); tap.play(Tap.PICK) }
                    }
                }
            }
        },
    )
}

/** One of the three strengths on a narrow phone inside a call: the word may take all of the key. */
@Composable
private fun SlimKey(name: String, filled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = Ui.c
    Box(
        modifier.height(48.dp).clip(Shape.button).then(if (filled) Modifier.background(c.surface2) else Modifier.border(1.5.dp, c.lineStrong, Shape.button)).clickable(role = Role.Button, onClick = onClick),
        Alignment.Center,
    ) { Say(name, Type.label, color = c.text, lines = 1) }
}

private const val S_UNITS = 2065f
private const val START = "Slide the striker, pull back, let go."

/** The rules as the page of the table tells them. */
internal fun rosewoodRules(twist: Boolean): List<String> = listOfNotNull(
    "Flick the large striker from your line and send your coins into the four pockets. Slide the striker along the line, pull it back like a sling and let go. The further you pull, the harder it shoots. Pull back to the start to change your mind.",
    "Two people: one has the pale coins, the other the dark ones. The first with all nine in the net wins. Three or four people: every coin counts for whoever pockets it, and the most points win when the board is empty.",
    "Pocket a coin of your own and you shoot again, with the whole time anew. If not, the next one shoots. When the time is up, the turn passes on.",
    "The rose coin is the queen. She counts only when you cover her: a coin of your own must fall in the same shot or in your next one. If not, she goes back to the middle. The last coin does not count before the queen is covered.",
    "If the striker falls in, everything of yours from that shot comes back, and one more coin as well. Whoever has none yet owes one.",
    "A coin counts ten points and the covered queen thirty.",
    "The game does not go on for ever. When twenty shots for each person bring no new coin into a net, the points decide.",
    "Once a game you may powder the board for one shot of your own. Everything then runs three times as far.".takeIf { twist },
    "Shots can also be made without pulling: choose Aim at, a coin, and how hard.",
)

private fun shotsLeft(n: Int) = if (n == 1) "One more shot without a coin ends the game." else "$n more shots without a coin end the game."

private fun placeWords(place: Float): String {
    val mm = (abs(place) / 1000f).roundToInt()
    return if (mm == 0) "in the middle of the line" else "$mm centimetres to the ${if (place < 0) "left" else "right"} of the middle"
}

// ---- drawn in the board's units, my side at the bottom

private val DASH = PathEffect.dashPathEffect(floatArrayOf(700f, 620f))
private val DOTS = PathEffect.dashPathEffect(floatArrayOf(1f, 640f))
private val WAY = Stroke(260f, pathEffect = DASH, cap = StrokeCap.Round)
private val WAY_DARK = Stroke(420f, pathEffect = DASH, cap = StrokeCap.Round)
private val GHOST = Stroke(200f)
private val WAITING = Stroke(240f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(700f, 560f)), cap = StrokeCap.Round)
private val LINE = Color(0xFFFFF6E3)
private val scratch = Path()
private val wedge = Path().apply { moveTo(-1500f, 0f); lineTo(1500f, 0f); lineTo(4200f, -30_000f); lineTo(-4200f, -30_000f); close() }

/** The two arrows between which the striker may be sent. */
private fun DrawScope.arrows(place: Float, dp: Float, alpha: Float) {
    val y = BASE_F
    for (k in listOf(-1f, 1f)) {
        val x = sin(WIDE) * k; val up = -cos(WIDE)
        val a = Offset(place + x * 3300f, y + up * 3300f); val b = Offset(place + x * 6400f, y + up * 6400f)
        drawLine(LINE.copy(alpha = alpha * 0.8f), a, b, maxOf(1.2f * dp, 150f), StrokeCap.Round)
        val back = Offset(-x, -up) * 1000f; val across = Offset(-up, x) * 520f
        drawLine(LINE.copy(alpha = alpha * 0.8f), b, b + back + across, maxOf(1.2f * dp, 150f), StrokeCap.Round)
        drawLine(LINE.copy(alpha = alpha * 0.8f), b, b + back - across, maxOf(1.2f * dp, 150f), StrokeCap.Round)
    }
}

/** The aim: a short line without hints; with them all of the way, what the striker meets first, and where that coin is sent. */
private fun DrawScope.sight(way: RoseWay, side: Int, table: RoseTable, hand: RoseHand, hints: Boolean, target: Int, dp: Float, dye: Color) {
    way.look(side, table, hand.place, hand.right, hand.ahead)
    var left = if (hints) Float.MAX_VALUE else 15_000f
    scratch.reset()
    var x = way.at[0] + hand.right * (S_UNITS + 500f); var y = way.at[1] + hand.ahead * (S_UNITS + 500f)
    scratch.moveTo(x, -y)
    var whole = true
    for (n in 1 until way.points) {
        val tx = way.at[2 * n]; val ty = way.at[2 * n + 1]
        val l = sqrt((tx - x) * (tx - x) + (ty - y) * (ty - y))
        if (l > left) { x += (tx - x) * left / l; y += (ty - y) * left / l; scratch.lineTo(x, -y); whole = false; break }
        scratch.lineTo(tx, -ty); left -= l; x = tx; y = ty
    }
    translate(0f, 160f) { drawPath(scratch, Color.Black.copy(alpha = 0.28f), style = WAY_DARK) }
    drawPath(scratch, LINE, style = WAY)
    if (whole && way.hit >= 0) {
        // Where they touch: the striker's ring, and the way of the coin.
        drawCircle(LINE.copy(alpha = 0.9f), S_UNITS, Offset(x, -y), style = GHOST)
        val i = way.hit
        val cx = rightOf(side, table.xy[2 * i].toFloat(), table.xy[2 * i + 1].toFloat()); val cy = aheadOf(side, table.xy[2 * i].toFloat(), table.xy[2 * i + 1].toFloat())
        val go = if (hints) way.go else minOf(way.go, 5200f)
        val a = Offset(cx + way.goX * 2000f, -(cy + way.goY * 2000f)); val b = Offset(cx + way.goX * maxOf(2100f, go), -(cy + way.goY * maxOf(2100f, go)))
        drawLine(Color.Black.copy(alpha = 0.28f), a + Offset(0f, 160f), b + Offset(0f, 160f), 420f, StrokeCap.Round)
        drawLine(lerp(dye, Color.White, 0.55f), a, b, 260f, StrokeCap.Round)
        drawCircle(lerp(dye, Color.White, 0.55f), 520f, b)
    }
    if (target >= 0) {
        val at = Offset(rightOf(side, table.xy[2 * target].toFloat(), table.xy[2 * target + 1].toFloat()), -aheadOf(side, table.xy[2 * target].toFloat(), table.xy[2 * target + 1].toFloat()))
        drawCircle(LINE, 1590f + maxOf(700f, 2.5f * dp), at, style = GHOST)
    }
}

/** The sling in my hand: the thread runs from two pegs on the line round the back of the striker to the finger. The further it is pulled, the thinner and tighter it is, and the more knots on it light up. */
private fun DrawScope.slingInHand(hand: RoseHand, dp: Float, dye: Color, ink: RoseInk) {
    val s = hand.strength
    val tail = Offset(hand.place + hand.pullX, BASE_F + hand.pullY)
    cordFrom(hand.place, tail, s, dp, dye, ink)
    // The knots of strength: ten between the striker and the finger.
    val from = Offset(hand.place, BASE_F)
    val d = tail - from; val l = d.getDistance()
    if (l > S_UNITS + 900f && s > 0f) for (n in 1..10) {
        val u = (S_UNITS + 500f + (l - S_UNITS - 500f) * n / 10f) / l
        val lit = s * 10f >= n - 0.5f
        drawCircle(if (lit) lerp(LINE, dye, 0.15f) else LINE.copy(alpha = 0.35f), maxOf(1.6f * dp, 260f) * if (lit) 1.15f else 0.8f, from + d * u)
    }
    drawCircle(Color.Black.copy(alpha = 0.25f), maxOf(9f * dp, 1500f), tail + Offset(0f, 200f))
    drawCircle(ink.cream, maxOf(8f * dp, 1400f), tail)
    drawCircle(dye, maxOf(5.5f * dp, 950f), tail)
}

private fun DrawScope.cordFrom(place: Float, tail: Offset, s: Float, dp: Float, dye: Color, ink: RoseInk) {
    val w = maxOf((3f - 1.5f * s) * dp, 330f - 110f * s)
    val a = Offset(place - 4300f, BASE_F); val b = Offset(place + 4300f, BASE_F)
    val colour = lerp(ink.cream, lerp(dye, Color.White, 0.35f), s)
    for (p in listOf(a, b)) {
        drawLine(Color.Black.copy(alpha = 0.3f), p + Offset(0f, 170f), tail + Offset(0f, 170f), w * 1.2f, StrokeCap.Round)
        drawLine(colour, p, tail, w, StrokeCap.Round)
        drawCircle(ink.brass, maxOf(2.6f * dp, 520f), p)
        drawCircle(Color.White.copy(alpha = 0.5f), maxOf(1f * dp, 180f), p - Offset(130f, 150f))
    }
}

/** The sling of the shot that is shown: drawn as the hand drew it, then the thread springs forward and shivers out. */
private fun DrawScope.sling(place: Float, dx: Float, dy: Float, drawn: Float, since: Long, dp: Float, dye: Color, ink: RoseInk) {
    val l = sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
    if (since < 0) cordFrom(place, Offset(place - dx / l * drawn * 9500f, BASE_F + dy / l * (2300f + drawn * 9500f)), drawn, dp, dye, ink)
    else {
        val u = (since / 260f).coerceIn(0f, 1f)
        cordFrom(place, Offset(place, BASE_F + 1500f * (1 - u) * cos(u * PI.toFloat() * 5f)), 0f, dp, dye, ink)
    }
}

/** Where somebody else aims: a soft light from their striker, longer the harder they pull. */
private fun DrawScope.beam(place: Float, angle: Float, pull: Float, alpha: Float, dye: Color) {
    withTransform({ translate(place, BASE_F); rotate(angle * 180f / PI.toFloat(), Offset.Zero); scale(1f, 0.25f + 0.75f * pull, Offset.Zero) }) { drawPath(wedge, BEAM, alpha = 0.55f * alpha) }
    drawCircle(dye.copy(alpha = 0.35f * alpha), S_UNITS * 1.7f, Offset(place, BASE_F))
    if (pull > 0f) drawLine(LINE.copy(alpha = 0.8f * alpha), Offset(place, BASE_F), Offset(place - sin(angle) * pull * 8000f, BASE_F + cos(angle) * pull * 8000f), 260f, StrokeCap.Round)
}
private val BEAM = Brush.verticalGradient(0f to Color(0x00FFF1CF), 1f to Color(0xFFFFF1CF), startY = -30_000f, endY = 0f)

/** Fine dust that catches the lamp where something has just run; [side] is the one that looks. */
private fun DrawScope.glitter(ms: Long, plan: RosePlan, side: Int, ink: RoseInk) {
    val t = plan.track ?: return
    if (ms > plan.restAt + 400) return
    val s = plan.step(ms)
    for (i in 0..STRIKER) {
        if (t.fellAt[i] in 0..(s - 90f).toInt()) continue
        for (n in 1..9) {
            val u = s - n * 14f
            if (u <= 0f) break
            val x = t.x(i, u); val y = t.y(i, u)
            val far = abs(t.x(i, u + 14f) - x) + abs(t.y(i, u + 14f) - y)
            if (far < 90f) continue // it hardly moves: nothing is stirred up
            val q = (u / 14f).toInt() * 7f + i * 31f
            val a = noise(q) * 6.28f; val r = 500f + 1500f * noise(q + 3f)
            val px = x + cos(a) * r; val py = y + sin(a) * r
            drawCircle(LINE.copy(alpha = (1f - n / 10f) * minOf(1f, far / 900f) * (0.35f + 0.55f * noise(q + 5f + (ms / 60).toFloat()))), if (plan.powder) 170f else 120f, Offset(rightOf(side, px, py), -aheadOf(side, px, py)))
        }
    }
}

/** The powder: fine flakes sail down on the whole board, lie on it while the shot runs, and are gone. */
private fun DrawScope.powder(ms: Long, plan: RosePlan, ink: RoseInk) {
    val gone = span(ms, plan.restAt, plan.restAt + 260)
    if (gone >= 1f) return
    for (n in 0 until 260) {
        val u = span(ms, plan.dustAt + (noise(n + 0.5f) * 260).toLong(), plan.dustAt + 300 + (noise(n + 7.5f) * 320).toLong())
        if (u <= 0f) continue
        val e = out3(u)
        val x = (noise(n * 1.3f) * 2 - 1f) * 35_500f + sin(e * 5f + n) * 900f * (1 - e)
        val y = (noise(n * 2.1f + 4f) * 2 - 1f) * 35_500f - (1 - e) * 7000f
        drawCircle(LINE.copy(alpha = (0.75f - 0.4f * e) * (1 - gone)), 90f + 230f * noise(n + 2f) * noise(n + 11f) + 260f * (1 - e), Offset(x, y))
    }
    drawRect(Color.White.copy(alpha = 0.10f * span(ms, plan.dustAt, plan.dustAt + DUST) * (1 - gone)), Offset(-37_000f, -37_000f), Size(74_000f, 74_000f))
}

/** The opening: each coin comes out of a corner, rolls in a curve and lies down in its place; the queen comes last. */
private fun rollOut(i: Int, at: Float, o: Spot, side: Int) {
    val n = if (i == 0) 18 else (i * 7) % 18
    val u = span((at * 1250).toLong(), n * 34L, n * 34L + 600)
    val e = out3(u)
    val h = HOLE.toFloat()
    val fx = if (n % 4 < 2) -h else h; val fy = if (n % 2 == 0) -h else h
    val bend = sin(e * PI.toFloat()) * 5200f * if (n % 3 == 0) 1f else -1f
    o.at(fx + (o.x - fx) * e + bend * (if (fy > 0) 1f else -1f), fy + (o.y - fy) * e + bend * (if (fx > 0) -1f else 1f), if (i == 0) 1f + 0.6f * (1 - e) else 0.75f + 0.25f * e, 0f, minOf(1f, u * 5f))
}

/** Round the queen in a net: a loose ring while she waits for her cover, the thread when she has it. */
private fun DrawScope.queenThread(ms: Long, plan: RosePlan, x: Float, y: Float, ink: RoseInk) {
    val after = plan.after
    val now = ms == REST || ms >= plan.length
    if (after.net[0] < 0) return
    if (plan.tieAt >= 0 && !now) { if (ms >= plan.tieAt) tied(x, y, span(ms, plan.tieAt, plan.tieAt + QUEEN_TIE - 80), ink) }
    else if (after.covered && (now || !plan.fell(0))) tied(x, y, 1f, ink)
    else if (now) drawCircle(ink.cream, 1590f + 330f, Offset(x, y), style = WAITING)
}

/** The end: the room grows dark and the lamp glides to the net of whoever has won. */
private fun DrawScope.lamp(ms: Long, plan: RosePlan, side: Int, ink: RoseInk, dark: Float) {
    val e = if (ms == REST || plan.overAt < 0) 1f else inOut(span(ms, plan.overAt, plan.length))
    if (e <= 0f) return
    drawRoundRect(Color.Black.copy(alpha = dark * e), Offset(-WHOLE, -WHOLE), Size(2 * WHOLE, 2 * WHOLE), CornerRadius(3600f))
    val far = NET * e
    val x = when (side) { 1 -> -far; 3 -> far; else -> 0f }; val y = when (side) { 0 -> far; 2 -> -far; else -> 0f }
    withTransform({ clipRect(-WHOLE, -WHOLE, WHOLE, WHOLE); translate(x, y); if (side % 2 == 0) scale(1.35f, 0.62f, Offset.Zero) else scale(0.62f, 1.35f, Offset.Zero) }) { drawCircle(ink.lamp, 26_000f, Offset.Zero, alpha = e) }
}

/** How much of the room the stage gives the board lies free over it: the stage puts the board in the middle of it. 0: nothing, or it cannot be told. */
private fun androidx.compose.ui.layout.LayoutCoordinates.freeAbove(): Int {
    var p = parentLayoutCoordinates
    while (p != null && p.size.height <= size.height + 1) p = p.parentLayoutCoordinates
    if (p == null) return 0
    val y = p.localPositionOf(this, Offset.Zero).y
    return if (kotlin.math.abs(y - (p.size.height - size.height) / 2f) < 3f) y.toInt() else 0
}
