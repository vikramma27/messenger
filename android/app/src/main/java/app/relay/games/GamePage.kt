package app.relay.games

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.Online
import app.relay.ui.Ask
import app.relay.ui.Btn
import app.relay.ui.Button
import app.relay.ui.Card
import app.relay.ui.Conversation
import app.relay.ui.Empty
import app.relay.ui.IconBtn
import app.relay.ui.Item
import app.relay.ui.LocalActs
import app.relay.ui.LocalNav
import app.relay.ui.Menu
import app.relay.ui.MenuItem
import app.relay.ui.Say
import app.relay.ui.Section
import app.relay.ui.Shape
import app.relay.ui.Sheet
import app.relay.ui.Skeleton
import app.relay.ui.Tap
import app.relay.ui.TopBar
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.explain
import app.relay.ui.gameName
import app.relay.ui.haptics
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import app.relay.core.Room as Table

@Composable
fun GamePage(room: String, secret: String) {
    val acts = LocalActs.current
    val nav = LocalNav.current
    val engine = acts.engine
    val tables = acts.graph.tables
    val all by tables.rooms.collectAsStateWithLifecycle()
    val online by engine.online.collectAsStateWithLifecycle()
    val t = all[room]
    val connected = online == Online.ON
    var failed by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }
    var talking by remember { mutableStateOf(false) }
    var rules by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    var inviting by remember { mutableStateOf(false) }
    var gone by remember { mutableStateOf(false) }
    val chat by produceState<String?>(null, room) { value = engine.tx { gameMessage(room)?.chat } }

    LaunchedEffect(room, connected) {
        if (gone) return@LaunchedEffect
        try {
            if (secret.isEmpty()) tables.load(room) else tables.join(room, secret) // joining twice is a reconnect
            failed = null
        } catch (x: CancellationException) {
            throw x
        } catch (x: Exception) {
            failed = explain(x)
        }
    }
    LaunchedEffect(room, talking) { if (!talking) engine.open.value = "game/$room" }
    DisposableEffect(room) { onDispose { engine.open.value = null } }
    TurnSound(t?.myTurn())

    val tap = haptics()
    fun run(block: suspend () -> Unit) {
        if (sending) return
        sending = true
        acts.run { try { block() } finally { sending = false } }
    }
    fun send(move: JsonObject) {
        if (move.str("type") == "roll") tap.play(Tap.START)
        run { tables.act(room, move) }
    }
    fun leave() {
        gone = true
        acts.run(onDone = { nav.back() }) { graph.tables.leave(room) }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(t?.let { gameName(it.kind) } ?: "Game", { nav.back() }) {
            if (chat != null) IconBtn(R.drawable.ic_chat_bubble, "Open chat") { talking = true }
            if (t != null) Menu(
                listOf(
                    MenuItem("Rules", R.drawable.ic_help) { rules = true },
                    when (t.status) {
                        "playing" -> MenuItem("Resign", R.drawable.ic_logout, true) { leaving = true }
                        "lobby" -> MenuItem("Leave table", R.drawable.ic_logout, true) { leaving = true }
                        else -> MenuItem("Remove game", R.drawable.ic_delete, true) { leave() }
                    },
                ),
            )
        }
        if (!connected) Say("Offline. The game goes on when you are back.", Type.bodySmall, Modifier.fillMaxWidth().background(Ui.c.surface2).padding(horizontal = 16.dp, vertical = 8.dp), Ui.c.warn)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            val why = failed
            when {
                t == null && why != null -> Empty("This table is not open", why)
                t == null -> Skeleton(4)
                t.status == "lobby" -> Lobby(t, sending || !connected, { op, seat -> run { tables.op(room, op, seat) } }, { inviting = true }, { leaving = true })
                else -> {
                    val names = seatNames(t)
                    val busy = sending || !connected || t.status != "playing"
                    val header: @Composable () -> Unit = { if (t.status == "done") Finished(t, names, sending || !connected) { run { tables.op(room, "rematch") } } }
                    when (t.kind) {
                        "ludo" -> Homeward(t, names, busy, ::send, header)
                        "vannam" -> Shades(t, names, busy, ::send, header)
                        "santhai" -> Bazaar(t, names, busy, ::send, header)
                        else -> Empty("Unknown game", "Update the app to play it.")
                    }
                }
            }
        }
    }

    val home = chat
    if (talking && home != null) Sheet({ talking = false }) {
        Box(Modifier.fillMaxWidth().weight(1f, fill = false)) { Conversation(home, null, embedded = true) }
    }
    if (rules && t != null) Sheet({ rules = false }, full = false) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), Arrangement.spacedBy(10.dp)) {
            Say("How to play ${gameName(t.kind)}", Type.title)
            rulesOf(t.kind).forEach { Say(it, Type.body) }
        }
    }
    if (inviting && t != null) Sheet({ inviting = false }) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Section("Send the invitation to")
            ChatRows(chatTargets(), true) { to ->
                inviting = false
                acts.run { chats.inviteToGame(to, t); say("Invitation sent.") }
            }
        }
    }
    if (leaving && t != null) {
        val playing = t.status == "playing"
        Ask(
            if (playing) "Resign this game?" else "Leave this table?",
            if (playing) "You cannot come back to it. The others play on." else "You can join again from the invitation while it has a free seat.",
            if (playing) "Resign" else "Leave",
            onNo = { leaving = false },
        ) { leaving = false; leave() }
    }
}

@Composable
private fun Lobby(t: Table, busy: Boolean, op: (String, Int) -> Unit, onInvite: () -> Unit, onLeave: () -> Unit) {
    val names = seatNames(t)
    val host = t.you >= 0 && t.you == t.host
    val seats = t.seats.orEmpty()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(bottom = 16.dp), Arrangement.spacedBy(8.dp)) {
            GameHead(t.kind, if (seats.size < t.maxSeats) "${seats.size} of ${t.maxSeats} seats are taken. The game can start with ${t.minSeats}." else "All ${t.maxSeats} seats are taken.")
            Section("Seats")
            Card {
                for (i in 0 until t.maxSeats) {
                    val s = seats.getOrNull(i)
                    if (s == null) Item("Open seat", "Waiting for someone to join")
                    else Item(
                        nameAt(names, i),
                        listOf(if (i == t.host) "Host" else if (s.bot) "Computer player" else "Guest", t.presence(i)).filter { it.isNotEmpty() }.joinToString(" · "),
                        end = {
                            if (host && s.bot) Button("Remove", kind = Btn.TEXT, small = true, enabled = !busy) { op("removeBot", i) }
                            Mark(i, 20.dp)
                        },
                    )
                }
            }
            Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
                if (host) {
                    if (seats.size < t.minSeats) Say("At least ${t.minSeats} players are needed to start.", Type.bodySmall, color = Ui.c.text2)
                    Button("Start the game", enabled = !busy && seats.size >= t.minSeats) { op("start", 0) }
                    if (seats.size < t.maxSeats) Button("Add a computer player", kind = Btn.TONAL, enabled = !busy) { op("addBot", 0) }
                } else Say("Waiting for the host to start.", Type.body, color = Ui.c.text2)
                if (seats.size < t.maxSeats) Button("Send an invitation", kind = Btn.TONAL, onClick = onInvite)
                Button("Leave table", kind = Btn.TEXT, onClick = onLeave)
            }
        }
    }
}

@Composable
private fun Finished(t: Table, names: List<String>, busy: Boolean, again: () -> Unit) {
    val result = t.game?.obj("result") ?: return
    val scores = result.ints("scores")
    Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().clip(Shape.l).background(Ui.c.surface).padding(16.dp), Arrangement.spacedBy(6.dp)) {
        Say("${nameAt(names, result.int("winner"))} won", Type.title)
        result.ints("ranks").forEachIndexed { place, seat ->
            val score = scores.getOrNull(seat)?.let { if (t.kind == "vannam") " · $it points left" else " · worth $it coins" } ?: ""
            Say("${place + 1}. ${nameAt(names, seat)}$score", Type.body)
        }
        if (t.you >= 0 && t.you == t.host) Button("Play again", enabled = !busy, onClick = again)
        else Say("The host can set up another round.", Type.bodySmall, color = Ui.c.text2)
    }
}

/** Three ticks when the turn comes to this person while they look at the table. */
@Composable
private fun TurnSound(mine: Boolean?) {
    val context = LocalContext.current
    val life = LocalLifecycleOwner.current.lifecycle
    var was by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(mine) {
        if (mine == null) return@LaunchedEffect
        if (was == false && mine && life.currentState.isAtLeast(Lifecycle.State.RESUMED)) chime(context)
        was = mine
    }
}

private fun chime(context: Context) {
    val audio = context.getSystemService(AudioManager::class.java)
    if (audio.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
    val how = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    MediaPlayer.create(context, R.raw.turn, how, audio.generateAudioSessionId())?.apply {
        setOnCompletionListener { it.release() }
        start()
    }
}

private fun rulesOf(kind: String): List<String> = when (kind) {
    "ludo" -> listOf(
        "Roll a six to bring a piece out of its base. Move it clockwise round the ring and up your own lane to the centre.",
        "Landing on another player's piece sends it back to base, except on the safe squares.",
        "Two pieces of one colour on a square block the way for everyone else.",
        "You roll again after a six, after sending a piece back, or after bringing one home. A third six in a row loses the turn.",
        "The centre needs an exact roll. The first to bring all four pieces home wins.",
    )
    "vannam" -> listOf(
        "Play a card that matches the colour, the number or the sign of the top card.",
        "Skip passes over the next player, Turn-around reverses the order, and Draw two makes the next player take two and miss a turn.",
        "Any colour lets you choose the colour. The draw four kind can be played only when you hold nothing in the colour in play.",
        "If you cannot or do not want to play, draw one card. Play it if it fits, or pass.",
        "When you are about to hold one card, press Last card! before you play. If you forget, another player can catch you and you draw two.",
        "The first to empty their hand wins. Cards left in other hands count as points against them.",
    )
    else -> listOf(
        "Everyone starts with 1500 coins and collects 200 on passing Threshold.",
        "Land on an unowned lot to buy it, or let it go to auction. Others pay rent when they land on your lot.",
        "Owning a whole colour doubles its plain rent and lets you build stalls evenly, then a warehouse.",
        "You can sell buildings at half price, mortgage lots and trade with other players.",
        "In Customs you can pay 50 coins, use a pardon card or try to roll a double. The third miss costs 50.",
        "If you cannot pay, raise coins or declare bankruptcy. After 25 rounds the highest worth wins, or sooner when one player is left.",
    )
}
