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
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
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
    val players = game.objs("players")
    val lots = game.objs("lots")
    val legal = game.objs("legal")
    val events = t.events.orEmpty()
    val me = t.you
    val turn = game.int("turn")
    val roller = game.int("roller")
    val phase = game.str("phase")
    val still = Ui.still

    // The squares walked in the last change, for the moving piece.
    val moves = events.filter { it.type == "move" }
    val path = remember(t.rev) {
        buildList {
            moves.forEach { e ->
                val from = e.d.int("from")
                val forward = (e.d.int("to") - from + SQUARES) % SQUARES
                if (isEmpty()) add(from)
                val back = forward == SQUARES - 3 // the only step backwards is three squares
                for (k in 1..if (back) 3 else forward) add((from + (if (back) -k else k) + SQUARES) % SQUARES)
            }
        }
    }
    val walker = remember(t.rev) { moves.firstOrNull()?.seat ?: -1 }
    var step by remember(t.rev) { mutableIntStateOf(if (still) path.lastIndex else 0) }
    LaunchedEffect(t.rev) { while (step < path.lastIndex) { delay(90); step++ } }

    var looking by remember { mutableStateOf<Int?>(null) }
    var trading by remember(t.rev) { mutableStateOf(false) }
    var broke by remember(t.rev) { mutableStateOf(false) }

    fun at(p: JsonObject) = if (p.int("seat") == walker && step < path.lastIndex) path[step] else p.int("pos")
    fun lot(square: Int) = lots.firstOrNull { it.int("square") == square }
    fun lotState(x: JsonObject): String {
        val level = x.int("build", 0)
        return listOf(
            if (x.flag("mortgaged")) "Mortgaged" else "",
            if (level == 5) "Warehouse" else if (level == 1) "1 stall" else if (level > 1) "$level stalls" else "",
        ).filter { it.isNotEmpty() }.joinToString(" · ")
    }

    TableLayout(header = header, board = {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val cell = maxWidth / 10
            val density = LocalDensity.current
            val tiny = with(density) { (cell * 0.22f).coerceIn(7.dp, 12.dp).toSp() }
            val colors = (0..5).map { seatColor(it) }
            val c = Ui.c
            places.forEach { p ->
                val (col, row) = cellOf(p.index)
                val owner = lot(p.index)?.int("owner") ?: -1
                val level = lot(p.index)?.int("build", 0) ?: 0
                val mortgaged = lot(p.index)?.flag("mortgaged") == true
                val here = players.filter { !it.flag("out") && at(it) == p.index }.map { it.int("seat") }
                val spoken = listOf(
                    p.name,
                    if (owner >= 0) "owned by ${within(nameAt(names, owner))}" else "",
                    lot(p.index)?.let(::lotState) ?: "",
                    here.joinToString(" and ") { "${nameAt(names, it)} here" },
                ).filter { it.isNotEmpty() }.joinToString(", ")
                Box(
                    Modifier.offset(cell * col, cell * row).size(cell).background(c.surface).border(0.5.dp, c.lineStrong)
                        .clickable(role = Role.Button) { looking = p.index }
                        .clearAndSetSemantics { contentDescription = spoken; onClick("Details") { looking = p.index; true } },
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        val w = size.width
                        val band = w * 0.26f
                        val area = when {
                            row == 9 && col in 1..8 -> Rect(0f, 0f, w, band)
                            row == 0 && col in 1..8 -> Rect(0f, w - band, w, w)
                            col == 0 -> Rect(w - band, 0f, w, w)
                            else -> Rect(0f, 0f, band, w)
                        }
                        if (p.type == "town") district(p.group, area)
                        if (owner >= 0) {
                            seatShape(owner, area.center, band * 0.46f, c.surface)
                            seatShape(owner, area.center, band * 0.36f, colors[owner % 6])
                        }
                        if (mortgaged) drawLine(c.danger, Offset(0f, w), Offset(w, 0f), 2.dp.toPx())
                        if (level == 5) drawRect(c.text, Offset(w * 0.08f, w * 0.66f), Size(w * 0.3f, w * 0.1f))
                        else for (k in 0 until level) drawCircle(c.text, w * 0.04f, Offset(w * (0.14f + 0.11f * k), w * 0.71f))
                        here.forEachIndexed { k, seat ->
                            val o = Offset(w * (0.2f + 0.3f * (k % 3)), w * (if (k < 3) 0.86f else 0.62f))
                            seatShape(seat, o, w * 0.14f, c.surface)
                            seatShape(seat, o, w * 0.11f, colors[seat % 6])
                        }
                    }
                    Text(
                        if (cell >= 56.dp) "${p.name}\n${p.short}" else p.short,
                        Modifier.align(Alignment.Center).padding(horizontal = 1.dp),
                        color = c.text, style = Type.labelSmall.copy(fontSize = tiny, lineHeight = tiny * 1.15f), textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Dyed(gameDye("santhai")) { val on = Ui.dye.onCloth; Column(
                Modifier.offset(cell, cell).size(cell * 8).cloth(Ui.dye.cloth).verticalScroll(rememberScrollState()).padding(8.dp),
                Arrangement.spacedBy(6.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
            ) {
                Say("Round ${game.int("round", 1).coerceAtMost(game.int("maxRounds", 25))} of ${game.int("maxRounds", 25)}", Type.caption, color = on)
                val current = players.getOrNull(roller)
                if (current != null) {
                    Say("${nameAt(names, roller)} · coins", Type.bodySmall, color = on)
                    Say("${current.int("cash", 0)}", Type.number, color = on)
                }
                val rolled = if (events.any { it.type == "roll" }) t.rev else null
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { game.ints("dice").forEach { Die(it, rolled, 36.dp) } }
                val news = events.lastOrNull { it.type == "news" }
                if (news != null) Say(news.d.str("text"), Type.bodySmall, Modifier.clip(Shape.s).background(c.surface2).padding(8.dp), align = TextAlign.Center)
                else current?.let { places.getOrNull(at(it)) }?.let { Say(it.name, Type.titleSmall, color = on, align = TextAlign.Center) }
            } }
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
                "roll" -> Button("Roll the dice", enabled = !busy) { send(action("roll")) }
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
