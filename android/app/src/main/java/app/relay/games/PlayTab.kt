package app.relay.games

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.core.GameInvite
import app.relay.core.Message
import app.relay.core.Online
import app.relay.ui.Skeleton
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import app.relay.R
import app.relay.ui.Item
import app.relay.ui.shown
import app.relay.ui.Btn
import app.relay.ui.Button
import app.relay.ui.HEM_ROOM
import app.relay.ui.HomeStage
import app.relay.ui.Spot
import app.relay.ui.LocalActs
import app.relay.ui.LocalNav
import app.relay.ui.Page
import app.relay.ui.Say
import app.relay.ui.Section
import app.relay.ui.Shape
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.Dyed
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import app.relay.ui.Timed
import app.relay.ui.asCard
import app.relay.ui.cloth
import app.relay.ui.gameName
import app.relay.ui.shared
import app.relay.core.Room as Table

/** All games, in the order in which they are shown. */
val gameKinds = listOf("carrom", "words", "beads", "ludo", "vannam", "boxes", "pairs")

@Composable fun gameDye(kind: String) = Ui.c.dyes[when (kind) { "ludo" -> 0; "vannam" -> 4; "words" -> 5; "beads" -> 1; "carrom" -> 7; "pairs" -> 6; "boxes" -> 2; else -> 2 }]

/** The cloth at the top of a new game and of its lobby. */
@Composable
fun GameHead(kind: String, line: String) = Dyed(gameDye(kind)) {
    // The cloth from the page of games becomes the head of this one, and the game plays its scene once.
    val still = Ui.still
    val scene = remember(kind) { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(kind) { if (scene.value < 1f) scene.animateTo(1f, tween(2300, 420, LinearEasing)) }
    val low = LocalConfiguration.current.screenHeightDp < 480 // lying down: whoever sits at the table is more than the cloth they hang from
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).shared("cloth/$kind", Shape.l, bounds = true).casts(Shape.l, Ui.dye).clip(Shape.l).cloth(Ui.dye.cloth).padding(horizontal = 22.dp, vertical = if (low) 8.dp else 22.dp), Arrangement.spacedBy(20.dp), Alignment.CenterVertically) {
        Emblem(kind, if (low) 52.dp else 104.dp, Ui.dye.onCloth, Ui.dye.cloth) { scene.value }
        Column(Modifier.weight(1f)) { Say(crowd(kind), Type.label, color = Ui.dye.onCloth); Say(line, Type.body, Modifier.padding(top = 4.dp), Ui.dye.onCloth) }
    }
}

/** What a game is about, in one breath. */
/** What a game is, in the few words that fit under its name. */
fun inShort(kind: String) = when (kind) {
    "ludo" -> "Race your pieces home"
    "words" -> "Find hidden words"
    "beads" -> "Four in a line"
    "pairs" -> "Find the pairs"
    "boxes" -> "Dots and boxes"
    "vannam" -> "Colours and numbers"
    "carrom" -> "Carrom"
    else -> ""
}

fun about(kind: String) = when (kind) {
    "ludo" -> "Bring your four pieces around the board and home. Landing on somebody sends them back."
    "words" -> "Find four hidden words, one after the other. You guess in turns and see each other's letters."
    "beads" -> "Let your beads fall and be the first with four in a line."
    "pairs" -> "Turn two folds of cloth. Find the ones that belong together."
    "boxes" -> "Dots and boxes on cloth. Stitch a line, close a patch, and keep it."
    "vannam" -> "Match the colour, the number or the sign, and be the first with an empty hand."
    "carrom" -> "Carrom on a polished board. Flick your coins into the corners before the others do."
    else -> "A game this app does not know."
}

private fun players(n: Int) = if (n == 1) "1 player" else "$n players"

fun crowd(kind: String) = when (kind) { "ludo" -> "2 to 4 people"; "words" -> "1 to 6 people"; "beads" -> "2 people"; "carrom" -> "2 to 4 people"; "pairs" -> "1 to 6 people"; "boxes" -> "2 to 4 people"; else -> "2 to 6 people" }

@Composable
fun PlayTab() {
    val acts = LocalActs.current
    val nav = LocalNav.current
    val all by acts.graph.tables.rooms.collectAsStateWithLifecycle()
    val asOf by acts.graph.tables.asOf.collectAsStateWithLifecycle()
    val fresh by acts.graph.tables.fresh.collectAsStateWithLifecycle()
    val failed by acts.graph.tables.failed.collectAsStateWithLifecycle()
    val closed by acts.graph.tables.closed.collectAsStateWithLifecycle()
    val online by acts.engine.online.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val chats by remember { acts.dao.chatListFlow() }.collectAsStateWithLifecycle(emptyList())
    val homes by produceState(emptyMap<String, String>(), all.keys) {
        value = acts.engine.tx { all.keys.mapNotNull { id -> gameMessage(id)?.let { id to it.chat } }.toMap() }
    }
    fun place(t: Table) = chats.firstOrNull { it.chat.id == homes[t.id] }?.title
        ?: if (t.seats.orEmpty().any { it.bot }) "Against the app" else if (t.seats.orEmpty().size == 1 && t.status != "lobby") "On your own" else "Table"

    HomeStage(Spot.PLAY, steady = true) {
        BoxWithConstraints(Modifier.fillMaxSize()) { val page = maxHeight; val wide = maxWidth > 560.dp; val scroll = rememberScrollState(); val far = with(androidx.compose.ui.platform.LocalDensity.current) { 900.dp.roundToPx() }; val near by remember(scroll, far) { androidx.compose.runtime.derivedStateOf { scroll.value < far } }; Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(top = HEM_ROOM, bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
                val tables = all.values.sortedBy { it.id }
                // What is shown is only as good as the last word of the service: say when that was, never "no games" when it is unknown.
                val again: () -> Unit = { acts.run { graph.tables.refresh() } }
                val known = fresh || asOf > 0
                var slow by remember { mutableStateOf(false) } // an answer that comes at once must not push the page down and up again
                androidx.compose.runtime.LaunchedEffect(Unit) { kotlinx.coroutines.delay(900); slow = true }
                if (!fresh) when {
                    asOf > 0 && online != Online.ON -> Note("Not connected. As of ${asOfWords(context, asOf)}.")
                    asOf > 0 && failed -> Note("Your games could not be updated. As of ${asOfWords(context, asOf)}.", again)
                    online != Online.ON -> Note("Not connected. Your games appear here when the app is back online.")
                    failed -> Note("Your games could not be loaded.", again)
                    asOf == 0L && slow -> Skeleton(3)
                }
                val mine = tables.filter { it.myTurn() }
                if (mine.isNotEmpty()) Section("Your turn")
                mine.forEach { t -> Dyed(homes[t.id] ?: t.id) { TurnCard(t, place(t)) { nav.go(Page.Game(t.id)) } } }
                listOf("Waiting for others" to tables.filter { it.status == "playing" && !it.myTurn() }, "Waiting to start" to tables.filter { it.status == "lobby" }).forEach { (title, list) ->
                    if (list.isNotEmpty()) Section(title)
                    list.forEach { t -> TableRow(t, place(t), noteOf(t) ?: if (t.status == "lobby") "${t.seats.orEmpty().size} of ${players(t.maxSeats)}" else if (t.fourWords && (t.atOnce || t.game?.objs("players")?.getOrNull(t.you)?.flag("done") == true)) (if (t.seats.orEmpty().size > 2) "The others play on" else "The other one plays on") else if (t.atOnce) "The others are still guessing" else turnWords(seatNames(t), t.game?.int("turn") ?: -1)) { nav.go(Page.Game(t.id)) } }
                }
                Section("Worlds to explore"); app.relay.worlds.WorldDoors(near)
                if (closed.isNotEmpty()) Section("Closed")
                closed.forEach { (id, x) ->
                    ClosedRow(x.kind, "Closed or left while this phone was away.") { acts.graph.tables.forget(id) }
                }
                Section(if (tables.isEmpty() && fresh) "Start a game with people you know" else "Start a game")
                val large = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f
                @Composable fun tile(kind: String) = Dyed(gameDye(kind)) {
                    val ink = Ui.dye.onCloth
                    Row(Modifier.clip(Shape.l).cloth(Ui.dye.cloth).clickable(role = Role.Button, onClickLabel = "Start ${gameName(kind)}") { nav.go(Page.NewGame(kind)) }.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { Emblem(kind, 64.dp, ink); Column { Say(gameName(kind), Type.title, color = ink); Say(crowd(kind), Type.caption, color = ink) } }
                }
                if (large) Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp)) { gameKinds.forEach { tile(it) } }
                else Loft(gameKinds, if (wide) 4 else 2, if (tables.isEmpty() && !wide && gameKinds.size <= 4) ((page - 270.dp) / 2).coerceIn(172.dp, 240.dp) else 172.dp) { nav.go(Page.NewGame(it)) }
                if (tables.isEmpty() && known) Say("Everybody plays on their own phone and in their own time: without a turn timer nobody is hurried. An invitation appears in the chat you choose. You can also play against the app.", Type.body, Modifier.padding(20.dp), Ui.c.text2)
                var chain by remember { mutableStateOf(false) }
                app.relay.ui.Card { Item("Word chain", "For two: one word each, on one thread. Whenever there is time.", R.drawable.ic_link) { chain = true } }
                if (chain) ChainWith { chain = false }
                val done = tables.filter { it.status == "done" }
                HeadToHeadSection(done.size)
                if (done.isNotEmpty()) Section("Finished")
                done.forEach { t ->
                    val names = seatNames(t)
                    val result = t.game?.obj("result")?.let { outcome(if (t.fourWords) FOUR else t.kind, it, names) } ?: "Finished"
                    TableRow(t, place(t), result, { acts.run { graph.tables.leave(t.id) } }) { nav.go(Page.Game(t.id)) }
                }
            }
        } }
    }
}

/** The line under a table in the list when there is something to say about it. */
@Composable
private fun noteOf(t: Table): String? = closing(LocalContext.current, t)
    ?: t.seats?.getOrNull(t.you)?.takeIf { it.played > 0 && t.status == "playing" }?.let { if (t.kind == "words" || t.kind == "carrom" && !it.auto) "Your time ran out" else "The app played for you" }

private fun asOfWords(c: android.content.Context, at: Long) =
    if (android.text.format.DateUtils.isToday(at)) app.relay.ui.clock(c, at) else app.relay.ui.dayAndTimeIn(c, at)

/** A quiet line about the state of the list, with "Try again" where trying helps. */
@Composable
private fun Note(text: String, onAgain: (() -> Unit)? = null) = Row(
    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(Shape.l).background(Ui.c.surface2).padding(horizontal = 14.dp, vertical = 8.dp),
    Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
) {
    Say(text, Type.bodySmall, Modifier.weight(1f), Ui.c.warn)
    if (onAgain != null) Button("Try again", kind = Btn.TEXT, small = true, onClick = onAgain)
}

/** A table that was closed: said once, then put away. */
@Composable
private fun ClosedRow(kind: String, note: String, onRemove: () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).heightIn(min = 72.dp).clip(Shape.l).background(Ui.c.surface)
        .border(1.dp, Ui.c.line, Shape.l).padding(horizontal = 14.dp, vertical = 10.dp),
    Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    Emblem(kind, 40.dp, Ui.c.text2)
    Column(Modifier.weight(1f)) {
        Say(gameName(kind), Type.titleSmall, lines = 1)
        Say(note, Type.bodySmall, color = Ui.c.text2)
    }
    Button("Remove", kind = Btn.TEXT, small = true, onClick = onRemove)
}

/** A game that waits for this person. */
@Composable
private fun TurnCard(t: Table, place: String, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp).clip(Shape.l).background(Ui.dye.tint).clickable(role = Role.Button, onClick = onClick).padding(18.dp),
    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Say(gameName(t.kind), Type.title)
        Say("$place \u00b7 ${players(t.seats.orEmpty().size)}", Type.bodySmall, color = Ui.c.text2, lines = 2)
        Row(Modifier.padding(top = 10.dp, bottom = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Mark(t.you); Say(if (t.atOnce) "You are still guessing" else if (t.kind == "words") "The others wait for your word" else "You are the ${shapeNames[t.you.coerceIn(0, 5)]}", Type.label) }
        Button("Play", small = true, onClick = onClick)
    }
    Emblem(t.kind, 96.dp, Ui.dye.solid)
}

@Composable
private fun TableRow(t: Table, place: String, note: String, onRemove: (() -> Unit)? = null, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).heightIn(min = 72.dp).clip(Shape.l).background(Ui.c.surface)
        .border(1.dp, Ui.c.line, Shape.l).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
    Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    Emblem(t.kind, 40.dp, Ui.c.ink)
    Column(Modifier.weight(1f)) {
        Say("${gameName(t.kind)} · $place", Type.titleSmall, lines = 1)
        Say(note, Type.bodySmall, color = Ui.c.text2)
    }
    if (onRemove != null) Button("Remove", kind = Btn.TEXT, small = true, onClick = onRemove)
}

/** A small button has air above and below for the finger, 48 dp in all. In a card it is no part of the margin: it reaches out of its place, unseen. */
private fun Modifier.noAir() = layout { m, k ->
    val p = m.measure(k); val air = if (p.height <= 48.dp.roundToPx()) 4.dp.roundToPx() else 0
    layout(p.width, p.height - 2 * air) { p.place(0, -air) }
}

/** The inside of an invitation bubble: as wide as every card in a chat and with the same margin, the drawing and the button on one edge, the [time] at the other. */
@Composable
internal fun InviteCard(message: Message, invite: GameInvite, time: @Composable () -> Unit) {
    val nav = LocalNav.current
    val all by LocalActs.current.graph.tables.rooms.collectAsStateWithLifecycle()
    val t = all[invite.room]
    val state = when {
        t == null -> if (message.mine) "Your invitation" else "Invitation to play"
        t.status == "lobby" -> "${t.seats.orEmpty().size} of ${players(t.maxSeats)}"
        t.status == "done" -> "Finished"
        t.myTurn() -> "Your turn"
        else -> "Playing"
    }
    Column(Modifier.asCard().padding(12.dp), Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.testTag("game-sign")) { Emblem(invite.game, 44.dp, androidx.compose.material3.LocalContentColor.current) }
            Column(Modifier.weight(1f)) {
                Say(gameName(invite.game), Type.titleSmall)
                Say(state, Type.bodySmall)
                // the timer as it is now when this phone knows the table, else as it was when the invitation was made
                (t?.clock ?: invite.clock.takeIf { it >= 0 })?.let { Say(clockWords(it), Type.bodySmall) }
            }
        }
        Timed(time) { Button(if (t == null) "Join" else "Open", Modifier.noAir(), Btn.TONAL, small = true) { nav.go(Page.Game(invite.room, invite.secret)) } }
    }
}

/** A word chain lies in the chat of two: with whom? */
@Composable
private fun ChainWith(onClose: () -> Unit) = app.relay.ui.Sheet(onClose) {
    val a = LocalActs.current; val nav = LocalNav.current; val all by remember { a.dao.chatListFlow() }.collectAsStateWithLifecycle(null)
    Say("Word chain with whom?", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
    val two = all.orEmpty().filter { it.chat.kind == app.relay.core.ChatKind.DIRECT && !it.chat.locked && app.relay.ui.writable(it) }
    two.forEach { x -> Item(x.shown, front = { app.relay.ui.Avatar(x.contact?.id ?: x.chat.id, x.shown, x.avatar, 40.dp) }) { onClose(); nav.go(Page.NewChain(x.chat.id)) } }
    if (all != null && two.isEmpty()) Say("It needs somebody you are connected with.", Type.body, Modifier.padding(20.dp), Ui.c.text2)
}
