package app.relay.games

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.relay.R
import app.relay.core.mono
import app.relay.ui.Dyed
import app.relay.ui.Motion
import app.relay.ui.Say
import app.relay.ui.Shape
import app.relay.ui.Tap
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.Whole
import app.relay.ui.cloth
import app.relay.ui.haptics
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import app.relay.core.Room as Table

// Shades: the dyer's table at night. A quiet slate cloth lies under one lamp; the others sit round its far edge with
// their hands face down in real fans, the two piles lie in the middle inside a thread that shows the way of the
// turn, and my hand is fanned at my edge. The lamp follows the turn. At a turning point (a draw four, an X-ray,
// a gift, a trade, a catch, the last card) the camera leans in, the rest of the room darkens and a string sounds.
// The opening brings the lamp up and deals; the finale gathers the cards to the winner under the light.
// A turn runs by itself: whoever holds nothing that fits is given a card by the service, and what does not fit ends the turn.
// There is no key for drawing and none for passing; the foot of the page has one only when somebody is down to the last card.

// ---- the timing of one act

/**
 * How long each thing that happens is shown, in ms. The service counts the same (vPace in cloud/src/games/vannam.ts), or it would draw a card for
 * somebody who has not seen the last one land. Change both together.
 */
internal object Pace {
    const val DEAL = 3900L; const val PLAY = 660L; const val SKIP = 360L; const val WILD = 240L; const val REVERSE = 600L; const val PENALTY = 460L; const val CARD = 130L
    const val DRAW = 660L; const val PASS = 300L; const val LAST = 600L; const val CAUGHT = 820L; const val SHUFFLE = 520L; const val PERSON = 1300L; const val LEFT = 500L
    /** How long a drawn card that fits lies there to be played. */
    const val OFFER = 5000L
}

private enum class Fly { KEEP, PLAY, DRAW, PENALTY, CATCH, GATHER, DEAL, SHUFFLE, GIFT, TRADE, FLIP }
private val ARRIVE = setOf(Fly.DEAL, Fly.DRAW, Fly.KEEP, Fly.PENALTY, Fly.CATCH, Fly.GIFT, Fly.TRADE)
private val LEAVE = setOf(Fly.PLAY, Fly.GIFT, Fly.TRADE)

/** Where a drawn card that fits lies until it is played or kept: beside the pile, a little nearer to me. */
private const val OFFERED = -5

/** One card in the air: from a seat (-2 the draw pile, -3 the played pile, [OFFERED]) to another, between two moments. [arc]: how high it flies, dp. */
private class Flight(val kind: Fly, val from: Int, val to: Int, val at: Long, val ms: Long, val card: PlayCard?, val turn: Float, val arc: Float = 36f)

/** A word or sign over a seat. [tone]: 0 danger, 1 ink, 2 success, 3 warn. */
private class StampAt(val at: Long, val seat: Int, val word: String?, val tone: Int, val long: Boolean = false)

/** The X-ray: a ray from [from] sweeps the hand of [to]. */
private class Ray(val from: Int, val to: Int, val at: Long)

/** The camera leans towards a seat (-3: the middle) and the room darkens round it. */
private class Focus(val seat: Int, val at: Long, val ms: Long, val push: Float)

private const val SWEEP = 700L
/** The deal waits while the opening cloth of the stage lifts away. */
private const val OPENING_HOLD = 1300L
private const val GLASS = 200L
private const val TURN_OVER = 300L

private class ShadesPlan(t: Table, before: Table? = null) {
    val rev = t.rev
    val flights = ArrayList<Flight>()
    val beats = ArrayList<Beat>()
    val stamps = ArrayList<StampAt>()
    val rays = ArrayList<Ray>()
    val focus = ArrayList<Focus>()
    var length = 0L
    var reverseAt = -1L; var floodAt = -1L; var flood = -1
    var lassoAt = -1L; var catcher = -1; var target = -1
    var winAt = -1L; var winner = -1
    var lampUp = -1L
    var actor = -1

    init {
        val g = t.game
        val me = t.you
        val players = g?.objs("players").orEmpty()
        val order = players.filter { !it.flag("out") }.map { it.int("seat") }
        var dir = g?.int("dir", 1) ?: 1
        var x = 0L
        val events = t.events.orEmpty()
        // My own cards show their faces as they come: the last ones that were not in my hand before.
        val had = before?.takeIf { it.id == t.id }?.game?.let { b -> cardsOf(b, "hand").map { it.id }.toSet() }
        val news = ArrayDeque(if (had == null) emptyList() else cardsOf(g, "hand").filter { it.id !in had })
        val lies = g?.str("phase") == "drawn" && g.int("turn") == me && g.str("soon") == "keep"
        fun mineNext(seat: Int) = if (seat == me) news.removeFirstOrNull() else null
        if (events.any { it.type == "reverse" }) dir = -dir // the order before the act
        fun after(seat: Int, d: Int): Int { val i = order.indexOf(seat); return if (i < 0 || order.isEmpty()) -1 else order[(i + d + order.size * 4) % order.size] }
        fun count(seat: Int) = players.firstOrNull { it.int("seat") == seat }?.int("count", 0) ?: 0
        for (e in events) {
            val mine = e.seat == me
            if (e.seat >= 0 && actor < 0) actor = e.seat
            when (e.type) {
                "play" -> {
                    val card = e.d.obj("card")?.let(::PlayCard)
                    val lift = if (mine) 0L else 140L // their card rises from the fan before it flies
                    val land = x + 600L
                    flights += Flight(Fly.PLAY, e.seat, -3, x + lift, land - x - lift, card, lean(card?.id ?: 0), if (mine) 60f else 40f)
                    beats += Beat(land - 30, R.raw.bead, 1.7f, 0.55f)
                    beats += Beat(land - 20, R.raw.bead, 0.8f, 0.3f, if (mine) Tap.LOCK else null) // it has weight
                    // Whoever is barred sees the sign over their seat; of two, a card that turns the way round bars the other one.
                    if (card?.kind == "pause" || card?.kind == "turn" && order.size == 2) {
                        val to = after(e.seat, dir)
                        stamps += StampAt(land, to, null, 0); beats += Beat(land + 40, R.raw.pluck, 0.6f, 0.6f, if (to == me) Tap.ERROR else null)
                    }
                    if (card != null) { floodAt = land; flood = suitIds.indexOf(e.d.str("suit")) }
                    if (card?.suit?.isEmpty() == true) beats += Beat(land + 40, R.raw.pluck, 1.12f, 0.5f)
                    x += Pace.PLAY + (if (card?.kind == "pause") Pace.SKIP else 0) + if (card?.suit?.isEmpty() == true) Pace.WILD else 0
                }
                "draw" -> {
                    val n = e.d.int("count", 1).coerceIn(0, 8)
                    for (k in 0 until n) flights += Flight(Fly.DRAW, -2, if (mine && lies) OFFERED else e.seat, x + 60 + k * 120, 460, mineNext(e.seat), 0f)
                    if (e.d.str("auto") == "time") stamps += StampAt(x, e.seat, "Time is up", 3)
                    if (n > 0) beats += Beat(x + 430, R.raw.pluck, 2f, if (mine) 0.4f else 0.25f, if (mine) Tap.PICK else null)
                    x += Pace.DRAW
                }
                "penalty" -> {
                    val n = e.d.int("count", 2).coerceIn(0, 8)
                    stamps += StampAt(x, e.seat, "+$n", 0, long = n >= 4)
                    if (n >= 4) focus += Focus(e.seat, x, Pace.PENALTY + Pace.CARD * n, 0.035f)
                    for (k in 0 until n) { flights += Flight(Fly.PENALTY, -2, e.seat, x + 180 + k * Pace.CARD, 400, mineNext(e.seat), 0f); beats += Beat(x + 550 + k * Pace.CARD, R.raw.bead, 1.4f + 0.1f * k, 0.35f, if (mine) Tap.PICK else null) }
                    beats += Beat(x + 60, R.raw.pluck, if (n >= 4) 0.5f else 0.62f, 0.6f, if (mine) Tap.ERROR else null)
                    x += Pace.PENALTY + Pace.CARD * n
                }
                "reverse" -> { reverseAt = x; beats += Beat(x, R.raw.pluck, 1f, 0.5f, Tap.PICK); beats += Beat(x + 260, R.raw.pluck, 0.75f, 0.5f); x += Pace.REVERSE }
                "last" -> { stamps += StampAt(x, e.seat, "Last card!", 1); focus += Focus(e.seat, x, Pace.LAST, 0.02f); beats += Beat(x, R.raw.pluck, 1.5f, 0.6f, if (mine) Tap.LOCK else null); x += Pace.LAST }
                "catch" -> {
                    lassoAt = x; catcher = e.seat; target = e.d.int("target")
                    val n = e.d.int("count", 2).coerceIn(0, 2)
                    focus += Focus(target, x, Pace.CAUGHT, 0.03f)
                    beats += Beat(x, R.raw.pluck, 0.56f, 0.7f, if (target == me) Tap.THRESHOLD else null)
                    for (k in 0 until n) flights += Flight(Fly.CATCH, -2, target, x + 330 + k * 90, 380, mineNext(target), 0f)
                    x += Pace.CAUGHT
                }
                "reshuffle" -> { flights += Flight(Fly.SHUFFLE, -3, -2, x, 500, null, 0f); beats += Beat(x, R.raw.dice, 1.4f, 0.5f); x += Pace.SHUFFLE }
                // Nobody has to press anything to end a turn, so nothing is said of it but where a card goes into the hand.
                "pass" -> when (e.d.str("auto")) {
                    "none", "time" -> Unit
                    "kept" -> { if (mine) flights += Flight(Fly.KEEP, OFFERED, e.seat, x, 300, g?.let { b -> before?.game?.int("drawn")?.let { d -> cardsOf(b, "hand").firstOrNull { it.id == d } } }, 0f, 12f); x += Pace.PASS }
                    else -> { stamps += StampAt(x, e.seat, "Keeps it", 1); beats += Beat(x, R.raw.pluck, 0.84f, 0.3f); x += Pace.PASS }
                }
                "forfeit" -> { stamps += StampAt(x, e.seat, "Left", 3); x += Pace.LEFT }
                "xray" -> {
                    val to = e.d.int("target")
                    rays += Ray(e.seat, to, x)
                    focus += Focus(to, x, Pace.PERSON, 0.04f)
                    beats += Beat(x, R.raw.pluck, 2f, 0.45f, if (mine || to == me) Tap.LOCK else null)
                    beats += Beat(x + SWEEP + GLASS, R.raw.pluck, 1.5f, 0.55f)
                    x += Pace.PERSON
                }
                "gift" -> {
                    val to = e.d.int("target")
                    flights += Flight(Fly.GIFT, e.seat, to, x + 120, 760, null, 8f, 70f)
                    focus += Focus(to, x, 1000, 0.03f)
                    beats += Beat(x + 120, R.raw.pluck, 1.33f, 0.45f)
                    beats += Beat(x + 880, R.raw.bead, 1.2f, 0.5f, if (to == me) Tap.LOCK else null)
                    x += Pace.PERSON
                }
                "trade" -> {
                    val to = e.d.int("target")
                    // After the trade each hand is where the other was: what lies at [to] came from the player, and the other way.
                    val there = count(to).coerceIn(0, 10); val back = count(e.seat).coerceIn(0, 10)
                    for (k in 0 until there) flights += Flight(Fly.TRADE, e.seat, to, x + k * 45, 760, null, 6f, 60f)
                    for (k in 0 until back) flights += Flight(Fly.TRADE, to, e.seat, x + k * 45, 760, null, -6f, -40f)
                    val run = 760 + 45L * maxOf(there, back, 1)
                    focus += Focus(-3, x, Pace.PERSON, 0.03f)
                    beats += Beat(x, R.raw.pluck, 1.2f, 0.5f, if (mine || to == me) Tap.LOCK else null)
                    beats += Beat(x + 200, R.raw.pluck, 0.9f, 0.5f)
                    beats += Beat(x + run - 40, R.raw.bead, 1.1f, 0.5f)
                    x += Pace.PERSON
                }
                "gameOver" -> {
                    winAt = x; winner = g?.obj("result")?.int("winner") ?: e.seat
                    focus += Focus(winner, x, 1600, 0.05f)
                    // The cards gather to the winner; my own place is inside the table's edge, above my (empty) hand.
                    for (k in 0 until 5) flights += Flight(Fly.GATHER, -3, if (winner == me) -4 else winner, x + 260 + k * 80, 560, null, 0f, 24f)
                    stamps += StampAt(x + 200, winner, "Out of cards", 2, long = true)
                    beats += Beat(x + 200, if (winner == me) R.raw.won else R.raw.ended, tap = if (winner == me) Tap.LOCK else null)
                    x += 1600
                }
            }
        }
        // The opening: the lamp comes up, the deck lands, seven to everybody round the table, the first card turns over.
        if (events.isEmpty() && g != null && g.int("discardCount", 0) <= 1 && g.str("phase") != "over" && order.isNotEmpty()) {
            // The stage's opening cloth lifts first (about 1.5 s); then the lamp comes up over the table.
            lampUp = OPENING_HOLD
            val cards = 7 * order.size
            val gap = (1100L / cards).coerceIn(26L, 70L)
            val start = OPENING_HOLD + 620L
            val own = cardsOf(g, "hand")
            for (k in 0 until cards) order[k % order.size].let { to -> flights += Flight(Fly.DEAL, -2, to, start + k * gap, 320, if (to == me) own.getOrNull(k / order.size) else null, 0f, 24f) }
            for (k in 0 until cards step 3) beats += Beat(start + k * gap + 280, R.raw.pluck, 2.2f, 0.18f)
            beats += Beat(OPENING_HOLD + 240, R.raw.bead, 0.8f, 0.45f)
            val end = start + cards * gap + 320
            flights += Flight(Fly.FLIP, -2, -3, end, 460, g.obj("top")?.let(::PlayCard), 3f, 30f)
            beats += Beat(end + 440, R.raw.bead, 1.5f, 0.6f, Tap.START)
            x = Pace.DEAL
        }
        length = x
    }
    val dealing get() = lampUp >= 0

    /** How many cards a seat holds at this moment of the act: those still in the air are not there yet. */
    fun held(seat: Int, after: Int, ms: Long): Int {
        if (ms == REST) return after
        var n = after
        for (f in flights) {
            if (f.kind in ARRIVE && f.to == seat && ms < f.at + f.ms) n--
            if (f.kind in LEAVE && f.from == seat && ms < f.at) n++
        }
        return n.coerceAtLeast(0)
    }
}

/** How a played card comes to lie: a little turned, each by its own angle, the same in the air and on the pile. */
private fun lean(id: Int) = ((id * 37) % 17 - 8).toFloat()

fun shadesScript(t: Table): Script = ShadesPlan(t).let { Script(it.length, it.beats) }

/** The lobby switch and the rules, shown by the page. */
val shadesTwist = "New cards" to "X-ray, Gift and Trade join the deck: look into a hand, give a card away, swap hands."

fun shadesRules(twist: Boolean): List<String> = listOfNotNull(
    "Everybody begins with seven cards. When it is your turn, play one that has the colour, the number or the sign of the card on the pile.",
    "Skip: the next one misses a turn. Reverse: the way round turns; when two play, it is a skip. Draw two: the next one takes two cards and misses a turn.",
    "Wild: play it on anything and choose the colour. Wild draw four does the same, and the next one takes four cards and misses a turn. You can play it only when you hold no card of the colour that counts.",
    "If nothing fits, a card comes to you from the pile by itself. If it fits, it lies beside the pile for five seconds: touch it to play it, or keep it. If it does not fit, the next one goes on. You may also touch the pile to draw instead of playing.",
    "When you are about to hold only one card, touch Last card! before you play. If you forget, anybody can catch you until the next one has played, and you take two cards.",
    "X-ray: play it on its colour or on another X-ray and choose a person. One of their cards, picked at random, lies open for you until it leaves their hand. Nobody else sees which one. An eye on one of your own cards means somebody knows it.".takeIf { twist },
    "Gift: give one card of your choice to a person of your choice. Trade: swap your whole hand with a person of your choice.".takeIf { twist },
    "The first with an empty hand wins. The cards left in the other hands count against them: numbers what they show, signs 20, wild cards 50.",
)

/** Waiting for a person (and for a gift, then a card) after a card that needs one. */
private class Aim(val card: Int, val kind: String, val targets: List<Int>, val gives: List<Int>, val target: Int = -1)

private fun JsonObject.intList(key: String): List<Int> = (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.intOrNull }.orEmpty()

@Composable
fun Shades(t: Table, names: List<String>, busy: Boolean, send: (JsonObject) -> Unit, header: @Composable () -> Unit, first: Boolean = false, onFirst: () -> Unit = {}) {
    val game = t.game ?: return
    val reel = reelFor(t)
    val act = reel.act
    val shown = act.game ?: game
    val plan = remember(act.id, act.rev) { ShadesPlan(act, reel.before) }
    val legal = game.objs("legal")
    val plays = legal.filter { it.str("type") == "play" }.associateBy { it.int("card") }
    val hand = cardsOf(game, "hand")
    val top = shown.obj("top")?.let(::PlayCard)
    val turn = game.int("turn")
    val drawn = game.int("drawn")
    val suit = suitIds.indexOf(shown.str("suit"))
    val drawCount = shown.int("drawCount", 0)
    val still = Ui.still
    val tap = haptics()
    val c = Ui.c
    val me = t.you
    // Live signs are read here, at the top: reads deep inside the table's nested layouts did not follow a change.
    val holdBy = IntArray(6) { -1 }
    for (k in 0 until 6) key(k) { if (k != me) holdBy[k] = signOf(k, "hold")?.value ?: -1 }
    val hereTop = LocalHere.current
    val accounts = t.seats.orEmpty().map { it.account }
    fun can(type: String) = legal.any { it.str("type") == type }
    val mineNow = turn == me && me >= 0
    // What the table does by itself next: "draw" for a hand that nothing fits, "keep" when the drawn card fits and nobody touches it.
    val soon = game.str("soon")
    val offered = if (mineNow && soon == "keep") hand.firstOrNull { it.id == drawn && it.id in plays } else null
    val nothing = mineNow && soon == "draw"

    var armed by remember(hand.size) { mutableStateOf(false) }
    var choosing by remember(t.rev) { mutableStateOf<Int?>(null) }
    var aim by remember(t.rev) { mutableStateOf<Aim?>(null) }
    var sent by remember(t.rev) { mutableIntStateOf(-1) }
    val launch = remember { mutableStateOf(Offset.Unspecified) }

    fun play(card: Int, colour: String? = null, target: Int = -1, give: Int = -1) {
        val entry = plays[card] ?: return
        reel.skip()
        tap.play(Tap.SEND)
        if (first) onFirst()
        sent = card; aim = null; choosing = null
        send(action("play") {
            put("card", card)
            if (colour != null) put("suit", colour)
            put("last", armed && entry.flag("leavesOne"))
            if (target >= 0) put("target", target)
            if (give >= 0) put("give", give)
        })
    }
    fun use(card: PlayCard) {
        val a = aim
        if (a != null && a.target >= 0) { // a gift: the card to give
            if (card.id in a.gives) play(a.card, target = a.target, give = card.id) else tap.play(Tap.ERROR)
            return
        }
        val e = plays[card.id] ?: return
        val targets = e.intList("targets")
        when {
            e["suits"] != null -> { choosing = card.id; aim = null; tap.play(Tap.PICK) }
            targets.isNotEmpty() -> {
                val gives = e.intList("gives")
                val one = targets.singleOrNull()
                if (card.kind == "gift" && gives.isNotEmpty()) { aim = Aim(card.id, card.kind, targets, gives, one ?: -1); tap.play(Tap.PICK) }
                else if (one != null) play(card.id, target = one)
                else { aim = Aim(card.id, card.kind, targets, gives); tap.play(Tap.PICK) }
            }
            else -> play(card.id)
        }
    }
    ChoosingInPeace(t, offered != null && (choosing != null || aim != null || sent == offered.id)) // a card on its way counts too: a "back" must not overtake it
    fun chooseSeat(seat: Int) {
        val a = aim ?: return
        if (seat !in a.targets) return
        if (a.kind == "gift" && a.gives.isNotEmpty()) { aim = Aim(a.card, a.kind, a.targets, a.gives, seat); tap.play(Tap.PICK) }
        else play(a.card, target = seat)
    }
    fun back() {
        val a = aim
        if (a != null && a.target >= 0 && a.targets.size > 1) aim = Aim(a.card, a.kind, a.targets, a.gives) else aim = null
        choosing = null
    }

    // The last few cards played, so that the pile looks like a pile and not like one card.
    val pile = remember(t.id) { ArrayList<PlayCard>() }
    remember(act.rev) {
        act.events.orEmpty().filter { it.type == "play" }.mapNotNull { it.d.obj("card")?.let(::PlayCard) }.forEach { if (pile.none { p -> p.id == it.id }) pile += it }
        if (act.events.orEmpty().any { it.type == "reshuffle" }) pile.retainAll { it.id == top?.id }
        if (top != null && pile.none { it.id == top.id }) pile += top
        while (pile.size > 4) pile.removeAt(0)
        0
    }
    val players = shown.objs("players")
    val others = run {
        val order = players.map { it.int("seat") }
        val i = order.indexOf(me).coerceAtLeast(0)
        if (me < 0) order else (1 until order.size).map { order[(i + it) % order.size] }
    }
    val before = reel.before?.takeIf { it.id == act.id }?.game
    // Cards I came to know in this act (an X-ray), which turn over only when the ray has passed.
    val opened = remember(act.rev) {
        val was = before?.objs("players").orEmpty().associate { it.int("seat") to cardsOf(it, "open").map { c -> c.id }.toSet() }
        players.associate { p -> p.int("seat") to cardsOf(p, "open").filter { it.id !in (was[p.int("seat")] ?: emptySet()) }.map { it.id }.toSet() }
    }
    val seenBy = game.obj("seenBy")
    fun knownBy(id: Int): List<Int> = (seenBy?.get(id.toString()) as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.intOrNull }.orEmpty()

    val catchable = legal.firstOrNull { it.str("type") == "catch" }?.int("seat") ?: -1
    val a = aim
    val status = when {
        choosing != null -> "Choose a colour."
        a != null && a.target >= 0 -> "Which card do you give ${within(nameAt(names, a.target))}? Tap it in your hand."
        a != null -> when (a.kind) { "xray" -> "Whose hand do you look into? Tap their seat."; "gift" -> "Who gets your gift? Tap their seat."; else -> "Whose hand do you take? Tap their seat." }
        turn < 0 -> "Game over"
        offered != null -> "${offered.name} fits. Touch it to play it."
        nothing -> listOfNotNull(told(act, names, me), "Nothing fits: a card comes.").joinToString(" ")
        else -> listOfNotNull(told(act, names, me), turnWords(names, turn) + ".").joinToString(" ")
    }

    val over = game.str("phase") == "over"
    GameStage(
        kind = "vannam",
        opening = if (plan.dealing && reel.playing) t.id else null,
        cast = players.map { it.int("seat") to nameAt(names, it.int("seat")) },
        ending = if (over && t.status == "done") finishOf("vannam", game.obj("result"), names, me, "Out of cards.") else null,
        ready = !reel.playing,
        header = header,
        seats = { CallFaces(accounts, players.map { it.int("seat") }, if (over) -1 else turn, me, names) }, square = false, controlsHeight = 0.dp, controls = { }, status = {
        // The foot of the page is the line of what happens. A key lies over it only while it matters.
        val lastNow = can("call") || armed || mineNow && plays.values.any { it.flag("leavesOne") }
        Foot(
            status,
            back = if (choosing != null || aim != null) ({ back() }) else null,
            last = if (!lastNow || busy) null else ({ if (can("call")) send(action("call")) else { armed = !armed; tap.play(if (armed) Tap.LOCK else Tap.PICK) } }), armed = armed,
            catch = if (catchable < 0 || busy) null else ("Catch ${within(nameAt(names, catchable))}" to { reel.skip(); send(action("catch") { put("seat", catchable) }) }),
        )
    }, board = {
        Dyed(gameDye("vannam")) {
            BoxWithConstraints(Modifier.fillMaxSize().clip(Shape.l)) {
                val fs = LocalDensity.current.fontScale.coerceIn(1f, 1.6f)
                val W = maxWidth.value; val H = maxHeight.value
                val cwH = minOf(W * 0.215f, H * 0.2f).coerceIn(52f, 120f) // my own cards: big enough to read and touch on a small phone
                val handH = cwH * 1.5f + 24f
                val tH = H - handH
                val n = others.size.coerceAtLeast(1)
                val wordHigh = lineHigh(Type.meta).value
                // A low table has no room for the fans: there the number says how many cards somebody holds. Where it is wide as well, on a phone that lies, the others sit
                // round it in the order of play, half of them at each side and one in the middle above. Nobody covers the seam, nor the signs in its corners.
                val low = tH < 300f
                val around = tH < 220f && W >= 400f
                val fanH = if (low) 24f else (tH * 0.16f).coerceIn(44f, 92f)
                val nameH = (if (low) 20f else 22f) * fs; val lineH = maxOf(28f, nameH)
                val seatH = fanH + nameH + if (low) 2f else 4f
                val atSide = n / 2; val inMiddle = around && n % 2 == 1
                val aside = if (n <= 3) 10f else if (low) 14f else 24f // room for the seam round the table, and for the signs in its corners
                val curve = if (low || n < 3) 0f else minOf(28f, tH * 0.06f)
                val top = if (!low) 12f else if (n > 3 || tH >= 230f) 30f else 12f // past the signs in the corners
                val seatsBottom = if (around) (if (inMiddle) 12f + lineH else 12f) else top + seatH + curve
                val free = (tH - 12f - seatsBottom) / 2f
                val cardW = (if (low) minOf(W * 0.23f, free / 1.05f, (free - wordHigh - 2.5f) / 0.78f, if (around) (W / 2 - 130f) / 1.8f else 112f) else minOf(W * 0.23f, (tH - seatsBottom - 28f) / 1.725f)).coerceIn(38f, 148f)
                val cx = W / 2; val cy = if (low) seatsBottom + free else seatsBottom + (tH - seatsBottom) / 2f
                val reachX = cardW * if (around) 1.8f else 1.95f; val reachY = if (low) minOf(cardW * 1.25f, free - 6f) else cardW * 1.25f // its arrows touch nobody
                val seatW = if (around) (cx - reachX - 38f).coerceIn(60f, 132f) else ((W - 2 * aside) / n).coerceAtMost(maxOf(132f, fanH * 2.4f))
                // Every name is whole, and all of them are of one size. More than three of them have the room below their fan for themselves: then the sign stands beside the number.
                val signed = n <= 3 || around // the sign stands beside the name
                val nameW = if (signed) seatW - 28f else seatW - 4f
                val named = Type.labelSmall.let { it.copy(fontSize = it.fontSize * (nameW / (0.6f * with(LocalDensity.current) { it.fontSize.toDp().value } * (others.maxOfOrNull { s -> nameAt(names, s).length } ?: 1).coerceAtLeast(1))).coerceIn(0.4f, 1f)) }
                val seatAt = others.mapIndexed { i, s ->
                    val x = aside + (W - 2 * aside) * (i + 0.5f) / n
                    val edge = abs(x - W / 2) / (W / 2)
                    s to if (!around) Offset(x, top + seatH / 2 + curve * edge * edge)
                    else if (inMiddle && i == atSide) Offset(cx, 12f + lineH / 2)
                    else { // up along the left side, down along the right one
                        val left = i < atSide; val down = if (left) atSide - 1 - i else i - (n - atSide)
                        Offset(if (left) 34f + seatW / 2 else W - 34f - seatW / 2, 12f + (tH - 24f) * (down + 0.5f) / atSide)
                    }
                }.toMap()
                fun inLine(seat: Int) = inMiddle && others.getOrNull(atSide) == seat
                val drawAt = Offset(cx - cardW * 0.8f, cy)
                val playedAt = Offset(cx + cardW * 0.8f, cy)
                // The drawn card that fits: large, half over the pile it came from, and nearer to me.
                val offerW = maxOf(cardW, minOf(cwH, cardW * 1.2f)); val offerAt = Offset((drawAt.x - cardW * 0.42f).coerceAtLeast(offerW / 2 + 16f), minOf(cy + cardW * 0.4f, tH - offerW * 0.75f - 14f))
                val handAt = Offset(W / 2, tH + handH * 0.5f)
                fun fanAt(seat: Int) = seatAt[seat]?.let { if (inLine(seat)) it else Offset(it.x, it.y - seatH / 2 + fanH * 0.55f) }
                fun place(seat: Int): Offset = when (seat) {
                    OFFERED -> offerAt; -2 -> drawAt; -3 -> playedAt; -4 -> Offset(W / 2, tH - cardW * 0.95f)
                    me -> handAt
                    else -> fanAt(seat) ?: Offset(W / 2, -40f)
                }
                fun spotOf(seat: Int): Offset = when (seat) { -3, -2 -> Offset(cx, cy); me -> Offset(W / 2, tH - 8f); else -> seatAt[seat] ?: Offset(cx, cy) }
                val dir = shown.int("dir", 1)
                val restTurn = if (shown.str("phase") == "over") (shown.obj("result")?.int("winner") ?: -1) else shown.int("turn")
                val wasSuit = reel.before?.game?.let { suitIds.indexOf(it.str("suit")) } ?: suit
                val dye = c.cards
                val inForce = if (suit >= 0) dye.suit(suit) else dye.onTable
                val on = dye.onTable
                val cloth = dye.table

                /** Where the lamp stands at this moment, and how far the camera leans (0..1) and towards where. */
                fun light(ms: Long): Triple<Offset, Float, Offset> {
                    if (ms == REST) return Triple(spotOf(restTurn), 0f, Offset(cx, cy))
                    val f = plan.focus.firstOrNull { ms >= it.at && ms < it.at + it.ms }
                    if (f != null) {
                        val x = span(ms, f.at, f.at + f.ms)
                        val bell = sin(PI.toFloat() * x).let { it * it }
                        return Triple(spotOf(f.seat), bell * f.push / 0.05f, spotOf(f.seat))
                    }
                    val p = reel.pace
                    if (p.handAt >= 0 && ms >= p.handAt) {
                        val k = inOut(span(ms, p.handAt, p.handAt + HANDOVER))
                        val from = spotOf(plan.actor.takeIf { it >= 0 } ?: restTurn); val to = spotOf(p.handTo)
                        return Triple(from + (to - from) * k, 0f, Offset(cx, cy))
                    }
                    return Triple(spotOf(plan.actor.takeIf { it >= 0 } ?: restTurn), 0f, Offset(cx, cy))
                }

                // The parts of the table that are many or large are functions of their own. In one piece with the rest they needed more than 256 registers, and there the tool that packs
                // the app (R8 of AGP 9.5.3) writes a wrong instruction: Android then refuses the whole page, and the app was gone as soon as Shades was opened. scripts/packed.py counts them.
                val seat: @Composable (Int) -> Unit = seat@{ s ->
                    val p = players.firstOrNull { it.int("seat") == s } ?: return@seat
                    val at = seatAt[s] ?: return@seat
                    val count = p.int("count", 0)
                    val open = cardsOf(p, "open")
                    val target = a != null && a.target < 0 && s in a.targets
                    val catchMe = s == catchable
                    val away = hereTop != null && s !in hereTop
                    val hold = if (s == restTurn) holdBy.getOrElse(s) { -1 } else -1
                    val words = (if (hold >= 0) "holding a card up, " else "") + "${nameAt(names, s)}, ${shapeNames[s % 6]}, ${if (count == 1) "1 card" else "$count cards"}" +
                        (if (open.isNotEmpty()) ", you know " + open.joinToString(" and ") { it.name } else "") +
                        (if (p.flag("last")) ", called last card" else "") + (if (catchMe) ", did not call last card" else "") +
                        (if (s == restTurn) ", playing now" else "") + t.presence(s).let { if (it.isEmpty()) "" else ", $it" }
                    val line = inLine(s); val wide = if (line) 2 * reachX else seatW; val high = if (line) lineH else seatH
                    // The cards I know lie open: beside the number where the seat is wide; with many at the table below the name; on a low table in place of the name, whose sign stands in the number.
                    val beside = signed && !low
                    val chip = when { catchMe -> "Did not call"; p.flag("last") && (open.isEmpty() || beside) -> "Last card"; else -> null }
                    val laid = if (chip != null && !beside) emptyList() else open.takeLast(3)
                    val mini = when { beside -> minOf(fanH * 0.42f, 32f); low -> if (signed) 14f else 12.5f; else -> ((cy - cardW * 0.75f - seatsBottom - 6f) / 1.875f).coerceIn(14f, 22f) }
                    val step = if (beside || signed) mini * 0.55f else minOf(mini * 0.875f, (seatW - mini * 1.25f) / 2f)
                    val under = when { low -> 0f; chip != null -> 3f + wordHigh; laid.isNotEmpty() && !beside -> 3f + mini * 1.875f; else -> 0f } // on the free cloth below the name
                    val stands = Modifier.offset((at.x - wide / 2).dp, (at.y - high / 2).dp).size(wide.dp, (high + under).dp).graphicsLayer { alpha = if (away) 0.5f else 1f }
                            .then(if (s == restTurn) Modifier.drawBehind {
                                val half = (if (n > 3) wide / 2 - 2.5f else minOf(wide / 2 - 4f, at.x - 34f, W - 34f - at.x)).dp.toPx(); val tl = Offset(size.width / 2 - half, 0f); val area = Size(2 * half, size.height); val round = CornerRadius(14.dp.toPx())
                                drawRoundRect(on.copy(alpha = 0.13f), tl, area, round); drawRoundRect(on.copy(alpha = 0.85f), tl, area, round, Stroke(2.dp.toPx()))
                            } else Modifier) // whose turn it is, seen from afar
                            .then(
                                if (target) Modifier.clip(Shape.m).background(on.copy(alpha = 0.16f)).border(2.dp, on, Shape.m).clickable(role = Role.Button, onClickLabel = "Choose") { chooseSeat(s) }
                                else if (catchMe && !busy) Modifier.clickable(role = Role.Button, onClickLabel = "Catch") { send(action("catch") { put("seat", s) }) }
                                else Modifier,
                            )
                            .clearAndSetSemantics {
                                contentDescription = if (target) "Choose ${nameAt(names, s)}. $words" else words
                                if (target) { role = Role.Button; onClick { chooseSeat(s); true } }
                                else if (catchMe && !busy) { role = Role.Button; onClick { send(action("catch") { put("seat", s) }); true } }
                            }
                    val known: @Composable BoxScope.(Float, Float) -> Unit = { right, up ->
                            // Glassy while the ray passes.
                            laid.forEachIndexed { k, card ->
                                val fresh = card.id in (opened[s] ?: emptySet())
                                val ray = plan.rays.lastOrNull { it.to == s }
                                CardFace(card, mini.dp, Modifier.align(Alignment.BottomEnd).offset((-right - k * step).dp, (-up).dp).graphicsLayer {
                                    val ms = reel.ms
                                    rotationZ = 8f - k * 5f
                                    if (fresh && ray != null && ms != REST && !still) {
                                        val turnOver = span(ms, ray.at + SWEEP + GLASS, ray.at + SWEEP + GLASS + TURN_OVER)
                                        alpha = if (ms < ray.at + SWEEP + GLASS) 0f else 1f
                                        scaleX = abs(cos(PI.toFloat() * (1f - turnOver) / 2f)).coerceAtLeast(0.05f) * 1.25f
                                        scaleY = 1.25f
                                    } else { scaleX = 1.25f; scaleY = 1.25f }
                                    shadowElevation = 3.dp.toPx(); shape = SMALL_CARD; clip = false
                                }, glass = {
                                    val ms = reel.ms
                                    if (fresh && ray != null && ms != REST) 1f - span(ms, ray.at + SWEEP + GLASS + TURN_OVER, ray.at + SWEEP + GLASS + TURN_OVER + 500) else 0f
                                })
                            }
                    }
                    val lift by animateFloatAsState(if (low && hold >= 0) 1f else 0f, if (still) snap() else tween(160), label = "held up") // without a fan the number rises when they hold a card up
                    // Ten cards and more: both digits have to find room beside the sign, so both are a little smaller where the seats are narrow. A digit takes 1.08 of its height.
                    val figures = if (count > 9) 2 else 1; val pad = if (signed) 9f else if (figures == 2) 4f else 5f; val mark = if (figures == 2) 13f else 16f; val gap = if (figures == 2) 2f else 3f
                    val digit = (fanH * 0.36f).coerceIn(15f, 26f).let { if (signed) it else minOf(it, (seatW - 5f - mark - gap - 2 * pad) / (figures * 1.08f)) }
                    val number: @Composable (Modifier) -> Unit = { m ->
                            // How many are left, large over the fan: the fewer the better, and one step before the end it stands in gold.
                            val left = Points(count, 0, Stuff.CARD, near = count == 1, less = true)
                            val tally = tallyOf(s, left, on)
                            val lastOne by remember(tally) { derivedStateOf { tally.value.value == 1f } } // the gold comes with the number
                            val flights = LocalFlights.current; val ink = if (lastOne) Color.Black else c.text
                            Box(m.onGloballyPositioned { flights?.posts?.put(s, it) }.graphicsLayer { translationY = -4.dp.toPx() * lift }.clip(Shape.full).background(if (lastOne) glowNow else c.surface).padding(horizontal = pad.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(gap.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (!signed) SeatFace(accounts.getOrElse(s) { "" }, Modifier.size(mark.dp).then(if (s == restTurn) Modifier.border(1.5.dp, c.text, Shape.full) else Modifier), s)
                                    ScoreNumber(left, tally, ink, digit.dp, lit = ink)
                                }
                            }
                    }
                    val badge: @Composable (Modifier, Float) -> Unit = { m, most -> if (chip != null) Whole(chip, Type.meta, m.widthIn(max = most.dp).clip(Shape.full).background(if (catchMe) c.warn else c.surface).padding(horizontal = 5.dp), if (catchMe) c.onInk else c.text) }
                    // In the line above the piles the name gives way, never the number.
                    val nameMost = if (!line) nameW else minOf(nameW, wide - 50f - figures * digit * 1.08f - (if (chip != null) 58f else 0f) - if (laid.isEmpty()) 0f else 26f + (laid.size - 1) * step).coerceAtLeast(40f)
                    val who: @Composable () -> Unit = {
                            if (signed) SeatFace(accounts.getOrElse(s) { "" }, Modifier.size(20.dp).then(if (s == restTurn) Modifier.border(2.dp, on, Shape.full) else Modifier), s)
                            Whole(nameAt(names, s) + t.presence(s).let { if (it.isEmpty()) "" else " · $it" }, named, Modifier.widthIn(max = nameMost.dp), on)
                    }
                    if (line) Row(stands, Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                        who(); number(Modifier); badge(Modifier, 72f)
                        if (laid.isNotEmpty()) Box(Modifier.size((20f + (laid.size - 1) * step).dp, fanH.dp)) { known(4f, 2f) }
                    } else Column(stands, horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.fillMaxWidth().height(fanH.dp)) {
                            if (!low) Fan(s, count, fanH, reel, plan, still, hold)
                            if (beside) known(maxOf(mini * 0.125f + 2f, seatW / 2 - 20f - mini * 1.125f - (laid.size - 1) * step), mini * 0.1875f + 1f) else if (low && signed) known(4f, 2f)
                            if (low) Row(Modifier.align(Alignment.Center), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { number(Modifier); if (signed) badge(Modifier, seatW - 42f) }
                            else number(Modifier.align(Alignment.Center))
                        }
                        val unseen by remember(plan, s, still) { derivedStateOf { !still && reel.ms != REST && plan.rays.any { it.to == s && reel.ms < it.at + SWEEP + GLASS } } } // until the ray has passed the name stays
                        val row: @Composable () -> Unit = { Box(Modifier.requiredSize((mini * 1.25f + (laid.size - 1) * step).dp, (mini * 1.875f).dp)) { known(mini * 0.125f, mini * 0.1875f) } }
                        Row(Modifier.height(nameH.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { if (!low || signed) who() else if (chip != null) badge(Modifier, seatW) else if (laid.isNotEmpty() && !unseen) row() else who() }
                        if (under > 0f) Box(Modifier.padding(top = 3.dp)) { if (chip != null) badge(Modifier, seatW) else row() }
                    }
                }
                val density = LocalDensity.current
                val flying: @Composable (Flight) -> Unit = { f ->
                    val from = if (f.from == me && f.kind == Fly.PLAY && launch.value.isSpecified) launch.value else place(f.from)
                    val to = place(f.to)
                    val faceUp = f.card != null
                    val small = 0.32f
                    val handScale = cwH / cardW
                    Box(Modifier.offset { IntOffset(with(density) { (from.x - cardW / 2).dp.roundToPx() }, with(density) { (from.y - cardW * 0.75f).dp.roundToPx() }) }.clearAndSetSemantics { }.graphicsLayer {
                        val ms = reel.ms
                        val x = if (ms == REST) 1f else span(ms, f.at, f.at + f.ms)
                        alpha = if (ms == REST || x <= 0f || x >= 1f) 0f else 1f
                        val e = inOut(x)
                        translationX = ((to.x - from.x) * e).dp.toPx()
                        translationY = ((to.y - from.y) * e - sin(PI.toFloat() * x) * f.arc).dp.toPx()
                        rotationZ = f.turn * e + (if (f.kind == Fly.GATHER || f.kind == Fly.SHUFFLE) 0f else (1 - e) * 10f)
                        val s0 = if (f.from >= 0 && f.from != me) small else if (f.from == me) (if (launch.value == offerAt) offerW / cardW else handScale) else if (f.from == OFFERED) offerW / cardW else 1f
                        val s1 = if (f.to >= 0 && f.to != me) small else if (f.to == me) handScale else if (f.to == OFFERED) offerW / cardW else 1f
                        val lift = 1f + 0.12f * sin(PI.toFloat() * x) // nearer the lamp half way: bigger
                        val sc = (s0 + (s1 - s0) * e) * lift
                        scaleX = sc * (if (faceUp && f.kind != Fly.KEEP && !(f.kind == Fly.PLAY && f.from == me)) abs(cos(PI.toFloat() * minOf(1f, x * 1.3f))).coerceAtLeast(0.02f) else 1f); scaleY = sc
                        shadowElevation = (4f + 10f * sin(PI.toFloat() * x)).dp.toPx(); shape = CARD_EDGE; clip = false
                    }) {
                        val face = f.card
                        // What I play and what I keep has shown its face all along; every other card turns over on its way.
                        val turnAt = if (f.kind == Fly.KEEP || f.kind == Fly.PLAY && f.from == me) -1f else 0.5f / 1.3f
                        CardBack(cardW.dp, Modifier.graphicsLayer { val ms = reel.ms; val x = if (ms == REST) 1f else span(ms, f.at, f.at + f.ms); alpha = if (face != null && x > turnAt) 0f else 1f }, tied = f.kind == Fly.GIFT)
                        if (face != null) CardFace(face, cardW.dp, Modifier.graphicsLayer { val ms = reel.ms; val x = if (ms == REST) 1f else span(ms, f.at, f.at + f.ms); alpha = if (x > turnAt) 1f else 0f })
                    }
                }
                val colours: @Composable (Int) -> Unit = { wild ->
                    val wanted = (plays[wild]?.get("suits") as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }.orEmpty().sortedBy { suitIds.indexOf(it) }
                    val bloom = remember(wild) { Animatable(if (still) 1f else 0f) }
                    LaunchedEffect(wild) { bloom.animateTo(1f, Motion.tie(still)) }
                    Box(Modifier.size(W.dp, tH.dp).background(Color.Black.copy(alpha = 0.35f)).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { choosing = null }.clearAndSetSemantics { })
                    val pw = ((W - 40f) / 2).coerceAtMost(220f); val ph = ((tH - 32f) / 2).coerceIn(48f, 132f); val my = tH / 2
                    wanted.forEachIndexed { k, colour ->
                        val sk = suitIds.indexOf(colour).coerceIn(0, 3)
                        val dx = if (k % 2 == 0) -1f else 1f; val dy = if (k < 2) -1f else 1f
                        val px = cx + dx * (pw / 2 + 4f); val py = my + dy * (ph / 2 + 4f)
                        Row(
                            Modifier.offset((px - pw / 2).dp, (py - ph / 2).dp).size(pw.dp, ph.dp).graphicsLayer {
                                val o = ((bloom.value - k * 0.08f) / 0.76f).coerceIn(0f, 1f)
                                scaleX = 0.5f + 0.5f * o; scaleY = scaleX; alpha = o.coerceIn(0f, 1f)
                                translationX = -dx * (1f - o.coerceIn(0f, 1f)) * (pw / 2).dp.toPx(); translationY = -dy * (1f - o.coerceIn(0f, 1f)) * (ph / 2).dp.toPx()
                                shadowElevation = 8.dp.toPx(); shape = Shape.m; clip = false
                            }.clip(Shape.m).background(dye.suit(sk)).border(2.dp, dye.edge, Shape.m).clickable(role = Role.Button) { play(wild, colour) }.padding(horizontal = 12.dp),
                            Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
                        ) {
                            Canvas(Modifier.size(24.dp)) { suitShape(sk, center, size.minDimension * 0.36f, dye.figure(sk)) }
                            Whole(suitName(colour), Type.title, color = dye.figure(sk), least = 0.5f)
                        }
                    }
                }

                // The camera: the table (not my hand, not my controls) leans towards a turning point.
                Box(Modifier.fillMaxSize().graphicsLayer {
                    val ms = reel.ms
                    val (_, lean, to) = light(ms)
                    val f = plan.focus.firstOrNull { ms != REST && ms >= it.at && ms < it.at + it.ms }
                    val push = if (f == null || still) 0f else lean * 0.05f
                    scaleX = 1f + push; scaleY = 1f + push
                    transformOrigin = TransformOrigin((to.x / W).coerceIn(0f, 1f), (to.y / H).coerceIn(0f, 1f))
                }) {
                    // The cloth, the lamp's pool of light and the dark of the room round it.
                    Box(Modifier.size(W.dp, tH.dp).clip(RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp)).cloth(cloth).testTag("table"))
                    Box(Modifier.size(W.dp, tH.dp).drawBehind {
                        val ms = reel.ms
                        val (spot, lean, _) = light(ms)
                        val sp = Offset(spot.x.dp.toPx(), spot.y.dp.toPx())
                        val up = if (plan.dealing && ms != REST) out3(span(ms, plan.lampUp, plan.lampUp + 700)) else 1f
                        val r = size.minDimension * 0.7f
                        drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.26f * up), inForce.copy(alpha = 0.10f * up), Color.Transparent), sp, r), r, sp)
                    })

                    // The thread round the piles: arrows the way the turn goes, turning over when the order reverses.
                    Box(Modifier.size(W.dp, tH.dp).drawWithCache {
                        val pcx = cx.dp.toPx(); val pcy = cy.dp.toPx()
                        val rx = reachX.dp.toPx(); val ry = reachY.dp.toPx()
                        val thread = Stroke(1.6f.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())))
                        val halo = Stroke(2.dp.toPx())
                        // The seam round the table: its thread is the colour that counts now, its stitches point the way the turn goes, and the sign of the colour stands in the corners.
                        val inset = 6.dp.toPx(); val tape = Stroke(11.dp.toPx())
                        val hem = Path().apply { addRoundRect(RoundRect(inset, inset, size.width - inset, size.height - inset, CornerRadius(20.dp.toPx()))) }
                        val along = PathMeasure().apply { setPath(hem, false) }
                        val count = (along.length / 12.5f.dp.toPx()).toInt().coerceAtLeast(8)
                        val spots = List(count) { along.getPosition(along.length * it / count) }
                        val ways = List(count) { i -> val w = along.getTangent(along.length * i / count); val o = spots[i] - Offset(size.width / 2, size.height / 2); if (o.x * w.y - o.y * w.x >= 0f) w else -w } // clockwise, however the outline is drawn
                        fun stitches(p: Path, lean: Float) = p.apply {
                            reset()
                            for (i in spots.indices) {
                                val f = ways[i] * (2.6f.dp.toPx() * lean); val side = Offset(-ways[i].y, ways[i].x) * 3.1f.dp.toPx(); val tip = spots[i] + f; val a = spots[i] - f - side; val b = spots[i] - f + side
                                moveTo(a.x, a.y); lineTo(tip.x, tip.y); lineTo(b.x, b.y)
                            }
                        }
                        val sewn = stitches(Path(), dir.toFloat()); val scratch = Path(); val wave = Path(); val rim = Stroke(13.5f.dp.toPx()); val yarn = Stroke(2.1f.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        val far = 18.dp.toPx(); val corners = listOf(Offset(far, far), Offset(size.width - far, far), Offset(far, size.height - far), Offset(size.width - far, size.height - far))
                        val heap = Offset(playedAt.x.dp.toPx(), playedAt.y.dp.toPx())
                        val reach = maxOf((heap - Offset.Zero).getDistance(), (heap - Offset(size.width, 0f)).getDistance(), (heap - Offset(0f, size.height)).getDistance(), (heap - Offset(size.width, size.height)).getDistance())
                        val lands = plan.flights.lastOrNull { it.kind == Fly.PLAY || it.kind == Fly.FLIP }?.let { it.at + it.ms } ?: -1L
                        fun DrawScope.seam(ms: Long) {
                            // The new colour runs out from the card that landed, the stitches turn over where they are: once, and no longer than the answer to a touch.
                            val dyed = if (ms == REST || lands < 0 || wasSuit == suit) 1f else span(ms, lands, lands + 420)
                            val turned = if (ms == REST || plan.reverseAt < 0) 1f else inOut(span(ms, plan.reverseAt, plan.reverseAt + 420))
                            val lean = dir * (2f * turned - 1f); val thread = if (turned >= 1f) sewn else stitches(scratch, lean)
                            fun DrawScope.hem(of: Int) {
                                drawPath(hem, dye.edge, style = rim); drawPath(hem, if (of >= 0) dye.suit(of) else c.text3, style = tape); drawPath(thread, dye.figure(of), style = yarn)
                                if (of >= 0) for (at in corners) { drawCircle(dye.edge, 13.dp.toPx(), at); drawCircle(dye.suit(of), 11.5f.dp.toPx(), at); suitShape(of, at, 6.4f.dp.toPx(), dye.figure(of)) }
                            }
                            if (dyed < 1f) { hem(wasSuit); wave.reset(); wave.addOval(Rect(heap, reach * dyed)); clipPath(wave) { hem(suit) } } else hem(suit)
                        }
                        onDrawBehind {
                            val ms = reel.ms
                            seam(ms)
                            drawOval(on.copy(alpha = 0.32f), Offset(pcx - rx, pcy - ry), Size(2 * rx, 2 * ry), style = thread)
                            val flip = if (ms != REST && plan.reverseAt >= 0) span(ms, plan.reverseAt, plan.reverseAt + 620) else 1f
                            val way = if (flip < 0.5f) -dir else dir
                            val grow = abs(cos(PI.toFloat() * flip))
                            val spin = if (ms != REST && plan.reverseAt >= 0 && !still) out3(flip) * PI.toFloat() else 0f
                            for (k in 0 until 4) { // large enough to be seen from an arm's length; the lower two only while they turn, for the words stand there
                                val seen = if (k > 1) 1f else sin(PI.toFloat() * flip.coerceIn(0f, 1f)); if (seen <= 0.01f) continue
                                val an = k * PI.toFloat() / 2 + PI.toFloat() / 4 + spin * way
                                val p = Offset(pcx + rx * cos(an), pcy + ry * sin(an))
                                val tng = Offset(-rx * sin(an), ry * cos(an)).let { it / it.getDistance() } * way.toFloat()
                                val nn = Offset(-tng.y, tng.x)
                                val s = 9.dp.toPx() * grow
                                drawLine(on.copy(alpha = seen), p, p - tng * s + nn * s * 0.8f, 3.dp.toPx(), StrokeCap.Round)
                                drawLine(on.copy(alpha = seen), p, p - tng * s - nn * s * 0.8f, 3.dp.toPx(), StrokeCap.Round)
                            }
                            val pc = Offset(playedAt.x.dp.toPx(), playedAt.y.dp.toPx())
                            // The colour that counts lies under the played pile, large and plain; a wild card is black, and here one sees what it asks for.
                            val r1 = cardW.dp.toPx() * 1.0f
                            val dyed = if (ms == REST || lands < 0 || wasSuit == suit) 1f else span(ms, lands, lands + 260)
                            if (dyed < 1f) drawCircle(if (wasSuit >= 0) dye.suit(wasSuit) else cloth, r1, pc)
                            if (dyed > 0f) drawCircle(inForce, r1 * out3(dyed), pc)
                            drawCircle(dye.edge, r1, pc, style = halo)
                            if (ms != REST && plan.floodAt >= 0 && plan.flood >= 0 && wasSuit != suit) {
                                val f = span(ms, plan.floodAt, plan.floodAt + 700)
                                if (f > 0f && f < 1f) drawCircle(dye.suit(plan.flood).copy(alpha = 0.45f * (1 - f)), size.maxDimension * out3(f), pc)
                            }
                            if (ms != REST && plan.lassoAt >= 0) {
                                val f = span(ms, plan.lassoAt, plan.lassoAt + 380)
                                val pa = place(plan.catcher).let { Offset(it.x.dp.toPx(), it.y.dp.toPx()) }; val pb = place(plan.target).let { Offset(it.x.dp.toPx(), it.y.dp.toPx()) }
                                if (f > 0f) drawLine(c.warn, pa, pa + (pb - pa) * out3(f), 3.dp.toPx(), StrokeCap.Round)
                            }
                        }
                    })

                    // The draw pile: a few backs with their shadow; touching it draws.
                    val pileTL = Offset(drawAt.x - cardW / 2, drawAt.y - cardW * 0.75f)
                    Box(Modifier.offset(pileTL.x.dp, pileTL.y.dp).graphicsLayer {
                        val ms = reel.ms
                        val k = if (plan.dealing && ms != REST && !still) out3(span(ms, 200, 600)) else 1f
                        alpha = k; scaleX = 1.25f - 0.25f * k; scaleY = scaleX
                    }) {
                        val layers = minOf(3, drawCount)
                        for (k in layers - 1 downTo 0) CardBack(cardW.dp, Modifier.offset((k * 1.5f).dp, (k * -1.5f).dp).graphicsLayer { shadowElevation = if (k == layers - 1) 6.dp.toPx() else 0f; shape = CARD_EDGE; clip = false })
                        val label = "Draw pile, $drawCount cards"
                        // Nobody has to draw: what does not fit is answered by the table itself. Whoever would rather draw than play touches the pile.
                        if (can("draw") && !busy && aim == null) Box(Modifier.size(cardW.dp, (cardW * 1.5f).dp).clickable(role = Role.Button, onClickLabel = "Draw instead") { reel.skip(); send(action("draw")) }.semantics { contentDescription = label })
                        else Box(Modifier.size(cardW.dp, (cardW * 1.5f).dp).semantics { contentDescription = label })
                    }
                    // The words under the piles only where the cloth has room for them: on a low table they would stand half behind my own cards.
                    val told = maxOf(drawAt.y, playedAt.y) + cardW * 0.78f + wordHigh + 2f <= tH - 12f
                    // Where the piles are small the number begins at the edge of its pile: in the middle of it, it would touch the words beside it.
                    val letters = LocalDensity.current.fontScale
                    if (told && offered == null && (!around || 34f * letters <= cardW * 2.1f - minOf(90f, 15f + 50f * letters) - 3f)) Say(if (mineNow && soon.isEmpty() && can("draw") && !busy) "or draw" else "$drawCount left", Type.meta, Modifier.offset((drawAt.x - if (around) cardW / 2 else 40f).dp, (drawAt.y + cardW * 0.78f).dp).width(80.dp).clearAndSetSemantics { }, on.copy(alpha = 0.85f), lines = 1, align = if (around) TextAlign.Start else TextAlign.Center)
                    // The played pile: the last cards at their own small angles, the top one on top.
                    Box(Modifier.offset((playedAt.x - cardW / 2).dp, (playedAt.y - cardW * 0.75f).dp)) {
                        val landing = plan.flights.lastOrNull { it.kind == Fly.PLAY || it.kind == Fly.FLIP }
                        pile.forEachIndexed { i, card ->
                            val isTop = i == pile.lastIndex
                            val angle = lean(card.id)
                            CardFace(card, cardW.dp, Modifier.graphicsLayer {
                                rotationZ = angle
                                if (isTop) { shadowElevation = 8.dp.toPx(); shape = CARD_EDGE; clip = false }
                                alpha = if (isTop && landing != null && reel.ms != REST && reel.ms < landing.at + landing.ms) 0f else 1f
                            }.then(if (isTop) Modifier.clearAndSetSemantics { contentDescription = "Top card: ${card.name}" } else Modifier.clearAndSetSemantics { }))
                        }
                    }
                    // On a patch of the cloth that hangs on the ring of the colour: the ring ends at it on both sides and does not run through the words.
                    val patchY = minOf(playedAt.y + cardW * 1.0f + 5f, tH - 12f - wordHigh - 2f).coerceAtLeast(playedAt.y + cardW * 0.78f - 1f)
                    if (told) Box(Modifier.offset((playedAt.x - 90f).dp, patchY.dp).width(180.dp), Alignment.Center) {
                        Row(Modifier.clip(Shape.full).background(cloth).padding(start = 2.dp, end = 10.dp, top = 1.dp, bottom = 1.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (suit >= 0) SuitMark(suit, 18.dp)
                            Whole("  ${suitName(shown.str("suit"))} · ${if (dir == 1) "clockwise" else "other way"}", Type.meta, color = on)
                        }
                    }

                    // The others: a face, a name and the real fan of their hand.
                    for (s in others) seat(s)

                    // The ray of the X-ray, from the one who played it across the hand it looks into.
                    if (plan.rays.isNotEmpty()) Box(Modifier.size(W.dp, H.dp).drawBehind {
                        val ms = reel.ms
                        if (ms == REST) return@drawBehind
                        for (r in plan.rays) {
                            if (ms < r.at || ms > r.at + SWEEP + GLASS) continue
                            val k = span(ms, r.at, r.at + SWEEP)
                            val fade = 1f - span(ms, r.at + SWEEP, r.at + SWEEP + GLASS)
                            val src = place(r.from).let { Offset(it.x.dp.toPx(), it.y.dp.toPx()) }
                            val dst = place(r.to)
                            val half = (if (r.to == me) W * 0.4f else seatW * 0.42f).dp.toPx()
                            val tip = Offset(dst.x.dp.toPx() - half + 2 * half * inOut(k), dst.y.dp.toPx())
                            val wedge = Path().apply { moveTo(src.x - 6.dp.toPx(), src.y); lineTo(src.x + 6.dp.toPx(), src.y); lineTo(tip.x + 14.dp.toPx(), tip.y); lineTo(tip.x - 14.dp.toPx(), tip.y); close() }
                            drawPath(wedge, Brush.linearGradient(listOf(Color.White.copy(alpha = 0.05f * fade), Color.White.copy(alpha = 0.42f * fade)), src, tip))
                            drawCircle(Color.White.copy(alpha = 0.55f * fade), 16.dp.toPx(), tip)
                            drawCircle(Color.White.copy(alpha = 0.9f * fade), 5.dp.toPx(), tip)
                        }
                    })

                    // The room darkens round the light; at the opening it is dark until the lamp comes up.
                    Box(Modifier.size(W.dp, tH.dp).drawBehind {
                        val ms = reel.ms
                        val (spot, lean, _) = light(ms)
                        val sp = Offset(spot.x.dp.toPx(), spot.y.dp.toPx())
                        val opening = if (plan.dealing && ms != REST) 1f - out3(span(ms, plan.lampUp, plan.lampUp + 700)) else 0f
                        val dark = (0.12f + 0.3f * lean + 0.6f * opening).coerceAtMost(0.9f)
                        val r = size.maxDimension * 0.75f
                        drawRect(Brush.radialGradient(listOf(Color.Transparent, Color.Black.copy(alpha = dark * 0.5f), Color.Black.copy(alpha = dark)), sp, r))
                    })

                    // Words and signs over the seats.
                    for (st in plan.stamps) {
                        val where = if (st.seat == me) Offset(W / 2, tH - 30f) else place(st.seat).takeIf { st.seat >= 0 } ?: continue
                        Stamp(reel, st, where, when (st.tone) { 0 -> c.danger; 2 -> c.success; 3 -> c.warn; else -> c.ink })
                    }
                }

                // My hand, fanned at my edge.
                if (me >= 0) Hand(
                    if (offered == null) hand else hand.filter { it.id != offered.id }, nothing, if (mineNow && !busy) plays.keys else emptySet(), aim?.takeIf { it.target >= 0 }?.gives?.toSet(), drawn, mineNow, sent, { knownBy(it) }, names,
                    reel, plan, me, W, tH, handH, cwH, launch, still,
                ) { use(it) }

                // The card that came from the pile and fits.
                if (offered != null && choosing == null) Offered(offered, offerAt, offerW, t, reel, plan, still, sent == offered.id, !busy) { launch.value = offerAt; use(offered) }

                // Everything that flies in this act, over the table and my hand.
                for (f in plan.flights) flying(f)

                // A wild card: the four colours open round the played pile, and the chosen one is played.
                val wild = choosing
                if (wild != null) colours(wild)
                if (first && !over && !(plan.dealing && reel.playing)) ShadesFirst(W, tH, onFirst)
            }
        }
    })
}

/** What the act on screen did, in one sentence. Only what the view shows is said. */
private fun told(act: Table, names: List<String>, me: Int): String? {
    val list = act.events.orEmpty().mapNotNull { e ->
        val who = nameAt(names, e.seat)
        val them = within(nameAt(names, e.d.int("target")))
        when (e.type) {
            "play" -> e.d.obj("card")?.let { "$who played ${PlayCard(it).name}." + if (it.str("suit") == "") " The colour is ${suitName(e.d.str("suit"))}." else "" }
            "draw" -> if (e.d.str("auto") == "time") (if (e.seat == me) "Your time was up: one card." else "$who took too long: one card.") else "$who drew a card."
            "pass" -> when (e.d.str("auto")) { "none", "time" -> null; else -> "$who kept it." }
            "last" -> "$who called: last card."
            "reverse" -> "The way round has turned."
            "penalty" -> "$who drew ${e.d.int("count")} and missed a turn."
            "catch" -> "$who caught $them: ${e.d.int("count")} cards."
            "reshuffle" -> "The pile was shuffled again."
            "forfeit" -> "$who left the game."
            "xray" -> when { e.seat == me -> "You see one card in ${nameAt(names, e.d.int("target"))}'s hand."; e.d.int("target") == me -> "$who saw one of your cards."; else -> "$who saw one card of $them." }
            "gift" -> if (e.seat == me) "You gave $them a card." else "$who gave $them a card."
            "trade" -> if (e.seat == me) "You traded hands with $them." else "$who traded hands with $them."
            else -> null
        }
    }
    return list.takeLast(2).joinToString(" ").ifEmpty { null }
}

/** The foot of the page: high enough for a thumb, whether a key lies there or not, so that nothing moves when one comes. */
private val FOOT = 56.dp

/**
 * What happens, in words. While somebody is down to the last card a large key lies over them: my own "Last card!", or "Catch". The seconds of the
 * turn stay in sight beside it. [back]: out of a choice.
 */
@Composable
private fun Foot(status: String, back: (() -> Unit)?, last: (() -> Unit)?, armed: Boolean, catch: Pair<String, () -> Unit>?) = Row(
    Modifier.fillMaxWidth().height(maxOf(FOOT * LocalDensity.current.fontScale.coerceIn(1f, 1.5f), statusHigh)), Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
) {
    val c = Ui.c
    Box(Modifier.weight(1f).fillMaxHeight(), Alignment.Center) {
        StatusLine(status)
        if (back == null && (last != null || catch != null)) Row(Modifier.fillMaxSize().padding(horizontal = CLOCK_SIDE * LocalDensity.current.fontScale.coerceIn(1f, 1.5f)).clip(Shape.m).background(c.bg), Arrangement.spacedBy(8.dp)) {
            if (catch != null) BigKey(catch.first, c.warn, c.onInk, null, Modifier.weight(1f), catch.second)
            if (last != null) BigKey("Last card!", if (armed) c.success else c.ink, if (armed) c.onSuccess else c.onInk, if (armed) "Called" else "Not called yet", Modifier.weight(1f), last)
        }
    }
    if (back != null) BigKey("Back", c.surface2, c.text, null, Modifier.width(96.dp), back)
}

@Composable
private fun BigKey(label: String, ground: Color, ink: Color, state: String?, modifier: Modifier, press: () -> Unit) {
    val still = Ui.still
    val come = remember { Animatable(if (still) 1f else 0.7f) }
    LaunchedEffect(Unit) { come.animateTo(1f, Motion.tie(still)) }
    Box(
        modifier.fillMaxHeight().graphicsLayer { scaleX = come.value; scaleY = come.value }.clip(Shape.m).background(ground)
            .clickable(role = Role.Button, onClick = press).semantics { if (state != null) stateDescription = state }.padding(horizontal = 10.dp),
        Alignment.Center,
    ) { Whole(label, Type.title.copy(textAlign = TextAlign.Center), color = ink, least = 0.5f, lines = 2) }
}

/** The drawn card that fits: a touch plays it. A thread round it runs out in the time that is left; then it goes into the hand by itself. */
@Composable
private fun Offered(card: PlayCard, at: Offset, wide: Float, t: Table, reel: Reel, plan: ShadesPlan, still: Boolean, sent: Boolean, enabled: Boolean, play: () -> Unit) {
    val c = Ui.c.cards
    val rest = remember(t.id, card.id) { Animatable(1f) }
    LaunchedEffect(t.rev, card.id) {
        val left = t.settlesIn - if (t.got > 0) (mono() - t.got).coerceAtLeast(0) else 0L
        if (t.settlesIn <= 0) return@LaunchedEffect // nobody is hurried
        rest.snapTo((left.toFloat() / Pace.OFFER).coerceIn(0f, 1f))
        if (left <= 0) return@LaunchedEffect
        if (!still) rest.animateTo(0f, tween(left.toInt(), easing = LinearEasing))
        else for (k in (left / 1000).toInt() downTo 0) { rest.snapTo(k * 1000f / Pace.OFFER); delay(1000) } // second by second, without a movement
    }
    val land = plan.flights.lastOrNull { it.to == OFFERED }?.let { it.at + it.ms } ?: 0L
    val lift = remember(card.id) { Animatable(0f) }
    LaunchedEffect(card.id, sent) { snapshotFlow { reel.ms }.first { it == REST || it >= land }; lift.animateTo(if (sent) 2f else 1f, Motion.snappy(still)) }
    val shown by remember(plan, card.id) { derivedStateOf { reel.ms == REST || reel.ms >= land } }
    Box(
        Modifier.offset((at.x - wide / 2 - 8f).dp, (at.y - wide * 0.75f - 8f).dp).size((wide + 16f).dp, (wide * 1.5f + 16f).dp).testTag("offered")
            .graphicsLayer { alpha = if (shown) 1f else 0f; translationY = -lift.value * 5.dp.toPx() }
            .drawWithCache {
                val round = Path().apply { addRoundRect(RoundRect(3.dp.toPx(), 3.dp.toPx(), size.width - 3.dp.toPx(), size.height - 3.dp.toPx(), CornerRadius(14.dp.toPx()))) }
                val along = PathMeasure().apply { setPath(round, false) }
                val left = Path(); val pen = Stroke(3.5f.dp.toPx(), cap = StrokeCap.Round)
                onDrawBehind {
                    drawPath(round, c.table); drawPath(round, c.onTable.copy(alpha = 0.3f), style = pen)
                    left.reset(); along.getSegment(0f, along.length * rest.value, left, true)
                    drawPath(left, c.onTable, style = pen)
                }
            }
            .clickable(enabled = enabled && shown, role = Role.Button, onClick = play)
            .clearAndSetSemantics { contentDescription = "${card.name}, just drawn, can be played"; role = Role.Button; if (enabled && shown) onClick("Play") { play(); true } },
        Alignment.Center,
    ) { CardFace(card, wide.dp) }
}

/** Somebody's hand, face down: one back for every card, fanned tighter the more there are; past a dozen the number says it. It is never wider than its seat: the number of the next one stays whole. */
@Composable
private fun Fan(seat: Int, count: Int, fanH: Float, reel: Reel, plan: ShadesPlan, still: Boolean, hold: Int = -1) {
    val back = Ui.c.cards.back
    Canvas(Modifier.fillMaxSize().clearAndSetSemantics { }) {
        val ms = reel.ms
        val held = plan.held(seat, count, ms)
        val n = held.coerceAtMost(12)
        // The whole fan stands above the name: its lowest corner, that of the card turned furthest, ends where the name begins. In a narrow seat the cards are smaller.
        val room = fanH.dp.toPx() * 0.7f; val ch = minOf(room, size.width * 0.72f); val cw = ch / 1.5f
        val o = Offset(size.width / 2, size.height - ch * 0.18f - 2.dp.toPx() - (room - ch) * 0.55f)
        // How far the outermost card may turn until its upper corner stands at the edge of the seat.
        val most = (asin(((size.width / 2 - 2.5f.dp.toPx()) / hypot(cw / 2, ch * 1.05f)).coerceIn(0f, 1f)) - atan2(cw / 2, ch * 1.05f)).coerceAtLeast(0f) * 360f / PI.toFloat()
        val spread = minOf(80f, 8f + held * 7f, most) // degrees the whole fan opens
        val step = if (n <= 1) 0f else spread / (n - 1)
        // The card that is about to leave rises out of the fan first.
        val leaving = if (ms == REST) null else plan.flights.firstOrNull { it.kind in LEAVE && it.from == seat && ms < it.at && ms >= it.at - 140 }
        val rise = if (leaving == null || still) 0f else span(ms, leaving.at - 140, leaving.at)
        for (i in 0 until n) {
            val a = if (n == 1) 0f else -spread / 2 + step * i
            // Live: the card they hold under their finger stands up out of the fan (which card, nobody sees).
            val up = if (i == n - 1) rise * ch * 0.25f else if (hold >= 0 && i == (n - 1 - hold * (n - 1) / maxOf(1, held - 1)).coerceIn(0, n - 1)) ch * 0.22f else 0f
            rotate(a, o) {
                val tl = Offset(o.x - cw / 2, o.y - ch * 1.05f - up)
                drawRoundRect(Color.Black.copy(alpha = 0.22f), tl + Offset(1.dp.toPx(), 1.5f.dp.toPx()), Size(cw, ch), CornerRadius(2.5f.dp.toPx()))
                drawRoundRect(back, tl, Size(cw, ch), CornerRadius(2.5f.dp.toPx()))
                drawRoundRect(Color.White.copy(alpha = 0.4f), tl, Size(cw, ch), CornerRadius(2.5f.dp.toPx()), style = Stroke(0.8f.dp.toPx()))
                drawCircle(MADDER.copy(alpha = 0.8f), cw * 0.16f, tl + Offset(cw / 2, ch / 2), style = Stroke(cw * 0.07f))
            }
        }
    }
}

/** A word or a sign that lands over a place with a little overshoot and fades. */
@Composable
private fun Stamp(reel: Reel, st: StampAt, where: Offset, color: Color) {
    val span = if (st.long) 1300L else 700L
    Box(Modifier.offset((where.x - 70f).dp, (where.y - 26f).dp).size(140.dp, 52.dp).clearAndSetSemantics { }.graphicsLayer {
        val ms = reel.ms
        val x = if (ms == REST) 1f else span(ms, st.at, st.at + span)
        alpha = if (x <= 0f || x >= 1f) 0f else (1f - ((x - 0.75f) / 0.25f).coerceIn(0f, 1f))
        val s = settle((x / 0.35f).coerceIn(0f, 1f))
        scaleX = 0.4f + 0.6f * s; scaleY = 0.4f + 0.6f * s
        rotationZ = -8f * (1 - s)
        transformOrigin = TransformOrigin.Center
    }, Alignment.Center) {
        if (st.word == null) Canvas(Modifier.size(44.dp)) {
            drawCircle(Color.White, size.minDimension / 2)
            drawCircle(color, size.minDimension * 0.36f, style = Stroke(4.dp.toPx()))
            drawLine(color, center + Offset(-size.width * 0.25f, size.height * 0.25f), center + Offset(size.width * 0.25f, -size.height * 0.25f), 4.dp.toPx(), StrokeCap.Round)
        } else Say(st.word, Type.titleSmall, Modifier.clip(Shape.full).background(color).padding(horizontal = 12.dp, vertical = 4.dp), Color.White, lines = 1)
    }
}

/**
 * My hand: one row fanned at my edge that never scrolls. Cards that may be played stand up; the one under the finger
 * rises and follows it; letting go plays it. New cards turn over when their flight lands. An eye: somebody knows that card.
 */
@Composable
private fun Hand(
    hand: List<PlayCard>, nothing: Boolean, ready: Set<Int>, gives: Set<Int>?, drawn: Int, mine: Boolean, sent: Int, knownBy: (Int) -> List<Int>, names: List<String>,
    reel: Reel, plan: ShadesPlan, me: Int, W: Float, top: Float, handH: Float, cw: Float, launch: androidx.compose.runtime.MutableState<Offset>, still: Boolean,
    use: (PlayCard) -> Unit,
) {
    val c = Ui.c
    val tap = haptics()
    val known = remember { HashSet<Int>() }
    val fresh = hand.filter { it.id !in known }.map { it.id }.let { if (known.isEmpty()) emptyList() else it }
    LaunchedEffect(hand.map { it.id }) { known.clear(); hand.forEach { known += it.id } }
    val n = hand.size
    val pad = 10f
    val step = if (n > 1) ((W - cw - 2 * pad) / (n - 1)).coerceIn(10f, cw * 0.9f) else 0f
    val wide = cw + step * (n - 1)
    val left0 = (W - wide) / 2
    val tappable = gives ?: ready
    var pressed by remember { mutableIntStateOf(-1) }
    TellOnChange("hold", pressed, true) // the others see a card of mine rise in my fan, never which
    val now by rememberUpdatedState(hand)
    val can by rememberUpdatedState(tappable)
    // The gesture is keyed on nothing, so a new hand or a room update never drops a card on its way: it reads the newest of these.
    val geo by rememberUpdatedState(floatArrayOf(left0, step, cw))
    val useNow by rememberUpdatedState(use)
    fun pick(x: Float): Int { var k = -1; for (i in now.indices) { val l = geo[0] + geo[1] * i; if (x >= l && x <= l + geo[2]) k = i }; return k }
    val planNow by rememberUpdatedState(plan)
    val handColor = c.cards.onTable
    // Nothing fits: the hand shakes its head, and a card comes. In the calm way the words alone say it.
    val shake = remember { Animatable(0f) }
    LaunchedEffect(nothing, n) {
        shake.snapTo(0f)
        if (!nothing || still) return@LaunchedEffect
        snapshotFlow { reel.ms }.first { it == REST || reel.current && reel.pace.handAt in 0..it }
        tap.play(Tap.PICK)
        shake.animateTo(1f, tween(800, easing = LinearEasing))
    }
    Box(
        Modifier.offset(0.dp, top.dp).size(W.dp, handH.dp).testTag("hand")
            .graphicsLayer { val x = shake.value; if (x > 0f && x < 1f) translationX = sin(x * 6 * PI.toFloat()) * (1 - x) * 12.dp.toPx() }
            .drawBehind {
                // My edge of the table: a ledge of shadow, and a thread lit when it is my turn.
                drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.28f), Color.Transparent), 0f, 18.dp.toPx()))
                if (mine) {
                    drawRect(Brush.verticalGradient(listOf(handColor.copy(alpha = 0.22f), Color.Transparent)))
                    drawLine(handColor, Offset(size.width * 0.06f, 4.dp.toPx()), Offset(size.width * 0.94f, 4.dp.toPx()), 4.dp.toPx(), StrokeCap.Round)
                }
            }
            .pointerInput(Unit) {
                val density = this
                awaitEachGesture {
                    val down = awaitFirstDown()
                    fun at(px: Float) = pick(with(density) { px.toDp().value }).takeIf { it >= 0 && now[it].id in can } ?: -1
                    var k = at(down.position.x)
                    pressed = k
                    if (k >= 0) tap.play(Tap.PICK)
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                        val nk = at(ch.position.x)
                        if (nk != k && nk >= 0) tap.play(Tap.PICK)
                        k = nk; pressed = k
                    }
                    pressed = -1
                    if (k >= 0 && k < now.size) { launch.value = Offset(geo[0] + geo[1] * k + geo[2] / 2, top + handH * 0.5f); useNow(now[k]) }
                }
            },
    ) {
        hand.forEachIndexed { i, card ->
            val canUse = card.id in tappable
            val mid = (n - 1) / 2f
            val bend = if (n <= 1) 0f else (i - mid) / maxOf(mid, 1f)
            val stand = remember(card.id) { Animatable(0f) }
            val goal = when { card.id == sent -> 2.4f; i == pressed -> 2f; canUse -> 1f; else -> 0f }
            LaunchedEffect(goal) { stand.animateTo(goal, Motion.snappy(still)) }
            val k = fresh.indexOf(card.id)
            val comes = remember(card.id) { if (k >= 0 && !still) fresh.size - k else 0 } // counted from the last: which of the cards that fly to me now this is
            val come = remember(card.id) { Animatable(if (comes > 0) 0f else 1f) }
            LaunchedEffect(card.id) {
                if (come.value >= 1f) return@LaunchedEffect
                snapshotFlow { Triple(reel.current && reel.act.rev == planNow.rev, planNow, reel.ms) }.first { (there, p, ms) ->
                    there && (ms == REST || ms >= p.flights.filter { it.to == me && it.kind in ARRIVE }.map { it.at + it.ms }.sorted().let { it.getOrElse(it.size - comes) { 0L } })
                }
                come.animateTo(1f, tween(220))
            }
            val seen = knownBy(card.id)
            val desc = card.name + (if (card.id == drawn) ", just drawn" else "") + (if (seen.isNotEmpty()) ", known to " + seen.joinToString(" and ") { within(nameAt(names, it)) } else "") +
                if (gives != null && canUse) ", can be given" else if (canUse) ", can be played" else ""
            Box(
                Modifier.offset((left0 + step * i).dp, 14.dp)
                    .graphicsLayer {
                        val ms = reel.ms
                        val dealt = if (ms != REST && plan.dealing) plan.flights.count { it.to == me && it.kind == Fly.DEAL && ms >= it.at + it.ms } else Int.MAX_VALUE
                        alpha = (if (i < dealt) 1f else 0f) * (if (comes > 0 && come.value <= 0f) 0f else 1f)
                        translationY = -stand.value * 9.dp.toPx() + bend * bend * 8.dp.toPx() - (1 - come.value) * 14.dp.toPx()
                        rotationZ = bend * 7f
                        scaleX = 1f + 0.05f * (stand.value - 1f).coerceIn(0f, 1f); scaleY = scaleX
                        cameraDistance = 12f * density
                        shadowElevation = (2f + 3f * stand.value).dp.toPx(); shape = CARD_EDGE; clip = false
                    }
                    .clearAndSetSemantics {
                        contentDescription = desc
                        if (canUse) onClick(if (gives != null) "Give" else "Play") { launch.value = Offset(left0 + step * i + cw / 2, top + handH * 0.5f); use(card); true }
                    },
            ) {
                CardFace(card, cw.dp)
                if (seen.isNotEmpty()) Canvas(Modifier.align(Alignment.TopEnd).offset((-3).dp, 3.dp).size(16.dp)) {
                    drawCircle(Color.White, size.minDimension / 2)
                    eye(center, size.minDimension * 0.36f, c.ink, Color.White, 1.4f.dp.toPx())
                }
                if (card.id == drawn) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 3.dp).size(18.dp, 3.dp).clip(Shape.full).background(c.ink))
            }
        }
    }
}

/** While somebody chooses a colour or a person for the card that is offered, the service is told: the five seconds do not end in the middle of the choice. */
@Composable
private fun ChoosingInPeace(t: Table, on: Boolean) {
    val tell = LocalTell.current
    val told = remember(t.rev) { booleanArrayOf(false) }
    LaunchedEffect(t.rev, on) {
        if (on) { told[0] = true; tell("pick", 1); delay(1100); tell("pick", 1) } // again: more than four signs in a second are dropped, and twice counts once
        else if (told[0]) { told[0] = false; tell("pick", 0) }
    }
}
