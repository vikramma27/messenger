package app.relay.games

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.core.GameInvite
import app.relay.core.Message
import app.relay.ui.Btn
import app.relay.ui.Button
import app.relay.ui.HomeBar
import app.relay.ui.LocalActs
import app.relay.ui.LocalNav
import app.relay.ui.Page
import app.relay.ui.Say
import app.relay.ui.Section
import app.relay.ui.Shape
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.Dyed
import app.relay.ui.cloth
import app.relay.ui.gameName
import app.relay.core.Room as Table

/** All games, in the order in which they are shown. */
val gameKinds = listOf("words", "beads", "ludo", "vannam", "santhai")

@Composable fun gameDye(kind: String) = Ui.c.dyes[when (kind) { "ludo" -> 0; "vannam" -> 4; "words" -> 5; "beads" -> 1; else -> 2 }]

/** The cloth at the top of a new game and of its lobby. */
@Composable
fun GameHead(kind: String, line: String) = Dyed(gameDye(kind)) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(Shape.l).cloth(Ui.dye.cloth).padding(22.dp), Arrangement.spacedBy(20.dp), Alignment.CenterVertically) {
        Emblem(kind, 104.dp, Ui.dye.onCloth)
        Column(Modifier.weight(1f)) { Say(crowd(kind), Type.label, color = Ui.dye.onCloth); Say(line, Type.body, Modifier.padding(top = 4.dp), Ui.dye.onCloth) }
    }
}

/** What a game is about, in one breath. */
fun about(kind: String) = when (kind) {
    "ludo" -> "Bring your four pieces around the ring and home. Landing on somebody sends them back."
    "words" -> "Find the hidden word of five letters. Everybody guesses at the same time."
    "beads" -> "Let your beads fall and be the first with four in a line."
    "vannam" -> "Match the colour or the number and be the first with an empty hand."
    else -> "Buy streets, build, trade, and be the last with money."
}

private fun players(n: Int) = if (n == 1) "1 player" else "$n players"

fun crowd(kind: String) = when (kind) { "ludo" -> "2 to 4 people"; "words" -> "1 to 6 people"; "beads" -> "2 people"; else -> "2 to 6 people" }

@Composable
fun PlayTab() {
    val acts = LocalActs.current
    val nav = LocalNav.current
    val all by acts.graph.tables.rooms.collectAsStateWithLifecycle()
    val chats by remember { acts.dao.chatListFlow() }.collectAsStateWithLifecycle(emptyList())
    val homes by produceState(emptyMap<String, String>(), all.keys) {
        value = acts.engine.tx { all.keys.mapNotNull { id -> gameMessage(id)?.let { id to it.chat } }.toMap() }
    }
    fun place(t: Table) = chats.firstOrNull { it.chat.id == homes[t.id] }?.title
        ?: if (t.seats.orEmpty().any { it.bot }) "Against the app" else if (t.seats.orEmpty().size == 1 && t.status != "lobby") "On your own" else "Table"

    Column(Modifier.fillMaxSize()) {
        HomeBar("Play")
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
                val tables = all.values.sortedBy { it.id }
                val mine = tables.filter { it.myTurn() }
                if (mine.isNotEmpty()) Section("Your turn")
                mine.forEach { t -> Dyed(homes[t.id] ?: t.id) { TurnCard(t, place(t)) { nav.go(Page.Game(t.id)) } } }
                listOf("Waiting for others" to tables.filter { it.status == "playing" && !it.myTurn() }, "Waiting to start" to tables.filter { it.status == "lobby" }).forEach { (title, list) ->
                    if (list.isNotEmpty()) Section(title)
                    list.forEach { t -> TableRow(t, place(t), if (t.status == "lobby") "${t.seats.orEmpty().size} of ${players(t.maxSeats)}" else if (t.kind == "words") "The others are still guessing" else turnWords(seatNames(t), t.game?.int("turn") ?: -1)) { nav.go(Page.Game(t.id)) } }
                }
                Section(if (tables.isEmpty()) "Start a game with people you know" else "Start a game")
                val large = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f
                @Composable fun tile(kind: String, modifier: Modifier) = Dyed(gameDye(kind)) {
                    val ink = Ui.dye.onCloth
                    val make = Modifier.clip(Shape.l).cloth(Ui.dye.cloth).clickable(role = Role.Button, onClickLabel = "Start ${gameName(kind)}") { nav.go(Page.NewGame(kind)) }
                    if (large) Row(modifier.then(make).fillMaxWidth().padding(16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { Emblem(kind, 64.dp, ink); Column { Say(gameName(kind), Type.title, color = ink); Say(crowd(kind), Type.caption, color = ink) } }
                    else Column(modifier.then(make).padding(horizontal = 8.dp, vertical = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) { Emblem(kind, 76.dp, ink); Say(gameName(kind), Type.titleSmall, Modifier.padding(top = 14.dp), ink, 1); Say(crowd(kind), Type.caption, color = ink, lines = 1) }
                }
                if (large) Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp)) { gameKinds.forEach { tile(it, Modifier) } }
                else Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp)) {
                    listOf(2, 3).fold(gameKinds) { left, n -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { left.take(n).forEach { tile(it, Modifier.weight(1f)) } }; left.drop(n) }
                }
                if (tables.isEmpty()) Say("Everybody plays on their own phone and in their own time. An invitation appears in the chat you choose. You can also play against the app.", Type.body, Modifier.padding(20.dp), Ui.c.text2)
                val done = tables.filter { it.status == "done" }
                HeadToHeadSection(done.size)
                if (done.isNotEmpty()) Section("Finished")
                done.forEach { t ->
                    val names = seatNames(t)
                    val result = t.game?.obj("result")?.let { outcome(t.kind, it, names) } ?: "Finished"
                    TableRow(t, place(t), result, { acts.run { graph.tables.leave(t.id) } }) { nav.go(Page.Game(t.id)) }
                }
            }
        }
    }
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
        Row(Modifier.padding(top = 10.dp, bottom = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Mark(t.you); Say(if (t.kind == "words") "You are still guessing" else "You are the ${shapeNames[t.you.coerceIn(0, 5)]}", Type.label) }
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

/** The inside of an invitation bubble. */
@Composable
fun InviteCard(message: Message, invite: GameInvite) {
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
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Emblem(invite.game, 40.dp, androidx.compose.material3.LocalContentColor.current)
            Column {
                Say(gameName(invite.game), Type.titleSmall)
                Say(state, Type.bodySmall)
            }
        }
        Button(if (t == null) "Join" else "Open", kind = Btn.TONAL, small = true) { nav.go(Page.Game(invite.room, invite.secret)) }
    }
}
