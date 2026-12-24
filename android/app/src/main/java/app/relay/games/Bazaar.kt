package app.relay.games

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.relay.R
import app.relay.ui.Ask
import app.relay.ui.Btn
import app.relay.ui.Button
import app.relay.ui.Chip
import app.relay.ui.Field
import app.relay.ui.IconBtn
import app.relay.ui.Dyed
import app.relay.ui.cloth
import app.relay.ui.Say
import app.relay.ui.Section
import app.relay.ui.Shape
import app.relay.ui.Sheet
import app.relay.ui.Type
import app.relay.ui.Ui
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import app.relay.ui.Tap
import app.relay.ui.haptics
import kotlin.math.PI
import app.relay.core.Room as Table

private const val SQUARES = 36
private const val BOARD_VERSION = 1

private class Place(o: JsonObject) {
    val index = o.int("index")
    val type = o.str("type")
    val name = o.str("name")
    val good = o.str("good")
    val colour = o.str("colour")
    val group = o.int("group")
    val price = o.int("price", 0)
    val rents = o.ints("rents")
    val buildCost = o.int("buildCost", 0)
    val mortgage = o.int("mortgage", 0)
    val amount = o.int("amount", 0)

    val short get() = when (type) {
        "start" -> "Start"
        "news" -> "News"
        "toll" -> "Toll"
        "customs" -> "Customs"
        "goCustoms" -> "Gate"
        "rest" -> "Rest"
        else -> "$price"
    }

    fun details(): List<String> = when (type) {
        "town" -> listOf(
            "$good · $colour colour",
            "Price $price coins",
            "Rent ${rents.getOrElse(0) { 0 }}, with 1 to 4 stalls ${rents.drop(1).take(4).joinToString(", ")}, with a warehouse ${rents.getOrElse(5) { 0 }}",
            "Building costs $buildCost · mortgage $mortgage",
        )
        "ferry" -> listOf("Price $price coins", "Rent by ferries owned: ${rents.joinToString(", ")}", "Mortgage $mortgage")
        "workshop" -> listOf("Price $price coins", "Rent is the dice total times ${rents.joinToString(" (one owned) or ")} (both owned)", "Mortgage $mortgage")
        "toll" -> listOf("Pay $amount coins to the bank.")
        "start" -> listOf("Collect 200 coins on passing.")
        "news" -> listOf("Draw a News card.")
        "customs" -> listOf("Just visiting, unless held here.")
        "goCustoms" -> listOf("Go to Customs.")
        else -> listOf("Nothing happens here.")
    }
}

/** The eight colours of the board; each also has its own pattern. */
private val districts = listOf(
    Color(0xFFB5653A), Color(0xFF1F8A8A), Color(0xFF9B4FB0), Color(0xFFA87B12),
    Color(0xFFC8402E), Color(0xFF8F8A14), Color(0xFF3F7D3A), Color(0xFF3B4690),
)

private fun DrawScope.district(group: Int, area: Rect) = clipRect(area.left, area.top, area.right, area.bottom) {
    drawRect(districts[group.coerceIn(0, 7)], area.topLeft, area.size)
    val mark = Color.White.copy(alpha = 0.7f)
    val gap = 6.dp.toPx()
    val w = 1.dp.toPx()
    val wide = (area.width / gap).toInt() + 1
    val tall = (area.height / gap).toInt() + 1
    fun at(x: Int, y: Int) = area.topLeft + Offset(x * gap, y * gap)
    if (group == 0) for (x in -tall..wide) drawLine(mark, at(x, tall), at(x + tall, 0), w)
    if (group == 2) for (x in -tall..wide) {
        drawLine(mark, at(x, tall), at(x + tall, 0), w)
        drawLine(mark, at(x, 0), at(x + tall, tall), w)
    }
    if (group == 6) {
        for (x in 0..wide) drawLine(mark, at(x, 0), at(x, tall), w)
        for (y in 0..tall) drawLine(mark, at(0, y), at(wide, y), w)
    }
    for (x in 0..wide) for (y in 0..tall) when (group) {
        1 -> drawCircle(mark, gap / 5, at(x, y) + Offset(gap / 2, gap / 2))
        4 -> {
            drawLine(mark, at(x, y), at(x, y) + Offset(gap / 2, gap / 2), w)
            drawLine(mark, at(x, y) + Offset(gap / 2, gap / 2), at(x + 1, y), w)
        }
        5 -> drawArc(mark, if (x % 2 == 0) 0f else 180f, 180f, false, at(x, y), Size(gap, gap / 2), style = Stroke(w))
        7 -> drawCircle(mark, gap / 3, at(x, y) + Offset(gap / 2, gap / 2), style = Stroke(w))
    }
}

private fun cellOf(i: Int): Pair<Int, Int> = when {
    i <= 9 -> 9 - i to 9
    i <= 18 -> 0 to 18 - i
    i <= 27 -> i - 18 to 0
    else -> 9 to i - 27
}

private fun lotWords(places: List<Place>, squares: List<Int>, coins: Int) =
    (squares.mapNotNull { places.getOrNull(it)?.name } + if (coins > 0) listOf("$coins coins") else emptyList()).joinToString(", ").ifEmpty { "nothing" }

// ---- the timing of one act

private const val BANK = -1

private class Walk(val seat: Int, val squares: IntArray, val at: Long, val step: Long, val fly: Boolean) { val end get() = at + if (fly) 620 else step * (squares.size - 1) }
private class Coins(val from: Int, val to: Int, val at: Long, val amount: Int)
private class Word(val text: String, val seat: Int, val square: Int, val at: Long, val good: Boolean)
private class Lot(val kind: Int, val square: Int, val at: Long, val seat: Int) // kind: 0 claim, 1 rise, 2 sink, 3 veil, 4 unveil

private class BazaarPlan(t: Table) {
    var length = 0L
    var rollAt = -1L; var dice = intArrayOf(0, 0)
    val walks = ArrayList<Walk>(); val coins = ArrayList<Coins>(); val marks = ArrayList<Word>(); val lots = ArrayList<Lot>()
    val beats = ArrayList<Beat>()
    var newsAt = -1L; var newsText = ""; var barsAt = -1L; var liftAt = -1L; var jailed = -1
    var auctionAt = -1L; var auctionSquare = -1; var brokeAt = -1L; var broke = -1; var winAt = -1L; var winner = -1; var roundAt = -1L; var round = 0

    init {
        val me = t.you
        var x = 0L
        fun pay(from: Int, to: Int, amount: Int, at: Long) {
            if (amount <= 0) return
            coins += Coins(from, to, at, amount)
            for (k in 0 until 4) beats += Beat(at + 300 + k * 45, R.raw.bead, 1.8f + 0.08f * k, 0.3f)
            if (from >= 0) marks += Word("-$amount", from, -1, at, false)
            if (to >= 0) marks += Word("+$amount", to, -1, at + 330, true)
        }
        for (e in t.events.orEmpty()) {
            val d = e.d
            when (e.type) {
                "roll" -> { rollAt = x; d.ints("dice").let { if (it.size == 2) dice = intArrayOf(it[0], it[1]) }; beats += Beat(x, R.raw.dice); x += 420 }
                "move" -> {
                    val from = d.int("from"); val to = d.int("to")
                    val forward = (to - from + SQUARES) % SQUARES
                    val back = forward == SQUARES - 3 // the only step backwards is three squares
                    val n = if (back) 3 else forward
                    val fly = n > 12 || t.events.orEmpty().any { it.type == "customs" && it.seat == e.seat } && to == 9
                    val start = (x - 80).coerceAtLeast(0)
                    val list = if (fly) intArrayOf(from, to) else IntArray(n + 1) { k -> (from + (if (back) -k else k) + SQUARES) % SQUARES }
                    val step = if (fly) 620L else (700L / n.coerceAtLeast(1)).coerceIn(60L, 110L)
                    val w = Walk(e.seat, list, start, step, fly)
                    walks += w
                    if (!fly) for (k in 1 until list.size) beats += Beat(start + k * step, R.raw.bead, 1.1f + 0.02f * k, if (k == list.size - 1) 0.5f else 0.22f)
                    x = w.end
                }
                "collect" -> { pay(BANK, e.seat, d.int("amount"), x); if (e.seat == me) beats += Beat(x + 360, R.raw.pluck, 1.5f, 0.5f); x += 420 }
                "rent", "toll", "newsPay", "holdFee", "debtPaid" -> { pay(e.seat, d.int("to"), d.int("amount"), x); x += 440 }
                "debt" -> { marks += Word("Owes ${d.int("amount")}", e.seat, -1, x, false); x += 300 }
                "buy" -> { pay(e.seat, BANK, d.int("price"), x); lots += Lot(0, d.int("square"), x + 260, e.seat); beats += Beat(x + 300, R.raw.pluck, 1.33f, 0.6f, if (e.seat == me) Tap.LOCK else null); x += 520 }
                "decline", "auctionStart" -> { if (auctionAt < 0) { auctionAt = x; auctionSquare = d.int("square"); beats += Beat(x, R.raw.pluck, 0.75f, 0.5f) }; x += 300 }
                "bid" -> { marks += Word("${d.int("amount")}", e.seat, -1, x, true); beats += Beat(x, R.raw.bead, 1.5f, 0.35f); x += 260 }
                "auctionPass" -> x += 100
                "auctionEnd" -> {
                    val w = d.int("winner")
                    if (w >= 0) { pay(w, BANK, d.int("price"), x); lots += Lot(0, d.int("square"), x + 260, w); beats += Beat(x + 300, R.raw.pluck, 1.33f, 0.6f) }
                    else marks += Word("Not sold", -1, d.int("square"), x, false)
                    x += 520
                }
                "news" -> { newsAt = x; newsText = d.str("text"); beats += Beat(x, R.raw.pluck, 2f, 0.4f); x += 680 }
                "customs" -> { barsAt = x; jailed = e.seat; beats += Beat(x + 200, R.raw.bead, 0.5f, 0.9f, if (e.seat == me) Tap.ERROR else null); x += 460 }
                "released" -> { liftAt = x; jailed = e.seat; if (d.str("how") == "paid") pay(e.seat, BANK, d.int("amount"), x); beats += Beat(x, R.raw.pluck, 1.5f, 0.5f); x += 380 }
                "build" -> { lots += Lot(1, d.int("square"), x, e.seat); beats += Beat(x + 200, R.raw.bead, 1.2f, 0.6f); x += 420 }
                "sellBuilding" -> { lots += Lot(2, d.int("square"), x, e.seat); pay(BANK, e.seat, d.int("refund"), x + 200); x += 460 }
                "mortgage" -> { lots += Lot(3, d.int("square"), x, e.seat); pay(BANK, e.seat, d.int("value"), x + 200); x += 460 }
                "redeem" -> { lots += Lot(4, d.int("square"), x, e.seat); pay(e.seat, BANK, d.int("cost"), x); x += 460 }
                "tradeDone" -> {
                    val from = d.int("from"); val to = d.int("to")
                    d.ints("giveSquares").forEach { lots += Lot(0, it, x + 200, to) }
                    d.ints("wantSquares").forEach { lots += Lot(0, it, x + 200, from) }
                    pay(from, to, d.int("giveCoins"), x); pay(to, from, d.int("wantCoins"), x)
                    beats += Beat(x + 300, R.raw.pluck, 1.12f, 0.6f); x += 620
                }
                "bankrupt" -> { brokeAt = x; broke = e.seat; marks += Word("Bankrupt", e.seat, -1, x, false); beats += Beat(x, R.raw.ended, 0.8f, 0.7f); x += 720 }
                "round" -> { roundAt = x; round = d.int("round") }
                "gameOver" -> {
                    winAt = x; winner = t.game?.obj("result")?.int("winner") ?: -1
                    beats += Beat(x, if (winner == me) R.raw.won else R.raw.ended, tap = if (winner == me) Tap.LOCK else null)
                    x += 1300
                }
            }
        }
        length = x
    }

    /** The square a seat's piece shows at [ms], or -1 when no walk of this act moves it. */
    fun square(seat: Int, ms: Long): Int {
        var last = -1
        for (w in walks) {
            if (w.seat != seat) continue
            if (ms < w.at) return if (last >= 0) last else w.squares[0]
            if (ms < w.end) return -2
            last = w.squares[w.squares.size - 1]
        }
        return last
    }
}

fun bazaarScript(t: Table): Script = BazaarPlan(t).let { Script(it.length, it.beats) }

/** Small drawings for the squares that are not lots: a word would not fit on a phone. */
private fun DrawScope.sign(type: String, at: Offset, s: Float, ink: Color) {
    val w = s * 0.09f
    when (type) {
        "start" -> { drawLine(ink, at + Offset(s * 0.5f, 0f), at - Offset(s * 0.45f, 0f), w * 1.3f, StrokeCap.Round); drawLine(ink, at - Offset(s * 0.45f, 0f), at - Offset(s * 0.1f, s * 0.32f), w * 1.3f, StrokeCap.Round); drawLine(ink, at - Offset(s * 0.45f, 0f), at - Offset(s * 0.1f, -s * 0.32f), w * 1.3f, StrokeCap.Round) }
        "news" -> { drawRoundRect(ink, at - Offset(s * 0.32f, s * 0.4f), Size(s * 0.64f, s * 0.8f), CornerRadius(s * 0.06f), style = Stroke(w)); for (k in 0..2) drawLine(ink, at + Offset(-s * 0.18f, -s * 0.16f + k * s * 0.17f), at + Offset(s * 0.18f, -s * 0.16f + k * s * 0.17f), w * 0.8f) }
        "toll" -> { drawCircle(ink, s * 0.36f, at, style = Stroke(w)); drawCircle(ink, s * 0.16f, at) }
        "customs" -> { drawRect(ink, at - Offset(s * 0.4f, s * 0.4f), Size(s * 0.8f, s * 0.8f), style = Stroke(w)); for (k in -1..1) drawLine(ink, at + Offset(k * s * 0.2f, -s * 0.4f), at + Offset(k * s * 0.2f, s * 0.4f), w) }
        "goCustoms" -> { drawCircle(ink, s * 0.38f, at, style = Stroke(w)); drawLine(ink, at + Offset(-s * 0.27f, s * 0.27f), at + Offset(s * 0.27f, -s * 0.27f), w) }
        "rest" -> { drawArc(ink, 180f, 180f, true, at - Offset(s * 0.4f, s * 0.3f), Size(s * 0.8f, s * 0.8f)); drawLine(ink, at + Offset(0f, s * 0.1f), at + Offset(0f, s * 0.45f), w) }
        "ferry" -> { val p = Path().apply { moveTo(at.x - s * 0.45f, at.y + s * 0.05f); lineTo(at.x + s * 0.45f, at.y + s * 0.05f); lineTo(at.x + s * 0.3f, at.y + s * 0.32f); lineTo(at.x - s * 0.3f, at.y + s * 0.32f); close() }; drawPath(p, ink); drawLine(ink, at + Offset(0f, s * 0.05f), at + Offset(0f, -s * 0.42f), w); drawLine(ink, at + Offset(0f, -s * 0.42f), at + Offset(s * 0.26f, -s * 0.1f), w) }
        "workshop" -> { drawCircle(ink, s * 0.3f, at, style = Stroke(w * 1.6f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(s * 0.12f, s * 0.08f)))); drawCircle(ink, s * 0.12f, at) }
    }
}

private val COIN = Color(0xFFD8A13A)
private val COIN_RIM = Color(0xFF8A5A10)

@Composable
fun Bazaar(t: Table, names: List<String>, busy: Boolean, send: (JsonObject) -> Unit, header: @Composable () -> Unit) {
    val game = t.game ?: return
    val context = LocalContext.current
    val places = remember {
        Json.parseToJsonElement(context.assets.open("santhai-board.json").bufferedReader().use { it.readText() }).jsonObject.objs("squares").map(::Place)
    }
    if (game.int("boardVersion") != BOARD_VERSION || places.size != SQUARES) {
        Say("This game uses a newer board. Update the app to see it.", Type.body, Modifier.padding(24.dp))
        return
    }
    val reel = reelFor(t)
    val act = reel.act
    val shown = act.game ?: game
    val plan = remember(act.id, act.rev) { BazaarPlan(act) }
    val players = game.objs("players")
    val shownPlayers = shown.objs("players")
    val lots = game.objs("lots")
    val shownLots = shown.objs("lots")
    val legal = game.objs("legal")
    val events = t.events.orEmpty()
    val me = t.you
    val turn = game.int("turn")
    val roller = shown.int("roller")
    val phase = game.str("phase")
    val c = Ui.c
    val tap = haptics()

    var looking by remember { mutableStateOf<Int?>(null) }
    var trading by remember(t.rev) { mutableStateOf(false) }
    var broke by remember(t.rev) { mutableStateOf(false) }
    fun go(a: JsonObject) { reel.skip(); if (a.str("type") == "roll") tap.play(Tap.START); send(a) }

    fun lot(square: Int) = lots.firstOrNull { it.int("square") == square }
    fun lotState(x: JsonObject): String {
        val level = x.int("build", 0)
        return listOf(
            if (x.flag("mortgaged")) "Mortgaged" else "",
            if (level == 5) "Warehouse" else if (level == 1) "1 stall" else if (level > 1) "$level stalls" else "",
        ).filter { it.isNotEmpty() }.joinToString(" · ")
    }
    // What the drawing reads, laid out once per table: owner, level and mortgage by square.
    val owner = remember(shownLots) { IntArray(SQUARES) { -1 }.also { a -> shownLots.forEach { a[it.int("square").coerceIn(0, SQUARES - 1)] = it.int("owner") } } }
    val level = remember(shownLots) { IntArray(SQUARES).also { a -> shownLots.forEach { a[it.int("square").coerceIn(0, SQUARES - 1)] = it.int("build", 0) } } }
    val pledged = remember(shownLots) { BooleanArray(SQUARES).also { a -> shownLots.forEach { a[it.int("square").coerceIn(0, SQUARES - 1)] = it.flag("mortgaged") } } }
    val pos = remember(shownPlayers) { shownPlayers.map { if (it.flag("out")) -1 else it.int("pos") }.toIntArray() }
    val held = remember(shownPlayers) { shownPlayers.map { it.flag("held") }.toBooleanArray() }
    val measurer = rememberTextMeasurer(16)
    val markStyle = Type.captionBold
    val markText = remember(plan) { plan.marks.map { measurer.measure(it.text, markStyle) } }

    TableLayout(header = header, board = {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val cell = maxWidth / 10
            val density = LocalDensity.current
            // Board words keep their size when the phone's text is made larger: the squares cannot grow.
            val tiny = with(density) { (cell * 0.36f).coerceIn(11.dp, 16.dp).toSp() }
            val colors = (0..5).map { seatColor(it) }
            places.forEach { p ->
                val (col, row) = cellOf(p.index)
                val o = lot(p.index)?.int("owner") ?: -1
                val here = players.filter { !it.flag("out") && it.int("pos") == p.index }.map { it.int("seat") }
                val spoken = listOf(
                    p.name,
                    if (p.type == "town" || p.type == "ferry" || p.type == "workshop") "price ${p.price}" else "",
                    if (o >= 0) "owned by ${within(nameAt(names, o))}" else "",
                    lot(p.index)?.let(::lotState) ?: "",
                    here.joinToString(" and ") { "${nameAt(names, it)} here" },
                ).filter { it.isNotEmpty() }.joinToString(", ")
                Box(
                    Modifier.offset(cell * col, cell * row).size(cell).padding(0.75.dp).clip(RoundedCornerShape(4.dp)).background(c.surface)
                        .clickable(role = Role.Button) { looking = p.index }
                        .clearAndSetSemantics { contentDescription = spoken; onClick("Details") { looking = p.index; true } },
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        val w = size.width
                        val band = w * 0.28f
                        val area = when {
                            row == 9 && col in 1..8 -> Rect(0f, 0f, w, band)
                            row == 0 && col in 1..8 -> Rect(0f, w - band, w, w)
                            col == 0 -> Rect(w - band, 0f, w, w)
                            else -> Rect(0f, 0f, band, w)
                        }
                        if (p.type == "town") district(p.group, area)
                        val corner = p.index % 9 == 0
                        if (p.type != "town") sign(p.type, Offset(w / 2, if (corner) w / 2 else w * 0.42f), if (corner) w * 0.62f else w * 0.5f, c.text2)
                    }
                    if (p.type == "town" || p.type == "ferry" || p.type == "workshop") Text(
                        if (cell >= 64.dp) "${p.name}\n${p.price}" else "${p.price}",
                        Modifier.align(if (row == 9) Alignment.BottomCenter else if (row == 0) Alignment.TopCenter else Alignment.Center).padding(horizontal = 1.dp, vertical = 2.dp),
                        color = c.text, style = Type.labelSmall.copy(fontSize = tiny, lineHeight = tiny * 1.1f), textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Clip,
                    )
                }
            }
            Dyed(gameDye("santhai")) { val on = Ui.dye.onCloth; Column(
                Modifier.offset(cell, cell).size(cell * 8).padding(3.dp).clip(Shape.m).cloth(Ui.dye.cloth).verticalScroll(rememberScrollState()).padding(10.dp),
                Arrangement.spacedBy(6.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
            ) {
                Say("Round ${shown.int("round", 1).coerceAtMost(shown.int("maxRounds", 25))} of ${shown.int("maxRounds", 25)}", Type.caption, color = on)
                val current = shownPlayers.getOrNull(roller)
                if (current != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.clip(Shape.full).background(c.surface).padding(3.dp)) { Mark(roller, 14.dp) }
                        Say(nameAt(names, roller), Type.labelSmall, color = on, lines = 1)
                    }
                    val cash by androidx.compose.animation.core.animateIntAsState(current.int("cash", 0), androidx.compose.animation.core.tween(if (Ui.still) 0 else 700), label = "cash")
                    Say("$cash", Type.number, Modifier.clearAndSetSemantics { contentDescription = "$cash coins" }, on)
                }
                // Two dice that tumble together and land on the roll.
                val dice = shown.ints("dice").let { if (it.size == 2) it else listOf(0, 0) }
                val cube1 = remember { Cube() }; val cube2 = remember { Cube() }
                Canvas(Modifier.size(minOf(cell * 3, 116.dp), minOf(cell * 1.4f, 56.dp)).clearAndSetSemantics { contentDescription = if (dice[0] > 0) "Dice show ${dice[0]} and ${dice[1]}" else "Dice not rolled yet" }) {
                    val ms = reel.ms
                    val h = size.height * 0.3f
                    val x = if (ms != REST && plan.rollAt >= 0) span(ms, plan.rollAt, plan.rollAt + 420) else 1f
                    if (dice[0] > 0) {
                        drawDie(cube1, dice[0], Offset(size.width * 0.3f, size.height * 0.45f), h, Color(0xFFF4F0E8), Color(0xFF26254A), tumbleSpin(x, dice[0]), tumbleLift(x) * h * 1.2f)
                        drawDie(cube2, dice[1], Offset(size.width * 0.7f, size.height * 0.45f), h, Color(0xFFF4F0E8), Color(0xFF26254A), tumbleSpin(minOf(1f, x * 1.08f), dice[1] + 1), tumbleLift(minOf(1f, x * 1.1f)) * h * 1.2f)
                    }
                }
                // A News card turns over and stays face up until the next turn.
                val news = act.events.orEmpty().lastOrNull { it.type == "news" }
                if (news != null) Say(news.d.str("text"), Type.bodySmall, Modifier.graphicsLayer {
                    val ms = reel.ms
                    val f = if (ms == REST || plan.newsAt < 0) 1f else span(ms, plan.newsAt, plan.newsAt + 600)
                    rotationY = 180f * (1 - out3(f)); alpha = if (f < 0.5f) 0f else 1f; cameraDistance = 14f * density.density
                }.clip(Shape.s).background(c.surface).border(1.5.dp, c.ink, Shape.s).padding(8.dp), c.text, align = TextAlign.Center)
                else current?.let { places.getOrNull(it.int("pos")) }?.let { Say(it.name, Type.titleSmall, color = on, align = TextAlign.Center) }
                shown.obj("auction")?.let { a -> Say("Auction · ${places.getOrNull(a.int("square"))?.name ?: ""} · ${if (a.int("highSeat") < 0) "no bids" else "${a.int("high", 0)} coins"}", Type.caption, Modifier.clip(Shape.full).background(c.surface).padding(horizontal = 10.dp, vertical = 3.dp), c.text, align = TextAlign.Center) }
            } }

            // What moves on the board: owner marks, stalls, pieces, coins and the words over them.
            Spacer(Modifier.fillMaxSize().drawWithCache {
                val u = size.width / 10f
                fun mid(square: Int): Offset { val (cx, cy) = cellOf(square); return Offset((cx + 0.5f) * u, (cy + 0.5f) * u) }
                val bandAt = Array(SQUARES) { i ->
                    val (cx, cy) = cellOf(i)
                    when { cy == 9 && cx in 1..8 -> Offset((cx + 0.5f) * u, (cy + 0.14f) * u); cy == 0 && cx in 1..8 -> Offset((cx + 0.5f) * u, (cy + 0.86f) * u); cx == 0 -> Offset((cx + 0.86f) * u, (cy + 0.5f) * u); else -> Offset((cx + 0.14f) * u, (cy + 0.5f) * u) }
                }
                val ring = Stroke(2.dp.toPx())
                val bars = Stroke(2.5f.dp.toPx())
                val bank = Offset(5f * u, 5f * u)
                val roof = Path()
                onDrawBehind {
                    val ms = reel.ms
                    val resting = ms == REST
                    fun seatAt(seat: Int): Offset {
                        if (seat < 0) return bank
                        val sq = if (resting) -1 else plan.square(seat, ms)
                        val s = if (sq >= 0) sq else pos.getOrElse(seat) { 0 }.coerceAtLeast(0)
                        return mid(s) + Offset(((seat % 3) - 1) * 0.26f * u, (if (seat < 3) 0.12f else -0.2f) * u)
                    }
                    // Owners, stalls and mortgages, with the moment of each change of this act.
                    for (i in 0 until SQUARES) {
                        var who = owner[i]; var lv = level[i]; var veil = if (pledged[i]) 1f else 0f
                        var drop = 1f; var grow = 1f
                        if (!resting) for (li in plan.lots.indices) { val l = plan.lots[li]; if (l.square != i) continue
                            val f = span(ms, l.at, l.at + 380)
                            when (l.kind) {
                                0 -> { if (ms < l.at) who = -1; drop = f }
                                1 -> { if (ms < l.at) lv -= 1; grow = f }
                                2 -> { lv += if (ms < l.at + 380) 1 else 0; grow = 1 - f }
                                3 -> veil = f
                                4 -> veil = 1 - f
                            }
                        }
                        val b = bandAt[i]
                        if (who >= 0) {
                            val s = settle(drop)
                            drawCircle(c.surface, 0.17f * u * s + 0.01f, b)
                            seatShape(who, b + Offset(0f, -(1 - drop) * 0.6f * u), 0.12f * u * s.coerceAtLeast(0.01f), colors[who % 6])
                            if (drop < 1f) drawCircle(colors[who % 6].copy(alpha = 1 - drop), (0.2f + 0.5f * drop) * u, b, style = ring)
                        }
                        if (lv > 0) {
                            val m = mid(i)
                            val k = lv.coerceAtMost(5)
                            for (j in 0 until (if (k == 5) 1 else k)) {
                                val last = j == (if (k == 5) 0 else k - 1)
                                val g = if (last) settle(grow) else 1f
                                val wide = if (k == 5) 0.42f * u else 0.16f * u
                                val tall = (if (k == 5) 0.22f else 0.13f) * u * g
                                val x0 = m.x - (if (k == 5) wide / 2 else (k * 0.18f * u) / 2 - j * 0.18f * u)
                                val y0 = m.y + 0.18f * u
                                drawRect(Color.Black.copy(alpha = 0.18f), Offset(x0 + 1.5f, y0 - tall + 1.5f), Size(wide, tall))
                                drawRect(if (k == 5) c.ink else c.text, Offset(x0, y0 - tall), Size(wide, tall))
                                // a stall has a pointed roof, the warehouse a flat one
                                if (k != 5 && g > 0.05f) { roof.reset(); roof.moveTo(x0 - 0.02f * u, y0 - tall); roof.lineTo(x0 + wide / 2, y0 - tall - 0.08f * u * g); roof.lineTo(x0 + wide + 0.02f * u, y0 - tall); roof.close(); drawPath(roof, c.danger) }
                            }
                        }
                        if (veil > 0f) { val (cx, cy) = cellOf(i); drawRect(c.bg.copy(alpha = 0.62f), Offset(cx * u, cy * u), Size(u, u * veil)); if (veil >= 1f) drawLine(c.danger, Offset(cx * u + 3, (cy + 1) * u - 3), Offset((cx + 1) * u - 3, cy * u + 3), 1.5f.dp.toPx()) }
                    }
                    // The lot that is up for auction calls out.
                    if (!resting && plan.auctionAt >= 0 && plan.auctionSquare >= 0) {
                        val f = span(ms, plan.auctionAt, plan.auctionAt + 600)
                        if (f < 1f) drawCircle(c.warn.copy(alpha = 1 - f), (0.5f + 0.5f * f) * u, mid(plan.auctionSquare), style = ring)
                    } else if (shown.obj("auction") != null) drawCircle(c.warn, 0.52f * u, mid(shown.obj("auction")!!.int("square")), style = ring)

                    // Pieces: each walks square by square with a hop; a trip to Customs flies.
                    for (seat in pos.indices) {
                        if (pos[seat] < 0 && (resting || plan.brokeAt < 0 || plan.broke != seat)) continue
                        val fade = if (!resting && plan.broke == seat) 1f - span(ms, plan.brokeAt + 300, plan.brokeAt + 700) else 1f
                        var at = seatAt(seat); var lift = 0f
                        if (!resting) for (wi in plan.walks.indices) { val w = plan.walks[wi]; if (w.seat != seat || ms < w.at || ms >= w.end) continue
                            val off = Offset(((seat % 3) - 1) * 0.26f * u, (if (seat < 3) 0.12f else -0.2f) * u)
                            if (w.fly) { val f = span(ms, w.at, w.end); val a = mid(w.squares[0]) + off; val b2 = mid(w.squares[1]) + off; at = a + (b2 - a) * inOut(f); lift = kotlin.math.sin(PI.toFloat() * f) * 2.2f * u }
                            else {
                                val t0 = ms - w.at; val k = (t0 / w.step).toInt().coerceIn(0, w.squares.size - 2); val f = ((t0 - k * w.step).toFloat() / w.step).coerceIn(0f, 1f)
                                val a = mid(w.squares[k]) + off; val b2 = mid(w.squares[k + 1]) + off
                                at = a + (b2 - a) * f; lift = kotlin.math.sin(PI.toFloat() * f) * 0.3f * u
                            }
                        }
                        val r = 0.16f * u
                        seatShape(seat, at + Offset(r * 0.2f, r * 0.35f), r * 1.05f, Color.Black.copy(alpha = 0.25f * fade))
                        val top = at - Offset(0f, lift)
                        seatShape(seat, top, r * 1.25f, c.surface.copy(alpha = fade))
                        seatShape(seat, top, r, colors[seat % 6].copy(alpha = fade))
                        if (seat == roller && resting && phase != "over") drawCircle(c.ink, r * 1.8f, top, style = ring)
                        // Held in Customs: bars come down over the piece, and lift when it goes free.
                        val barred = if (!resting && plan.jailed == seat && plan.barsAt >= 0) span(ms, plan.barsAt, plan.barsAt + 360) else if (!resting && plan.jailed == seat && plan.liftAt >= 0) 1 - span(ms, plan.liftAt, plan.liftAt + 320) else if (held.getOrElse(seat) { false }) 1f else 0f
                        if (barred > 0f) for (k in -1..1) drawLine(c.text, top + Offset(k * r * 0.8f, -r * 1.6f), top + Offset(k * r * 0.8f, -r * 1.6f + r * 3.2f * barred), bars.width, StrokeCap.Round)
                    }
                    if (resting) return@onDrawBehind
                    // Coins: a little stack flies from whoever pays to whoever is paid; the bank sits in the middle.
                    for (ci in plan.coins.indices) for (k in 0 until 4) { val cn = plan.coins[ci]
                        val f = span(ms, cn.at + k * 45, cn.at + k * 45 + 340)
                        if (f <= 0f || f >= 1f) continue
                        val a = seatAt(cn.from); val b2 = seatAt(cn.to)
                        val p = a + (b2 - a) * inOut(f) - Offset(0f, kotlin.math.sin(PI.toFloat() * f) * 0.9f * u)
                        val squeeze = kotlin.math.abs(kotlin.math.cos(f * 9f + k))
                        drawOval(COIN_RIM, p - Offset(0.13f * u, 0.13f * u * squeeze), Size(0.26f * u, 0.26f * u * squeeze.coerceAtLeast(0.15f)))
                        drawOval(COIN, p - Offset(0.1f * u, 0.1f * u * squeeze), Size(0.2f * u, 0.2f * u * squeeze.coerceAtLeast(0.12f)))
                    }
                    // Words over a seat or a square: what was paid, owed or bid.
                    for (i in plan.marks.indices) {
                        val m = plan.marks[i]
                        val f = span(ms, m.at, m.at + 700)
                        if (f <= 0f || f >= 1f) continue
                        val o = if (m.square >= 0) mid(m.square) else seatAt(m.seat)
                        val l = markText[i]
                        val tl = o - Offset(l.size.width / 2f, l.size.height + 0.3f * u + f * 0.5f * u)
                        val a = (1f - ((f - 0.65f) / 0.35f).coerceIn(0f, 1f))
                        drawRoundRect((if (m.good) c.success else c.danger).copy(alpha = a), tl - Offset(6.dp.toPx(), 2.dp.toPx()), Size(l.size.width + 12.dp.toPx(), l.size.height + 4.dp.toPx()), CornerRadius(10.dp.toPx()))
                        drawText(l, Color.White.copy(alpha = a), tl)
                    }
                    // Winning: the winner's lots light up one after the other round the board.
                    if (plan.winAt >= 0 && plan.winner >= 0) for (i in 0 until SQUARES) {
                        if (owner[i] != plan.winner) continue
                        val f = span(ms, plan.winAt + i * 28L, plan.winAt + i * 28L + 420)
                        if (f > 0f && f < 1f) { val (cx, cy) = cellOf(i); drawRect(colors[plan.winner % 6].copy(alpha = 0.5f * kotlin.math.sin(PI.toFloat() * f)), Offset(cx * u, cy * u), Size(u, u)) }
                    }
                }
            }.pointerInput(reel.playing) { if (reel.playing) detectTapGestures { reel.skip() } })
        }
    }) {
        SeatChips(players.map { p ->
            val seat = p.int("seat")
            val passes = p.int("passes", 0)
            val note = listOf(
                if (p.flag("out")) "Out" else "${p.int("cash", 0)} coins, worth ${p.int("worth", 0)}",
                if (p.flag("held")) "In Customs" else "",
                if (passes == 1) "1 pardon card" else if (passes > 1) "$passes pardon cards" else "",
                t.presence(seat),
            )
            SeatChip(seat, nameAt(names, seat), note.filter { it.isNotEmpty() }.joinToString(" · "), seat == turn)
        })
        Say(if (turn >= 0) turnWords(names, turn) else "Game over", Type.title)
        events.mapNotNull { e ->
            val who = nameAt(names, e.seat)
            val place = places.getOrNull(e.d.int("square"))?.name ?: "a lot"
            val amount = e.d.int("amount")
            fun other(key: String) = e.d.int(key).let { if (it < 0) "the bank" else within(nameAt(names, it)) }
            when (e.type) {
                "roll" -> e.d.ints("dice").let { "$who rolled ${it.joinToString(" and ")}." }
                "collect" -> "$who collected $amount coins."
                "rent" -> "$who paid $amount coins rent to ${other("to")}."
                "toll" -> "$who paid a toll of $amount coins."
                "newsPay" -> "$who paid $amount coins."
                "holdFee" -> "$who paid $amount coins at Customs."
                "debt" -> "$who owed $amount coins to ${other("creditor")}."
                "debtPaid" -> "$who paid the debt of $amount coins."
                "buy" -> "$who bought $place for ${e.d.int("price")} coins."
                "decline" -> "$who left $place to auction."
                "auctionStart" -> "Auction for $place."
                "bid" -> "$who bid $amount coins."
                "auctionPass" -> "$who left the auction."
                "auctionEnd" -> e.d.int("winner").let { if (it < 0) "Nobody bought $place." else "${nameAt(names, it)} won $place for ${e.d.int("price")} coins." }
                "news" -> "News for ${within(who)}: ${e.d.str("text")}"
                "customs" -> "Customs stopped ${within(who)}."
                "released" -> "$who got out of Customs."
                "build" -> "$who built on $place."
                "sellBuilding" -> "$who sold a building on $place."
                "mortgage" -> "$who mortgaged $place."
                "redeem" -> "$who redeemed $place."
                "offer" -> "$who offered a trade to ${other("to")}."
                "tradeDone" -> "$who accepted the trade."
                "tradeRejected" -> "$who declined the trade."
                "tradeWithdrawn" -> "$who withdrew the offer."
                "round" -> "Round ${e.d.int("round")}."
                "bankrupt" -> "$who went bankrupt."
                "forfeit" -> "$who left the game."
                else -> null
            }
        }.forEach { Say(it, Type.bodySmall, color = Ui.c.text2) }

        game.obj("auction")?.let { a ->
            places.getOrNull(a.int("square"))?.let { p ->
                Say("Auction: ${p.name}", Type.titleSmall)
                p.details().forEach { Say(it, Type.bodySmall, color = Ui.c.text2) }
            }
            Say(if (a.int("highSeat") < 0) "No bids yet." else "Highest bid ${a.int("high", 0)} coins by ${within(nameAt(names, a.int("highSeat")))}.", Type.body)
        }
        game.obj("debt")?.let { d ->
            val to = d.int("creditor").let { if (it < 0) "the bank" else within(nameAt(names, it)) }
            Say("${d.int("amount")} coins are due to $to. ${if (turn == me) "Sell buildings or mortgage lots below." else ""}", Type.body)
        }
        game.obj("offer")?.let { o ->
            Say("Trade offer from ${within(nameAt(names, o.int("from")))} to ${within(nameAt(names, o.int("to")))}", Type.titleSmall)
            Say("Gives: ${lotWords(places, o.ints("giveSquares"), o.int("giveCoins", 0))}", Type.body)
            Say("Asks for: ${lotWords(places, o.ints("wantSquares"), o.int("wantCoins", 0))}", Type.body)
        }
        if (phase == "buy" && turn == me) players.getOrNull(me)?.let { places.getOrNull(it.int("pos")) }?.let { p ->
            Say(p.name, Type.titleSmall)
            p.details().forEach { Say(it, Type.bodySmall, color = Ui.c.text2) }
        }

        legal.forEach { e ->
            when (e.str("type")) {
                "roll" -> Button("Roll the dice", enabled = !busy) { go(action("roll")) }
                "payHold" -> Button("Pay ${e.int("amount")} coins to leave Customs", kind = Btn.TONAL, enabled = !busy) { send(action("payHold")) }
                "useHoldPass" -> Button("Use a pardon card", kind = Btn.TONAL, enabled = !busy) { send(action("useHoldPass")) }
                "buy" -> Button("Buy for ${e.int("price")} coins", enabled = !busy) { send(action("buy")) }
                "decline" -> Button("Do not buy, hold an auction", kind = Btn.TONAL, enabled = !busy) { send(action("decline")) }
                "bid" -> {
                    val min = e.int("min", 10)
                    val max = e.int("max", min)
                    var bid by remember(t.rev) { mutableIntStateOf(min) }
                    Row(Modifier.fillMaxWidth(), Arrangement.Center, Alignment.CenterVertically) {
                        IconBtn(R.drawable.ic_remove, "Lower the bid", enabled = bid > min) { bid = (bid - 10).coerceAtLeast(min) }
                        Say("$bid coins", Type.title, Modifier.padding(horizontal = 16.dp))
                        IconBtn(R.drawable.ic_add, "Raise the bid", enabled = bid < max) { bid = (bid + 10).coerceAtMost(max) }
                        Button("+50", kind = Btn.TEXT, small = true, enabled = bid < max) { bid = (bid + 50).coerceAtMost(max) }
                    }
                    Button("Bid $bid coins", enabled = !busy) { send(action("bid") { put("amount", bid) }) }
                }
                "pass" -> Button("Leave the auction", kind = Btn.TEXT, enabled = !busy) { send(action("pass")) }
                "accept" -> Button("Accept the trade", enabled = !busy) { send(action("accept")) }
                "reject" -> Button("Decline the trade", kind = Btn.TONAL, enabled = !busy) { send(action("reject")) }
                "withdraw" -> Button("Withdraw your offer", kind = Btn.TONAL, enabled = !busy) { send(action("withdraw")) }
                "offer" -> Button("Offer a trade", kind = Btn.TONAL, enabled = !busy) { trading = true }
                "endTurn" -> Button("End turn", enabled = !busy) { send(action("endTurn")) }
                "bankrupt" -> Button("Declare bankruptcy", kind = Btn.DANGER, enabled = !busy) { broke = true }
            }
        }

        val mine = lots.filter { me >= 0 && it.int("owner") == me }
        if (mine.isNotEmpty()) Section("Your lots")
        mine.forEach { x ->
            val square = x.int("square")
            val p = places.getOrNull(square) ?: return@forEach
            Column(Modifier.fillMaxWidth().clip(Shape.m).background(Ui.c.surface).padding(12.dp), Arrangement.spacedBy(4.dp)) {
                Column(Modifier.fillMaxWidth().heightIn(min = 40.dp).clickable(role = Role.Button, onClickLabel = "Details") { looking = square }) {
                    Say(p.name, Type.titleSmall)
                    Say(listOf(p.colour.ifEmpty { p.type }, lotState(x)).filter { it.isNotEmpty() }.joinToString(" · "), Type.bodySmall, color = Ui.c.text2)
                }
                legal.filter { it.int("square") == square }.forEach { e ->
                    val type = e.str("type")
                    val label = when (type) {
                        "build" -> "Build for ${e.int("cost")} coins"
                        "sellBuilding" -> "Sell a building for ${e.int("refund")} coins"
                        "mortgage" -> "Mortgage for ${e.int("value")} coins"
                        "redeem" -> "Redeem for ${e.int("cost")} coins"
                        else -> null
                    }
                    if (label != null) Button(label, kind = Btn.TONAL, small = true, enabled = !busy) { send(action(type) { put("square", square) }) }
                }
            }
        }
    }

    val seen = looking?.let { places.getOrNull(it) }
    if (seen != null) Sheet({ looking = null }, full = false) {
        Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(6.dp)) {
            Say(seen.name, Type.title)
            seen.details().forEach { Say(it, Type.body) }
            lot(seen.index)?.let { x ->
                val owner = x.int("owner")
                Say(if (owner < 0) "Not owned yet." else "Owner: ${nameAt(names, owner)}. ${lotState(x)}", Type.body, color = Ui.c.text2)
            }
        }
    }
    val offer = legal.firstOrNull { it.str("type") == "offer" }
    if (trading && offer != null) TradeSheet(offer.ints("to"), me, names, places, players, lots, busy, { trading = false }) { trading = false; send(it) }
    if (broke) Ask("Declare bankruptcy?", "You leave the game and your coins and lots go to whoever you owe.", "Declare", onNo = { broke = false }) {
        broke = false
        send(action("bankrupt"))
    }
}

@Composable
private fun TradeSheet(
    others: List<Int>, me: Int, names: List<String>, places: List<Place>, players: List<JsonObject>, lots: List<JsonObject>,
    busy: Boolean, onClose: () -> Unit, send: (JsonObject) -> Unit,
) = Sheet(onClose) {
    var to by remember { mutableIntStateOf(others.firstOrNull() ?: -1) }
    var give by remember { mutableStateOf(emptySet<Int>()) }
    var want by remember(to) { mutableStateOf(emptySet<Int>()) }
    var giveCoins by remember { mutableStateOf("") }
    var wantCoins by remember(to) { mutableStateOf("") }
    fun cash(seat: Int) = players.getOrNull(seat)?.int("cash", 0) ?: 0
    fun coins(text: String, seat: Int) = (text.toIntOrNull() ?: 0).coerceIn(0, cash(seat))
    fun digits(text: String) = text.filter(Char::isDigit).take(6)
    val numbers = KeyboardOptions(keyboardType = KeyboardType.Number)

    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
        Say("Offer a trade", Type.title)
        others.forEach { seat -> Chip(nameAt(names, seat), on = seat == to) { to = seat } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(true, false).forEach { mine ->
                val seat = if (mine) me else to
                val picked = if (mine) give else want
                Column(Modifier.weight(1f)) {
                    Say(if (mine) "You give" else "You get", Type.titleSmall)
                    lots.filter { it.int("owner") == seat }.forEach { x ->
                        val square = x.int("square")
                        Chip(places.getOrNull(square)?.name ?: "$square", on = square in picked) {
                            val next = if (square in picked) picked - square else picked + square
                            if (mine) { give = next } else { want = next }
                        }
                    }
                    Field(
                        if (mine) giveCoins else wantCoins,
                        { if (mine) { giveCoins = digits(it) } else { wantCoins = digits(it) } },
                        "Coins (up to ${cash(seat)})", hint = "0", keyboard = numbers,
                    )
                }
            }
        }
        Say("Lots in a colour that has buildings cannot change hands.", Type.bodySmall, color = Ui.c.text2)
        val something = give.isNotEmpty() || want.isNotEmpty() || coins(giveCoins, me) > 0 || coins(wantCoins, to) > 0
        Button("Offer", enabled = !busy && to >= 0 && something) {
            send(action("offer") {
                put("to", to)
                putJsonArray("giveSquares") { give.forEach { add(it) } }
                put("giveCoins", coins(giveCoins, me))
                putJsonArray("wantSquares") { want.forEach { add(it) } }
                put("wantCoins", coins(wantCoins, to))
            })
        }
    }
}

