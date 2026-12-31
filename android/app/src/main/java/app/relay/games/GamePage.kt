package app.relay.games

import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import app.relay.core.mono
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.drawBehind
import app.relay.ui.Motion
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.togetherWith
import androidx.compose.animation.scaleOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import app.relay.ui.Toggle
import app.relay.ui.Segment
import androidx.compose.ui.platform.testTag
import app.relay.work.Volume
import kotlinx.coroutines.delay
import kotlin.math.sqrt
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.SoundPool
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.Online
import app.relay.core.Refused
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
import app.relay.ui.fades
import app.relay.ui.Shape
import app.relay.ui.Sheet
import app.relay.ui.Skeleton
import app.relay.ui.Tap
import app.relay.ui.TopBar
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.Whole
import app.relay.ui.Page
import app.relay.ui.explain
import app.relay.ui.gameName
import app.relay.ui.haptics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import app.relay.core.Room as Table
import androidx.compose.ui.draw.clipToBounds

/** What resigning means for the [players] who still sit there: of two, the other one has won. */
internal fun resigning(players: Int) = if (players <= 2) "You cannot come back to it. The other player wins." else "You cannot come back to it. The others play on."

@Composable
fun GamePage(room: String, secret: String) {
    val acts = LocalActs.current
    val nav = LocalNav.current
    val engine = acts.engine
    val tables = acts.graph.tables
    val all by tables.rooms.collectAsStateWithLifecycle()
    val online by engine.online.collectAsStateWithLifecycle()
    // On the way out of a table that was left the page stays as it was: no grey rows of a table that is only being fetched.
    var gone by remember { mutableStateOf(false) }
    val last = remember { arrayOfNulls<Table>(1) }
    val t = all[room]?.also { last[0] = it } ?: last[0].takeIf { gone }
    val closed = tables.closed.collectAsStateWithLifecycle().value[room]
    val connected = online == Online.ON
    val hints = engine.settings.collectAsStateWithLifecycle().value.gameHints
    val shadesKnown = engine.settings.collectAsStateWithLifecycle().value.shadesKnown
    val liveAll by tables.live.collectAsStateWithLifecycle()
    val liveHere = remember(liveAll[room]) { liveAll[room].orEmpty().mapValues { (_, l) -> Sign(l.what, l.value, l.at) } }
    fun hint(on: Boolean) = acts.run { engine.save { it.copy(gameHints = on) } }
    var failed by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }
    var talking by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) } // back from a page opened in the chat shows the chat again
    var rules by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    var inviting by remember { mutableStateOf(false) }
    val chat by produceState<String?>(null, room) { value = engine.tx { gameMessage(room)?.chat } }

    LaunchedEffect(room, connected) {
        if (gone) return@LaunchedEffect
        try {
            if (secret.isEmpty()) tables.load(room) else tables.join(room, secret) // joining twice is a reconnect
            failed = null
        } catch (x: CancellationException) {
            throw x
        } catch (x: Exception) {
            failed = whyNot(x)
        }
    }
    // Seated before this app knew four words (it was updated meanwhile): the table is told, so that the next round can be one of them.
    val tellsFour = connected && t != null && t.four != null && t.status != "playing" && t.seats?.getOrNull(t.you)?.let { !it.four || !it.alone || !it.turns && t.letters != null } == true
    LaunchedEffect(room, tellsFour) { if (tellsFour) runCatching { tables.join(room, t!!.secret) } }
    LaunchedEffect(room, talking) { if (!talking) engine.open.value = "game/$room" } // a page opened from the chat, and back
    // The others are told that this person is here when the page has been drawn: an opening that begins sooner would be missed.
    LaunchedEffect(room) { repeat(4) { withFrameMillis { } }; tables.stands(room, true) }
    DisposableEffect(room) { onDispose { tables.stands(room, false) } }
    // Coming from a chat (its "Join"), the keyboard of that chat must not stay open over the table.
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val view = LocalView.current
    LaunchedEffect(room) { focus.clearFocus(true); keyboard?.hide(); ViewCompat.getWindowInsetsController(view)?.hide(WindowInsetsCompat.Type.ime()) }
    val callRoom = LocalCallRoom.current
    val roomCards = remember(room) { mutableStateOf<List<SeatChip>>(emptyList()) }
    // My turn comes while a face is shown large: the board is given back its room.
    val myTurnNow = t?.myTurn() == true
    LaunchedEffect(myTurnNow) { if (myTurnNow) callRoom?.grown?.value = null }
    DisposableEffect(room) { onDispose { engine.open.compareAndSet("game/$room", null) } } // the next page may be there already, also another table
    // The screen going off or another app in front ends being at the table at once, not only when the whole app stops.
    // Opening the table again (the page, or the app coming back to it) is being back: the app stops playing for this person.
    val owner = LocalLifecycleOwner.current
    var opened by remember(room) { mutableStateOf(true) }
    LaunchedEffect(opened, t?.seats?.getOrNull(t.you)?.auto) {
        if (!opened || t == null) return@LaunchedEffect
        if (t.seats?.getOrNull(t.you)?.auto == true) runCatching { tables.back(room) }
        opened = false
    }
    DisposableEffect(owner) {
        val watch = androidx.lifecycle.LifecycleEventObserver { _, ev ->
            if (ev == androidx.lifecycle.Lifecycle.Event.ON_START) { tables.shown(true); opened = true } else if (ev == androidx.lifecycle.Lifecycle.Event.ON_STOP) tables.shown(false)
        }
        owner.lifecycle.addObserver(watch)
        onDispose { owner.lifecycle.removeObserver(watch); tables.shown(true) }
    }
    val soon = startsSoon(t)
    TurnSound(t?.takeIf { !it.atOnce }?.let { it.myTurn() && it.game?.str("soon") != "draw" }, soon) // where the table draws for me, there is nothing for me to do
    // Whoever has seen this game run and comes back finds the board as it stands: nothing is laid out before their eyes again.
    val back = remember(room, t?.status) { t?.status == "playing" && tables.cameBack(room) }
    LaunchedEffect(room, t?.status) { if (t != null) tables.showed(room, t.status == "playing") }
    val reel = t?.let { rememberReel(it) }
    remember(reel) { reel.also { if (back) it?.skip() } }
    val faces = t?.let { seatPictures(it) }.orEmpty()
    val called = t?.let { seatNames(it) }.orEmpty()
    val begin = rememberBegin(t, { t?.seats.orEmpty().mapIndexed { i, s -> Starter(i, nameAt(called, i), if (s.bot) null else s.account, faces.getOrNull(i)) } }, { t?.let { firstWords(it, called) }.orEmpty() }, callRoom != null)
    if (t != null && (t.status == "lobby" || begin != null)) BeginningSounds(begin)
    val skipped = remember(room) { mutableLongStateOf(-1L) }
    if (t != null) GameSounds(t, reel) { skipped.longValue == it }
    // Four words: what the other one types is asked for when the table is opened, and nobody types here once it is left.
    val drafts = tables.drafts.collectAsStateWithLifecycle().value[room].orEmpty()
    DisposableEffect(room) { onDispose { tables.noDrafts(room) } }

    val tap = haptics()
    val still = Ui.still
    fun run(block: suspend () -> Unit) {
        if (sending) return
        sending = true
        acts.run { try { block() } finally { sending = false } }
    }
    // What the host chooses before the start goes out in the order of the taps, and the start after it: a quick second tap was lost while the first
    // was still on its way. The page shows a choice at once; one that the service refuses goes back.
    val lane = remember(room) { Mutex() }
    var chosen by remember(room) { mutableStateOf(Chosen()) }
    fun choose(next: Chosen, block: suspend () -> Unit) {
        chosen = next.copy(open = chosen.open + 1)
        acts.run { try { lane.withLock { block() } } finally { chosen = if (chosen.open <= 1) Chosen() else chosen.copy(open = chosen.open - 1) } }
    }
    fun send(move: JsonObject) {
        if (move.str("type") == "roll") tap.play(Tap.START)
        run {
            // A touch in the same instant in which the table goes on by itself (a card is drawn or kept) comes too late, and that is no fault to speak of.
            try { tables.act(room, move) } catch (x: Refused) { if (t?.kind != "vannam" || x.code != "not_your_turn" && x.code != "illegal_action") throw x else tables.load(room) }
        }
    }
    fun leave() {
        if (gone) return
        gone = true
        acts.run(onDone = { if ((nav.stack.lastOrNull() as? Page.Game)?.room == room) nav.back() }) { try { graph.tables.leave(room) } catch (x: Exception) { gone = false; throw x } }
    }

    Column(Modifier.fillMaxSize()) {
        val runs = t != null && t.status == "playing" && t.kind in gameKinds
        // While a game runs, all news stands in the bar in place of its name: nothing below it ever moves.
        TopBar(t?.let { gameName(it.kind) } ?: "Game", { nav.back() }, soft = false, news = if (runs && t != null) { name -> TurnNews(t, seatNames(t), connected, sending || !connected, { run { tables.nudge(room) } }, { seat -> run { tables.op(room, "call", seat) } }, { run { tables.back(room) } }, { run { tables.playFor(room) } }, name) } else null) {
            if (chat != null) IconBtn(R.drawable.ic_chat_bubble, "Open chat") { talking = true }
            if (t != null) Menu(
                listOfNotNull(
                    if (t.canNudge) MenuItem("Nudge", R.drawable.ic_notifications) { run { tables.nudge(room) } } else null,
                    if (t.canPlayFor) MenuItem(playForWords(t), R.drawable.ic_casino) { run { tables.playFor(room) } } else null,
                    if (t.kind in gameKinds) MenuItem("Rules", R.drawable.ic_help) { rules = true } else null,
                    if (hintOf(t.kind, t.solo()) == null) null else MenuItem(if (hints) "Turn hints off" else "Turn hints on", R.drawable.ic_lightbulb) { hint(!hints) },
                    when (t.status) {
                        "playing" -> MenuItem(if (soon) "Leave table" else "Resign", R.drawable.ic_logout, true) { leaving = true }
                        "lobby" -> MenuItem("Leave table", R.drawable.ic_logout, true) { leaving = true }
                        else -> MenuItem("Remove game", R.drawable.ic_delete, true) { leave() }
                    },
                ),
            )
        }
        if (!connected && !runs) Say(OFFLINE, Type.bodySmall, Modifier.fillMaxWidth().background(Ui.c.surface2).padding(horizontal = 16.dp, vertical = 8.dp), Ui.c.warn)
        if (t != null && !runs) TableNotes(t, seatNames(t))
        // the clock in seconds lives on the stage (TurnClock); the total is the table's own
        // A touch of the table is being back when the app plays for this person; the touch itself goes on to the board.
        val auto = t?.seats?.getOrNull(t.you)?.auto == true
        Box(Modifier.weight(1f).fillMaxWidth().testTag("table-board").then(if (auto) Modifier.pointerInput(room) {
            awaitPointerEventScope { while (true) { if (awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial).changes.any { it.pressed }) acts.run { tables.back(room) } } }
        } else Modifier)) { CompositionLocalProvider(
            // the clock counts from when the news was heard (clockOf does that with got)
            LocalReel provides reel, LocalTurnClock provides clockOf(t, connected, (t?.clock ?: 0) * 1000L), LocalTurnSeconds provides (t?.takeIf { it.status == "playing" }?.clock ?: 0),
            LocalTurnMark provides t?.let { TurnMark(it.rev, it.seats.orEmpty().sumOf { s -> s.played }) },
            // Live: who has the table open, and what their hands are doing; my own hand is told to them.
            LocalHere provides (if (connected && t != null && t.here.isNotEmpty()) atTable(t) else null),
            LocalSigns provides liveHere,
            LocalTell provides { what, value -> if (what != "draft") tables.tell(room, what, value) else if (value < 0) tables.askDrafts(room) else tables.draft(room, value) },
            LocalDrafts provides (if (connected) drafts else emptyMap()),
            LocalSkipped provides skipped,
            LocalBeginning provides begin,
            LocalCameBack provides back,
            LocalRoomCards provides roomCards,
            LocalEnding provides t?.let { x -> val who = seatNames(x); remember(x, who) { endingOf(x, who) } },
        ) { TableWithRoom(callRoom, t?.let { roomCardsOf(it, seatNames(it), roomCards.value, reel?.playing == true) }.orEmpty(), t?.kind.orEmpty(), t == null || t.status == "lobby", t?.status == "done" && reel?.playing != true) {
            val why = failed
            when {
                t == null && closed != null -> Empty("This table is closed", "It was closed or left while this phone was away. $CLOSES", action = "Back") { tables.forget(room); nav.back() }
                t == null && why != null -> Empty("This table is not open", why)
                t == null -> Skeleton(4)
                t.kind == "santhai" -> Empty("This game is no longer part of the app", "It was taken out, so this old table cannot be opened. The other games are on the Play page.") // tables from before may still lie on a phone
                t.kind !in gameKinds -> Empty("Unknown game", "This table is for a game this app does not know yet. Update the app to play it.")
                // The start is one movement: the lobby steps back and the board comes forward in its place.
                else -> AnimatedContent(t.status == "lobby", transitionSpec = {
                    // The lobby gives way at once: the opening cloth of the board is the shared count-in, on both phones.
                    if (still || !targetState) EnterTransition.None togetherWith ExitTransition.None
                    else fadeIn(tween(160)) togetherWith fadeOut(tween(160))
                }, modifier = Modifier.clipToBounds(), label = "start") { lobby -> if (lobby) Lobby(chosen.on(t), seatNames(t), sending || !connected, { op, seat -> run { lane.withLock { tables.op(room, op, seat) } } }, { wait -> run { lane.withLock { tables.begin(room, wait, call = callRoom == null) } } }, { on -> choose(chosen.copy(twist = on)) { tables.twist(room, on) } }, { on -> choose(chosen.copy(four = on)) { tables.four(room, on) } }, { seconds -> choose(chosen.copy(clock = seconds)) { tables.clock(room, seconds) } }, { inviting = true }, { leaving = true }, hints, { hint(it) }, !connected, faces, { n -> choose(chosen.copy(letters = n)) { tables.letters(room, n) } }) else {
                    val names = seatNames(t)
                    val busy = sending || !connected || t.status != "playing" || soon
                    // The result waits until the board has played the last move: never two big scenes at once.
                    val header: @Composable () -> Unit = { if (t.status == "done" && reel?.playing != true) Finished(t, names, sending || !connected, { run { tables.op(room, "again") } }) { run { tables.op(room, "rematch") } } }
                    when (t.kind) {
                        "words" -> if (t.fourWords) FourWords(t, names, busy, { send(it) }, header, hints) else Hushword(t, names, busy, { send(it) }, header, hints)
                        "beads" -> Beadfall(t, names, busy, { send(it) }, header, hints)
                        "ludo" -> Homeward(t, names, busy, { send(it) }, header, hints)
                        "carrom" -> Rosewood(t, names, busy, { send(it) }, header, hints)
                        "pairs" -> Twofold(t, names, busy, { send(it) }, header, hints, ownBest(t)) { runCatching { tables.load(room) } }
                        "boxes" -> Hemline(t, names, busy, { send(it) }, header, hints)
                        else -> Shades(t, names, busy, { send(it) }, header, first = !shadesKnown) { acts.run { engine.save { it.copy(shadesKnown = true) } } }
                    }
                    // The app plays for me, or the whole table rests: the board stays where it is under a quiet veil that says how to go on.
                    val mineAuto = t.seats?.getOrNull(t.you)?.auto == true
                    if (t.status == "playing" && (t.resting || mineAuto)) Resting(t.resting, t.fourWords, t.kind == "vannam")
                } }
            }
        } } }
    }

    val home = chat
    if (talking && home != null) Sheet({ talking = false }, own = true, flush = true) {
        Box(Modifier.fillMaxWidth().weight(1f, fill = false)) { Conversation(home, null, embedded = true) }
    }
    if (rules && t != null) Sheet({ rules = false }, full = false, own = true) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), Arrangement.spacedBy(10.dp)) {
            Say("How to play ${gameName(t.kind)}", Type.title)
            if (t.fourNow()) (if (t.solo()) aloneRules else if (t.turnsNow()) turnRules else fourRules).forEach { Say(it, Type.body) } else {
                rulesOf(t.kind, t.twist != false).forEach { Say(it, Type.body) }
                if (t.four == true && t.status == "lobby") Say("When two or more of you play, it is four words, one after the other, on rows you share.", Type.body)
            }
            Say("Turn timer", Type.titleSmall, Modifier.padding(top = 6.dp))
            Say("${clockWords(t.clock)}. ${clockNote(t.clockKind(), t.clock)}", Type.body)
            hintOf(if (t.fourNow()) FOUR else t.kind, t.solo())?.let { Say("Hints", Type.titleSmall, Modifier.padding(top = 6.dp)); Say("$it They are ${if (hints) "on" else "off"} on this phone. The others at the table do not see them.", Type.body) }
        }
    }
    if (inviting && t != null) Sheet({ inviting = false }, own = true) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Section("Send the invitation to")
            ChatRows(chatTargets(), true) { to ->
                inviting = false
                acts.run { chats.inviteToGame(to, t); say("Invitation sent.") }
            }
        }
    }
    if (leaving && t != null) {
        val playing = t.status == "playing" && !soon // during the opening nothing was played: nobody loses
        Ask(
            if (playing) "Resign this game?" else "Leave this table?",
            if (playing) resigning(t.seats.orEmpty().count { !it.left }) else "You can join again from the invitation while it has a free seat.",
            if (playing) "Resign" else "Leave",
            onNo = { leaving = false },
        ) { leaving = false; leave() }
    }
}

/** What the host has chosen before the start and the service has not answered yet; [open]: how many answers are still to come. */
private data class Chosen(val twist: Boolean? = null, val four: Boolean? = null, val clock: Int? = null, val letters: Int? = null, val open: Int = 0) {
    fun on(t: Table) = if (open == 0) t else t.copy(twist = twist ?: t.twist, four = four ?: t.four, clock = clock ?: t.clock, letters = letters ?: t.letters)
}

/** The photos of those who sit at the table, in the order of the seats; null: they have none, or this phone does not know them. */
@Composable
private fun seatPictures(t: Table): List<String?> {
    val engine = LocalActs.current.engine; val me by engine.me.collectAsStateWithLifecycle()
    val seats = t.seats.orEmpty().map { it.account }
    val known by produceState(emptyMap<String, String?>(), seats) { value = engine.tx { seats.associateWith { contact(it)?.avatar } } }
    return seats.mapIndexed { i, id -> if (i == t.you) me?.picture else known[id] }
}

@Composable
internal fun Lobby(t: Table, names: List<String>, busy: Boolean, op: (String, Int) -> Unit, onStart: (Boolean) -> Unit, onTwist: (Boolean) -> Unit, onFour: (Boolean) -> Unit, onClock: (Int) -> Unit, onInvite: () -> Unit, onLeave: () -> Unit, hints: Boolean, onHints: (Boolean) -> Unit, offline: Boolean = busy, pictures: List<String?> = emptyList(), onLetters: (Int) -> Unit = {}) {
    val still = Ui.still
    val host = t.you >= 0 && t.you == t.host
    val seats = t.seats.orEmpty()
    val c = Ui.c
    // The start stays in a bar at the bottom: on a tall phone the seats, rules and hints would push it out of sight.
    val at = rememberScrollState()
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
    Column(Modifier.weight(1f).fillMaxWidth().fades(at).verticalScroll(at), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(bottom = 16.dp), Arrangement.spacedBy(8.dp)) {
            GameHead(t.kind, if (seats.size < t.maxSeats) "${seats.size} of ${t.maxSeats} seats ${if (seats.size == 1) "is" else "are"} taken." + if (seats.size < t.minSeats) " The game can start with ${t.minSeats}." else if (host) " You can start now." else " The host can start now." else if (t.maxSeats == 2) "Both seats are taken." else "All ${t.maxSeats} seats are taken.")
            // The seats hang from the hem of that cloth. With large letters no name has room on a tag: then they are a list.
            val listed = LocalDensity.current.fontScale > 1.3f
            if (!listed) Tags(t, names, pictures, 16.dp, busy) { op("removeBot", it) }
            LobbyScore(t, names)
            if (listed) Section("Seats")
            if (listed) Card {
                // Who sat here before this page was opened does not come in again; who takes a seat that became free does.
                val here = remember { intArrayOf(seats.size) }
                androidx.compose.runtime.SideEffect { here[0] = minOf(here[0], seats.size) }
                for (i in seats.indices) {
                    val s = seats[i]
                    // Somebody sits down: their row slides in and their mark is set down with a little bounce.
                    val sat = remember(i) { Animatable(if (still || i < here[0]) 1f else 0f) }
                    LaunchedEffect(i) { if (sat.value < 1f) sat.animateTo(1f, Motion.tie()) }
                    Box(Modifier.graphicsLayer { val k = sat.value; translationX = (1 - k) * 48.dp.toPx(); alpha = k.coerceIn(0f, 1f) }) { Item(
                        nameAt(names, i),
                        listOf(if (i == t.host) "Host" else if (s.bot) "Computer player" else "Guest", t.presence(i)).filter { it.isNotEmpty() }.joinToString(" · "),
                        end = {
                            if (host && s.bot) Button("Remove", kind = Btn.TEXT, small = true, enabled = !busy) { op("removeBot", i) }
                            Box(Modifier.graphicsLayer { val k = settle(sat.value.coerceIn(0f, 1f)); scaleX = 0.3f + 0.7f * k; scaleY = 0.3f + 0.7f * k }) { Mark(i, 20.dp) }
                        },
                    ) }
                }
                // The free seats in one row, each with the outline of the sign that whoever comes will have.
                val open = t.maxSeats - seats.size
                if (open > 0) Item(if (open == 1) "1 open seat" else "$open open seats", "Waiting for someone to join", end = {
                    val line = c.lineStrong
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { for (i in seats.size until minOf(t.maxSeats, seats.size + 5)) androidx.compose.foundation.Canvas(Modifier.size(20.dp)) { seatShape(i, center, size.minDimension * 0.4f, line, androidx.compose.ui.graphics.drawscope.Stroke(1.6.dp.toPx())) } }
                })
            }
            if (t.twist != null && t.kind != "words") {
                Section("Rules")
                Card {
                    val (name, what) = twistOf(t.kind)
                    if (host) Toggle(name, what, t.twist == true, !offline) { onTwist(it) }
                    else Item(if (t.twist == true) name else "Plain rules", if (t.twist == true) what else "The host has switched the twist off.")
                }
            }
            if (t.four != null) {
                // One person alone at a service from before that: it would still give them one word, so nothing else is promised.
                val now = seats.size != 1 || seats[0].alone
                Section(if (now) "Words" else "Two or more players")
                val fourWhat = if (seats.size == 1 && now) aloneWhat else if (t.turnsNow()) turnsWhat else sharedWhat
                Card {
                    if (host) Toggle("Four words in a row", fourWhat, t.four == true, !offline) { onFour(it) }
                    else Item(if (t.four == true) "Four words in a row" else "One word", if (t.four == true) fourWhat else "The host has chosen one word, each of you on your own rows.", modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    // Said only where it matters: several sit here, and one of them would not see it.
                    val old = if (t.four == true && seats.size >= 2) seats.indices.firstOrNull { it != t.you && !seats[it].bot && !seats[it].four } else null
                    if (old != null) Say("The app of ${nameAt(names, old)} is older and does not know four words. You play for one word.", Type.bodySmall, Modifier.padding(horizontal = 16.dp, vertical = 10.dp).semantics { liveRegion = LiveRegionMode.Polite }, Ui.c.text2)
                    if (t.four == true && t.letters != null) {
                        if (host) LettersChoice(t.letters!!) { if (!offline) onLetters(it) } else Item(lettersWords(t.letters!!), "The host chooses.", modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        val before = if (old == null && seats.size >= 2) seats.indices.firstOrNull { it != t.you && !seats[it].bot && !seats[it].turns } else null
                        if (before != null) Say("The app of ${nameAt(names, before)} is older: all of you guess at the same time, and every word has five letters.", Type.bodySmall, Modifier.padding(horizontal = 16.dp, vertical = 10.dp).semantics { liveRegion = LiveRegionMode.Polite }, Ui.c.text2)
                    }
                }
            }
            Section("Turn timer")
            Card {
                if (host && t.kind == "words") ClockChoice(t.clock) { if (!offline) onClock(it) }
                else if (host) {
                    Toggle("Turn timer", clockWords(t.clock), t.clock > 0, !offline) { on -> onClock(if (on) 30 else 0) }
                    if (t.clock > 0) Segment(Tables.CLOCKS.map { "$it s" }, Tables.CLOCKS.indexOf(t.clock), Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) { i -> if (!offline) onClock(Tables.CLOCKS[i]) }
                } else Item(clockWords(t.clock), "The host chooses.", modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                Say(clockNote(t.clockKind(), t.clock), Type.bodySmall, Modifier.padding(horizontal = 16.dp, vertical = 10.dp), Ui.c.text2)
            }
            hintOf(if (t.fourNow()) FOUR else t.kind, t.solo())?.let {
                Section("Only on this phone")
                Card { Toggle("Hints", "$it The others do not see your hints.", hints, onChange = onHints) }
            }
            Column(Modifier.padding(horizontal = 16.dp).padding(top = 8.dp), Arrangement.spacedBy(8.dp)) {
                if (host && seats.size < t.maxSeats) Button("Add a computer player", kind = Btn.TONAL, enabled = !busy) { op("addBot", 0) }
                if (seats.size < t.maxSeats) Button("Send an invitation", kind = Btn.TONAL, onClick = onInvite)
                Button("Leave table", kind = Btn.TEXT, onClick = onLeave)
            }
        }
    }
    Column(
        Modifier.fillMaxWidth().background(Ui.c.bg).drawBehind { drawLine(c.line, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx()) }.padding(horizontal = 16.dp, vertical = 10.dp),
        Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally,
    ) {
        // Started, and somebody who sits here has not got the table open: it begins by itself when they have.
        val call = LocalCallRoom.current
        val missing = if (!t.gathers || offline) emptyList() else seats.indices.filter { it != t.you && !seats[it].bot && !seats[it].left && it !in t.here }
        val why = when {
            t.gathers && offline -> "Waiting for the connection."
            t.gathers -> gatherWords(missing.map { nameAt(names, it) }, t.stopped == "away")
            t.stopped == "left" -> "Somebody left before the game began. Nobody has lost." + if (host) "" else " Waiting for the host to start."
            host && call?.asked == true && seats.count { !it.bot } < minOf(call.accounts.size, t.maxSeats) -> "The others in the call are asked to this table. The game begins by itself when everybody is here."
            !host -> "Waiting for the host to start."
            seats.size < t.minSeats -> "At least ${t.minSeats} players are needed to start."
            offline -> "Waiting for the connection."
            else -> null
        }
        if (why != null) Say(why, Type.bodySmall, Modifier.widthIn(max = 640.dp).fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, Ui.c.text2, align = TextAlign.Center)
        // Whoever takes the seat that was still missing, or the last free one, pulls at the button: now it can begin.
        val step = if (seats.size >= t.maxSeats) 2 else if (seats.size >= t.minSeats) 1 else 0
        val tug = remember { Animatable(0f) }; val stood = remember { intArrayOf(step) }
        LaunchedEffect(step) { val more = step > stood[0]; stood[0] = step; if (more && !still) { tug.snapTo(1f); tug.animateTo(0f, Motion.sag()) } }
        if (missing.isNotEmpty()) { val inCall = call != null && seats[missing[0]].account in call.accounts; Button(if (inCall) "Ask to the table" else "Call back", Modifier.widthIn(max = 640.dp).fillMaxWidth(), kind = Btn.TEXT, enabled = !busy) { op("call", missing[0]) } }
        if (host) Box(Modifier.widthIn(max = 640.dp).fillMaxWidth().graphicsLayer { translationY = -7.dp.toPx() * tug.value }) {
            if (t.gathers) Button("Start without waiting", kind = Btn.TONAL, enabled = !busy) { onStart(false) }
            else Button("Start the game", enabled = !busy && seats.size >= t.minSeats) { onStart(true) }
        }
    }
    }
}

@Composable
internal fun Finished(t: Table, names: List<String>, busy: Boolean, ask: () -> Unit, again: () -> Unit) {
    val result = t.game?.obj("result") ?: return
    val scores = result.ints("scores")
    val host = t.you >= 0 && t.you == t.host
    val heads = tableScores(t, names)
    when (LocalEndPart.current) {
        EndPart.WAY -> return AnotherRound(t, names, host, busy, ask, again)
        EndPart.KNOT -> { if (heads.size == 1 && t.seats?.size == 2 && heads[0].second.games > 0) EndScore(t, heads[0].first, heads[0].second); return }
        EndPart.MORE -> { if ((t.seats?.size ?: 0) > 2) MetBefore(metBefore(t, names)); return }
        EndPart.ALL -> {}
    }
    if (heads.size == 1 && (t.seats?.size ?: 0) == 2) {
        // Two people: the board says who won; this card says what it does to the score between them.
        Column(Modifier.widthIn(max = 640.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            val points = if (scores.size == 2 && !t.fourWords) result.ints("ranks").joinToString(" \u00b7 ") { seat -> "${nameAt(names, seat)}: " + scoreWords(t.kind, scores[seat]) } else ""
            val low = LocalLow.current // on a small phone the points stand in the card, not in a line of their own
            EndScore(t, heads[0].first, heads[0].second, note = if (low) points else "")
            if (points.isNotEmpty() && !low) Say(points, Type.bodySmall, Modifier.fillMaxWidth().clip(Shape.m).background(Ui.c.surface).padding(horizontal = 16.dp, vertical = 10.dp), Ui.c.text2, align = TextAlign.Center)
            AnotherRound(t, names, host, busy, ask, again)
        }
        return
    }
    // The banner says who won, or that nobody did. The card never says it again: it has the places and the score between people, else it is only the way on.
    val places = result.ints("places")
    val rows = t.game?.objs("players").orEmpty()
    val all = if (t.kind == "beads" || t.fourWords || (t.seats?.size ?: 0) < 2) emptyList() else result.ints("ranks").mapIndexed { at, seat ->
        val place = (places.getOrNull(seat) ?: (at + 1)) - 1
        val score = scores.getOrNull(seat)?.let { " · " + scoreWords(t.kind, it) }
            ?: rows.getOrNull(seat)?.takeIf { t.kind == "words" }?.let { p -> val n = p.int("used"); " · " + when { p.flag("out") -> "left"; !p.flag("found") -> "not found"; n == 1 -> "one guess"; n > 6 -> "$n guesses, in extra time"; else -> "$n guesses" } } ?: ""
        "${place + 1}. ${nameAt(names, seat)}$score"
    }
    val ranked = all.takeIf { l -> l.size > 2 || l.any { " · " in it } }.orEmpty() // of two, their names alone say no more than the banner
    if (ranked.isEmpty() && heads.isEmpty()) return Column(Modifier.widthIn(max = 640.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp)) { AnotherRound(t, names, host, busy, ask, again) }
    Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().clip(Shape.l).background(Ui.c.surface).padding(16.dp), Arrangement.spacedBy(6.dp)) {
        ranked.forEach { Say(it, Type.body) }
        if (heads.isNotEmpty()) {
            Say("Head to head", Type.titleSmall, Modifier.padding(top = if (ranked.isEmpty()) 0.dp else 8.dp))
            heads.forEach { (them, s) -> ScoreLine(t.kind, them, s, 0.dp) }
        }
        AnotherRound(t, names, host, busy, ask, again)
    }
}

/** What somebody's number at the end of a game counts. */
private fun scoreWords(kind: String, n: Int) = when (kind) { "vannam" -> "$n points left"; "carrom" -> "$n points"; "boxes" -> hemlinePoints(n); "pairs" -> pairsWords(n); else -> "worth $n coins" }

/** For whom the started table waits; [again]: the opening ran already, and somebody went away from it. */
internal fun gatherWords(missing: List<String>, again: Boolean): String {
    val who = if (missing.size < 2) missing.firstOrNull() ?: return "Everybody is here. The game begins." else missing.dropLast(1).joinToString(", ") + " and " + missing.last()
    return if (again) "$who went away before the game began. Nobody has lost any time. It begins again when everybody is at the table." else "Waiting for $who to come to the table. The game begins when everybody is here."
}

/** Who has the first turn, as the opening says it. */
private fun firstWords(t: Table, names: List<String>): String {
    if (t.atOnce) return if (t.fourWords) "All of you guess the same words" else "All of you guess at the same time"
    val turn = t.game?.int("turn") ?: -1
    return if (turn < 0) "The game begins" else if (turn == t.you) "You begin" else "${nameAt(names, turn)} begins"
}

/** The host starts another round; everybody else can ask for one. */
@Composable
private fun AnotherRound(t: Table, names: List<String>, host: Boolean, busy: Boolean, ask: () -> Unit, again: () -> Unit) {
    val seats = t.seats.orEmpty()
    val asking = seats.indices.filter { seats[it].again && it != t.you && !seats[it].left }
    if (host) {
        if (asking.isNotEmpty()) Say(asking.joinToString(" and ") { nameAt(names, it) } + " would like another round.", Type.bodySmall, Modifier.padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }, Ui.c.text2)
        Button("Play again", enabled = !busy, onClick = again)
    } else if (seats.getOrNull(t.you)?.again == true) Say("You asked for another round. The host decides.", Type.bodySmall, Modifier.padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }, Ui.c.text2)
    else if (seats.indices.any { !seats[it].bot && !seats[it].left && it != t.you }) Button("Ask for another round", kind = Btn.TONAL, enabled = !busy, onClick = ask)
    else Say("The others have left this table.", Type.bodySmall, Modifier.padding(horizontal = 4.dp), Ui.c.text2)
}

/** The turn timer in a few words, as the invitation says it too. */
fun clockWords(seconds: Int) = if (seconds > 0) "$seconds seconds a turn" else "No timer"

/** What the timer means at this table. */
private fun clockNote(kind: String, seconds: Int) = when {
    kind == "vannam" && seconds == 0 -> "Nobody is hurried and the app never plays for anyone. Only a drawn card that fits is kept by itself after five seconds, while you look at it. If the table waits a whole day for somebody, the others can nudge them and the host can let the app play that turn."
    kind == "vannam" -> "When the time is up, one card is drawn for that person and the turn goes on. No card is ever played for somebody who has the table open. After three in a row, the app plays for whoever is not at the table until they are back. Somebody without a connection gets their time when they are back."
    kind == TURNS && seconds > 0 -> "Each has $seconds seconds for a guess. A word ends the turn at once. When the time is up, nothing is written and no row is used: the next one guesses, and the letters you had typed wait for your next turn. After two missed turns your turns are passed over until you touch the table."
    kind == TURNS -> "Nobody is hurried. If the table waits a whole day for somebody, the others can nudge them and the host can pass their turn on."
    kind == ALONE -> "Alone nobody is hurried. The time counts as soon as two of you play."
    seconds == 0 && kind in setOf(FOUR, "words") -> "Nobody is hurried. If the table waits a whole day for somebody, the others can nudge them."
    seconds == 0 -> "Nobody is hurried and the app never plays for anyone. If the table waits a whole day for somebody, the others can nudge them and the host can let the app play that turn."
    kind == FOUR -> "Each guess has $seconds seconds, for everybody on their own. When the time is up, nothing is written, and the time begins anew. After three in a row the others play on without that person until they touch the table."
    kind == "words" -> "Each guess has $seconds seconds, for everybody on their own. When the time is up, nothing is written, and the time begins anew. After three in a row the others play on without that person until they touch the table."
    kind == "carrom" -> "Every shot has its own time, also the one after a coin has fallen. When the time is up, the turn goes to the next player at once. After three in a row, the app plays for that person until they shoot again. Somebody without a connection gets their time when they are back."
    else -> "When the time is up, the app makes a simple move for that person and the table says so. After three in a row, the app plays for them at once until they move again. Somebody without a connection gets their time when they are back."
} + if (seconds > 0) " Computer players have no timer." else ""

/** What the app did for whom; the first of these is the line under the timer. */
private fun news(t: Table, names: List<String>): List<String> {
    val seats = t.seats.orEmpty()
    return seats.indices.filter { !seats[it].bot && seats[it].played > 0 && (seats[it].auto || !t.takeTurns) }.map { i ->
        val n = nameAt(names, i)
        val you = i == t.you
        when {
            seats[i].auto && t.kind == "words" -> if (you) "Your time ran out. Touch the table to go on." else "$n does not answer. You play on."
            seats[i].auto && t.kind == "vannam" -> if (you) "Cards are drawn for you. Touch the table to go on yourself." else if (i in t.here) "Cards are drawn for $n." else "The app plays for $n."
            seats[i].auto -> if (you) "The app plays for you. Touch the table to go on yourself." else "The app plays for $n."
            t.kind == "words" -> if (you) "Your time ran out. Nothing was written." else "$n's time ran out."
            t.kind == "vannam" -> if (you) "Your time ran out. One card was drawn." else "$n's time ran out. One card was drawn."
            t.kind == "carrom" -> if (you) "Your time ran out. The turn passed on." else "$n's time ran out. The turn passed on."
            you -> "The app played for you."
            else -> "The app played for $n."
        }
    }
}

/** Whether the common count-in before the first turn still runs: until it is over the service takes no move, and the opening lies over the board. */
@Composable
private fun startsSoon(t: Table?): Boolean {
    val end = if (t == null || t.status != "playing") 0L else t.starts
    var soon by remember(end) { mutableStateOf(end > mono()) }
    LaunchedEffect(end) { while (end > mono()) delay(minOf(100L, end - mono()).coerceAtLeast(1)); soon = false }
    return soon
}

private const val OFFLINE = "Offline. The game goes on when you are back."

/**
 * News of a running game: what happened, who is away, and its one button; the clock is on the stage. It takes the place of the game's name in the
 * bar as long as there is something to say, so that the board stays where it is when somebody goes and when they come.
 */
@Composable
internal fun TurnNews(t: Table, names: List<String>, connected: Boolean, busy: Boolean, onNudge: () -> Unit, onCall: (Int) -> Unit, onBack: () -> Unit, onPlayFor: () -> Unit, name: @Composable () -> Unit) {
    val turn = t.game?.int("turn") ?: -1
    val words = t.atOnce
    val mine = t.myTurn() || (words && t.you >= 0 && t.game?.objs("legal").orEmpty().isNotEmpty())
    val who = if (words || mine) "You" else nameAt(names, turn)
    var counting by remember { mutableLongStateOf(if (t.starts <= 0) 0L else (t.starts - mono()).coerceAtLeast(0)) }
    LaunchedEffect(t.rev, t.startsIn, t.got) {
        if (t.starts <= 0) { counting = 0; return@LaunchedEffect }
        val end = t.starts
        while (true) { counting = (end - mono()).coerceAtLeast(0); if (counting == 0L) break; delay(minOf(100L, counting)) }
    }
    // who of the people at the table does not have it open right now (only known while this phone is connected)
    val seats = t.seats.orEmpty()
    // In a call, a phone that says it shows this table is at it, whatever the service heard last.
    val call = LocalCallRoom.current
    val missing = if (!connected || t.here.isEmpty()) -1 else seats.indices.firstOrNull { it != t.you && !seats[it].bot && !seats[it].left && it !in t.here && call?.atTable?.invoke(seats[it].account) != true } ?: -1
    val inCall = missing >= 0 && call != null && seats[missing].account in call.accounts
    // What the app did for whom is news only until the next move is made (the events are those of the last move).
    val playedNow = seats.map { it.played }
    val newsMove = remember(playedNow) { t.events }
    // In Hushword all guess at the same time, and the next guess may come at once: there it stays long enough to be read.
    var fresh by remember(playedNow) { mutableStateOf(words) }
    LaunchedEffect(playedNow) { delay(8_000); fresh = false }
    val news = news(t, names).firstOrNull { "until" in it || "plays for" in it || "You play on" in it || "Touch the table" in it || t.events == newsMove || fresh }
    val absent = if (missing < 0) null else absentWords(nameAt(names, missing), seats[missing].online, inCall)
    val line = when {
        !connected -> OFFLINE
        counting > COUNT -> "Everybody is here. The game is about to begin."
        counting > 0 -> "Get ready: the game begins in ${(counting + 999) / 1000}"
        t.away && !mine -> "$who has no connection. Their time starts when they are back."
        t.nudged > 0 && mine && t.nudgeAt > 0 -> "The others nudged you. They are waiting for your move."
        t.nudged > 0 -> "$who was nudged."
        t.canNudge || t.canPlayFor -> "The table has waited a whole day."
        t.resting && seats.getOrNull(t.you)?.auto != true -> "Everybody is away. The table waits."
        news != null -> news
        absent != null -> absent
        else -> closing(LocalContext.current, t) ?: ""
    }
    val auto = connected && seats.getOrNull(t.you)?.auto == true
    val said = remember { arrayOf("") }; if (line.isNotEmpty()) said[0] = line // it is read to the end while it goes
    val shown by androidx.compose.animation.core.animateFloatAsState(if (line.isEmpty()) 0f else 1f, if (Ui.still) snap() else tween(180), label = "news")
    Box(Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("turn-news"), Alignment.CenterStart) {
        Box(Modifier.graphicsLayer { alpha = 1 - shown; translationY = -shown * 10.dp.toPx() }) { name() }
        if (line.isNotEmpty() || shown > 0f) Row(Modifier.matchParentSize().graphicsLayer { alpha = shown; translationY = (1 - shown) * 10.dp.toPx() }, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            Whole(said[0], Type.bodySmall, Modifier.weight(1f).then(if (auto) Modifier.clickable(enabled = !busy, onClickLabel = "Go on myself", onClick = onBack) else Modifier).semantics { liveRegion = LiveRegionMode.Polite }, if (connected) Ui.c.text2 else Ui.c.warn, 0.45f, 3)
            val beside = Modifier.widthIn(max = 124.dp)
            if (line.isEmpty() || auto || !connected) Unit
            else if (line == absent) Button(if (inCall) "Ask to the table" else "Call back", beside, kind = Btn.TEXT, small = true, enabled = !busy) { onCall(missing) }
            else if (t.canPlayFor) Button(playForWords(t), beside, kind = Btn.TEXT, small = true, enabled = !busy, onClick = onPlayFor)
            else if (t.canNudge) Button("Nudge", beside, kind = Btn.TEXT, small = true, enabled = !busy, onClick = onNudge)
        }
    }
}

/** Says what the app did for whom, and that a quiet table is about to be removed. */
@Composable
private fun TableNotes(t: Table, names: List<String>) {
    val lines = listOfNotNull(closing(LocalContext.current, t))
    if (lines.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
        lines.forEach { Say(it, Type.bodySmall, color = Ui.c.text2) }
    }
}

/** A table that nobody touches goes after a while; two days before, its people are told. */
internal fun closing(c: Context, t: Table, now: Long = System.currentTimeMillis()): String? {
    if (t.until <= 0 || t.until - now > 2 * 86_400_000L) return null
    return "Nothing has happened here for a while. The table will be removed ${app.relay.ui.dayAndTimeIn(c, t.until)}, unless somebody plays."
}

private const val CLOSES = "A table closes when everybody has left it, or when nobody has played at it for long: a week, or thirty days in the middle of a game."

/** Why a table cannot be opened, in the words of a table rather than of a person. */
private fun whyNot(x: Exception): String = when ((x as? Refused)?.code) {
    "not_found" -> "The table was closed. $CLOSES"
    "game_started" -> "This game began without you. Ask for a seat at the next round."
    "room_full" -> "All seats at this table are taken."
    else -> explain(x)
}

/** What the switch at the table adds to a game's plain rules. */
private fun twistOf(kind: String) = when (kind) {
    "vannam" -> shadesTwist
    "pairs" -> "Draught" to "After three misses in a row at the table, a draught swaps two folded cloths before everybody's eyes."
    "boxes" -> hemlineTwist
    "beads" -> "Pull a bead" to "Once a game you may pull your own bead off the bottom of a thread instead of dropping one."
    "carrom" -> "Powder" to "Once a game you may powder the board for one shot of your own. Everything then runs three times as far."
    else -> "Patience" to "Every roll that moves nothing earns a stitch. Three stitches buy a number of your choice."
}

/** Whether this table plays four words, or will when it starts as it is now. */
private fun Table.fourNow() = fourWords || status == "lobby" && four == true && seats.orEmpty().let { s -> if (s.size == 1) s[0].four && s[0].alone else s.size >= 2 && s.all { it.bot || it.four } }
private fun Table.solo() = seats.orEmpty().size == 1
/** The same for one guess after the other, on more rows and with words of four to six letters: every app at the table knows it. */
private fun Table.turnsNow() = if (status != "lobby") takeTurns else letters != null && fourNow() && seats.orEmpty().all { it.bot || it.turns }
private fun Table.clockKind() = if (kind != "words" || !fourNow()) kind else if (solo()) (if (letters != null) ALONE else FOUR) else if (turnsNow()) TURNS else FOUR
private const val TURNS = "words4 in turns"
private const val ALONE = "words4 alone"
/** What the host may do when the table has waited a day: nobody but a computer player ever guesses a word, so there the turn is only passed on. */
private fun playForWords(t: Table) = if (t.kind == "words") "Pass this turn on" else "Let the app play this turn"

internal fun lettersWords(n: Int) = if (n == 5) "Every word has five letters" else "Words of four, five and six letters"
/** How long the four words are: drawn anew for each game, or always five letters. */
@Composable
internal fun LettersChoice(n: Int, pick: (Int) -> Unit) = Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(6.dp)) {
    Say("Letters", Type.titleSmall)
    Segment(listOf("Mixed", "Only 5 letters"), if (n == 5) 1 else 0) { pick(if (it == 1) 5 else 0) }
    Say(if (n == 5) "Every word has five letters." else "Each game mixes words of four, five and six letters in its own way.", Type.bodySmall, color = Ui.c.text2)
}
/** The time for a guess of Hushword. */
@Composable
internal fun ClockChoice(seconds: Int, pick: (Int) -> Unit) { val all = Tables.clocksOf("words") + 0; Segment(all.map { if (it == 0) "No limit" else "$it s" }, all.indexOf(seconds), Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { pick(all[it]) } }

private const val aloneWhat = "One word after the other, with points for each. If others join, you look for the same word in turns and see each other's letters."
private const val sharedWhat = "One word after the other. Everybody looks for it at the same time, on rows you share, and sees the letters of the others as they are typed."
private const val turnsWhat = "One word after the other. You guess in turns, on rows you share, and everybody sees each letter as it is typed."

/** What the hints of a game are. Off until a person turns them on; they stay on that phone and change nothing for the others. */
private fun hintOf(kind: String, alone: Boolean) = when (kind) {
    FOUR -> if (alone) "How many everyday words still fit, and once for each word a lamp that shows one letter for the price of a guess." else "How many everyday words still fit, and once a game, in your own turn, a lamp that shows all of you one letter for one of the shared rows."
    "words" -> "How many everyday words still fit, and a lamp that shows one letter for the price of a guess."
    "beads" -> "A second look before a move that lets the other finish four."
    "carrom" -> "The whole way of the striker, over a cushion too, and where it sends the coin it meets."
    "pairs" -> "A small crease on every folded cloth that has been open before."
    "ludo" -> "Which numbers could catch your piece on its new square."
    "boxes" -> hemlineHint
    else -> null
}

/** What happens on the table can be heard: beads on wood, the die, and one string for each letter of a guess, higher the better it fits. */
@Composable
private fun GameSounds(t: Table, reel: Reel?, skipped: (Long) -> Boolean) {
    val context = LocalContext.current
    val life = LocalLifecycleOwner.current.lifecycle
    val pool = remember { SoundPool.Builder().setMaxStreams(6).setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build() }
    val sound = remember { listOf(R.raw.bead, R.raw.dice, R.raw.pluck, R.raw.won, R.raw.ended, R.raw.sent, R.raw.tie, R.raw.loop, R.raw.slack, R.raw.woven, R.raw.flick, R.raw.click, R.raw.cushion, R.raw.pocket, R.raw.fold, R.raw.sigh, R.raw.pin, R.raw.stitch, R.raw.patch, R.raw.hoop).associateWith { pool.load(context, it, 1) } }
    DisposableEffect(pool) { onDispose { pool.release() } }
    val still = Ui.still
    var seen by remember(t.id) { mutableLongStateOf(t.rev) }
    // Games on the reel: each sound and touch falls where its act shows it, and a skipped act falls silent.
    val tap = haptics()
    val opened = remember(t.id) { t.rev }
    val take = reel?.take
    LaunchedEffect(take) {
        if (reel == null || !reel.playing || reel.act.rev <= opened || !life.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect
        val part = Volume.effects(context)
        var at = 0L
        for (b in reel.pace.script.beats.sortedBy { it.at }) {
            if (b.at > at) { delay(b.at - at); at = b.at }
            if (part > 0) pool.play(sound.getValue(b.sound), b.loud * part, b.loud * part, 1, 0, b.rate)
            b.tap?.let { tap.play(it) }
        }
    }
    var sitting by remember(t.id) { mutableIntStateOf(t.seats?.size ?: 0) }
    LaunchedEffect(t.seats?.size) {
        val n = t.seats?.size ?: 0
        if (t.status == "lobby" && n > sitting && life.currentState.isAtLeast(Lifecycle.State.RESUMED)) { val v = 0.7f * Volume.effects(context); if (v > 0) pool.play(sound.getValue(R.raw.pluck), v, v, 1, 0, 1.5f) }
        sitting = n
    }
    LaunchedEffect(t.rev) {
        if (t.kind == "ludo" || t.kind == "vannam" || t.kind == "carrom") { seen = t.rev; return@LaunchedEffect }
        val part = Volume.effects(context)
        val news = t.rev > seen && life.currentState.isAtLeast(Lifecycle.State.RESUMED) && context.getSystemService(AudioManager::class.java).ringerMode == AudioManager.RINGER_MODE_NORMAL // a hand feels it also with the effects at 0
        seen = t.rev
        if (!news) return@LaunchedEffect
        fun play(res: Int, rate: Float = 1f, loud: Float = 0.8f) { if (part > 0) pool.play(sound.getValue(res), loud * part, loud * part, 1, 0, rate) }
        val rev = t.rev
        /** A guess is heard as it is seen: the shuttle, then every letter with the sound of what it is, then the whole word. A touch that ends the scene ends this too. */
        suspend fun guess(marks: String, finds: String?, own: Boolean) {
            val loud = if (own) 1f else 0.45f
            if (still) { play(when { marks == "ggggg" -> R.raw.woven; 'g' in marks -> R.raw.tie; 'y' in marks -> R.raw.loop; else -> R.raw.slack }, 1f, 0.8f * loud); return }
            play(R.raw.sent, 0.8f, 0.7f * loud)
            delay(Shed.faces(0).toLong())
            marks.forEachIndexed { j, m ->
                if (skipped(rev)) return
                val fresh = finds == null || finds.getOrNull(j) != '-'
                if (own || fresh && m != '-') { play(when (m) { 'g' -> R.raw.tie; 'y' -> R.raw.loop; else -> R.raw.slack }, 1f + 0.045f * j, (if (m == '-') 0.45f else if (fresh) 0.85f else 0.4f) * loud); if (own && m != '-') tap.play(if (m == 'g') Tap.START else Tap.PICK) }
                delay(Shed.STEP.toLong())
            }
            if (marks != "ggggg") return
            delay((Shed.ROW - Shed.faces(5)).toLong().coerceAtLeast(0))
            if (skipped(rev)) return
            play(R.raw.woven, 1f, 0.9f * loud)
            if (own) tap.play(Tap.LOCK)
        }
        for (x in t.events.orEmpty()) when (x.type) {
            "roll" -> play(R.raw.dice)
            "move" -> play(R.raw.bead, 1.2f, 0.5f)
            "capture" -> { delay(350); play(R.raw.bead, 0.6f) }
            "home" -> { delay(350); play(R.raw.pluck, 1.5f) }
            "drop" -> { delay(if (still) 0 else (150 + 85 * sqrt(5 - x.d.int("to") / 7 + 1.35f)).toLong()) /* as it lands */; play(R.raw.bead, 1f + 0.09f * (x.d.int("to") / 7)) }
            "pull" -> { play(R.raw.bead, 0.7f); delay(220); play(R.raw.bead, 0.9f, 0.5f) }
            "guess" -> if (t.fourWords || x.seat == t.you) guess(x.d.str("marks"), x.d.str("finds").takeIf { t.fourWords }, x.seat == t.you)
            "lamp" -> if (t.fourWords || x.seat == t.you) play(R.raw.pluck, 2f, 0.6f)
            // The cloth that is done is folded away, and the next one is strung, thread by thread.
            "next" -> { play(R.raw.fold, 1f, 0.6f); if (!still) delay(330); repeat(if (still) 1 else 5) { play(R.raw.pluck, 0.9f + 0.09f * it, 0.3f); delay(77) } }
            "closed" -> { delay(if (still) 0 else 300); play(R.raw.ended, 1f, 0.6f) }
            "missed" -> if (x.seat == t.you) play(R.raw.ended)
            "four" -> { delay(700); play(if (x.seat == t.you) R.raw.won else R.raw.ended) }
        }
    }
}

/** Three ticks when the turn comes to this person while they look at the table. */
@Composable
private fun TurnSound(mine: Boolean?, opening: Boolean) {
    val context = LocalContext.current
    val life = LocalLifecycleOwner.current.lifecycle
    var was by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(mine) {
        if (mine == null) return@LaunchedEffect
        if (was == false && mine && !opening && life.currentState.isAtLeast(Lifecycle.State.RESUMED)) chime(context)
        was = mine
    }
}

private fun chime(context: Context) {
    val audio = context.getSystemService(AudioManager::class.java); val part = Volume.effects(context)
    if (part == 0f) return
    val how = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    MediaPlayer.create(context, R.raw.turn, how, audio.generateAudioSessionId())?.apply {
        setOnCompletionListener { it.release() }
        setVolume(part, part); start()
    }
}

/** The same for one person alone. */
internal val aloneRules = listOf(
    "Four everyday words are hidden, of four, five or six letters. They come one after the other: when one is done, you see it and what it brought, and a moment later the next one begins by itself.",
    "You have eight guesses for each word. The last two are extra time: the word can still be found there, but it brings no points of its own.",
    "A letter that is in the word brings 1 point, a letter in its place 2, and the whole word 5 more. A letter the word has twice counts twice.",
    "Green, with a closed knot: in its place. Yellow, with an open ring: in the word, but somewhere else. Grey, with neither: not in the word. The keys take the same colours.",
    "A word that is not in the list costs nothing, and neither does one that you tried there already. The small cloths show the way through the game: touch one that is done to look at it again.",
    "You win with all four words, each found within six guesses.",
)

/** Hushword together: four words, one after the other, and one guess after the other. */
internal val turnRules = listOf(
    "Four everyday words are hidden, of four, five or six letters. They come one after the other, and all of you look for the same one.",
    "You guess in turns: one guess, then it is the next one's turn. Somebody else begins each word. While you wait you see every letter the other one types, in the row where it will stand.",
    "You share the rows: nine for each word when two play, ten for three or four, eleven for five or six.",
    "With a time limit, nothing is written when the time is up. No row is used, the turn passes on, and your letters wait for your next turn. A word that is not in the list, or was tried there already, costs nothing but time.",
    "The first to show that a letter is in the word gets 1 point, the first to put it in its place 2, and whoever finds the whole word 5 more. A letter the word has twice counts twice.",
    "Colour says who found something, form says what. A full square with a closed knot: in its place. A ring: in the word, but somewhere else. Bare paper: not in the word.",
    "When a word is done, or its rows are used up, everybody sees it and what it brought, and a moment later the next one begins. Touch one of the small cloths to look at a word that is done.",
    "The game ends after the fourth word, or when everybody has stopped. More points win; with the same points, more whole words; whoever has the same of both wins together.",
)

/** The same with an app at the table that knows no turns yet. */
internal val fourRules = listOf(
    "Four everyday words of five letters are hidden. They come one after the other, and everybody looks for the same word at the same time, without turns.",
    "You share the rows: seven for each word when two play, eight for three or four, nine for five or six. Everybody sees every guess, who made it, and, letter by letter, what the others are typing.",
    "The first to show that a letter is in the word gets 1 point, the first to put it in its place 2, and whoever finds the whole word 5 more. A letter the word has twice counts twice.",
    "Colour says who found something, form says what. A full square with a closed knot: in its place. A ring: in the word, but somewhere else. Bare paper: not in the word.",
    "A word that is not in the list costs nothing, and neither does one that was tried there already. If all rows of a word are used, it is shown to everybody.",
    "When a word is done, everybody sees what it brought, and a moment later the next one begins for all at once. The small cloths show the way through the game: touch one that is done to look at it again.",
    "The game ends after the fourth word, or when everybody has stopped. More points win; with the same points, more whole words; whoever has the same of both wins together.",
)

private fun rulesOf(kind: String, twist: Boolean): List<String> = when (kind) {
    "words" -> listOfNotNull(
        "One everyday word of five letters is hidden. Everybody at the table looks for the same one, on their own rows and at the same time.",
        "Green: the letter is right and in its place. Yellow: it is in the word, but somewhere else. Grey: it is not in the word.",
        "A letter that you use twice is coloured twice only if the word has it twice. Green ones are given first, then yellow from the left.",
        "You have eight guesses. Found within six, you win. The last two are extra time: the word can still be found, but that is no win.",
        "A word that is not in the list costs no guess. The others see your colours, never your letters. Fewest guesses win; the same number shares the place.",
        "Everybody guesses at their own pace, also after somebody has finished. Only a turn timer gives each guess its time.",
    )
    "beads" -> listOfNotNull(
        "You choose one of seven threads. The bead falls to the lowest free place; six fit on a thread.",
        "Four or more of your own beads in an unbroken line win at once: level, upright or slanting.",
        "When all 42 places are full and nobody has four, it is a draw.",
        "The next round is begun by the other one.",
        "Once a game, instead of dropping a bead, you may pull your own bead off the bottom of a thread. Everything above comes down by one. If that gives both of you four, you win.".takeIf { twist },
    )
    "ludo" -> listOfNotNull(
        "Roll a six to bring a piece out of its yard. Move it clockwise round the 52 squares of the cross and up your own coloured column to the middle.",
        "Landing on another player's piece that stands alone sends it back to its yard. On the safe squares, the stars and the starts, nobody is sent back, and neither are two pieces that stand together.",
        "A six gives you another roll. The third six in a row ends your turn.",
        "The middle needs the exact number. The first to bring all four pieces home wins; the others play on for the places.",
        "Every roll that moves nothing earns a stitch. With three stitches you may choose the number yourself instead of rolling, once.".takeIf { twist },
    )
    "carrom" -> rosewoodRules(twist)
    "vannam" -> shadesRules(twist)
    "pairs" -> listOfNotNull(
        "Folded cloths lie on the tray, two of every pattern: 20 cloths for one or two people, 24 for more.",
        "Turn two of them: touch a cloth, or slide to it and let go. Everybody sees what is on them.",
        "Two of the same are a pair. It flies to your pile, and you turn two more.",
        "Two that differ fold back after a moment, and it is the next one's turn. Until then nothing can be turned.",
        "When the tray is empty, the most pairs win; the same number shares the place. Whoever leaves keeps the pairs, but comes after all who stayed.",
        "Alone, you play against your own fewest tries. This phone remembers them.",
        "After three misses in a row at the table a draught passes, and two folded cloths change places. Watch where they go.".takeIf { twist },
    )
    "boxes" -> hemlineRules(twist)
    else -> listOf("This app does not know this game yet. Update the app to play it.")
}

/** The veil over a board while the app plays for this person or the table rests; touches go through to the table, which brings the person back. */
@Composable
private fun Resting(rests: Boolean, four: Boolean, draws: Boolean = false) {
    val c = Ui.c
    Box(Modifier.fillMaxSize().background(c.bg.copy(alpha = if (rests) 0.62f else 0.38f)).testTag("resting"), Alignment.Center) {
        Column(
            Modifier.padding(24.dp).widthIn(max = 360.dp).clip(Shape.l).background(c.surface).padding(horizontal = 20.dp, vertical = 16.dp)
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally,
        ) {
            Say(if (rests) "The table rests" else if (four) "Your time ran out" else if (draws) "Cards are drawn for you" else "The app plays for you", Type.title, color = c.text, lines = 1)
            Say(if (rests) "Nobody is at the table, so nobody's time runs. Touch the table to go on yourself." else "Touch the table to go on yourself.", Type.bodySmall, color = c.text2, align = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}

/** What the line above a running game says of somebody who does not have the table open; in a call, never "call back". */
internal fun absentWords(name: String, online: Boolean, inCall: Boolean) = when {
    !online -> "$name has no connection."
    inCall -> "$name is in the call, not at the table yet."
    else -> "$name is not at the table."
}

/**
 * The room of the call as the table knows it: each person's seat, name, score line and turn as the game shows them,
 * the winners once the board has played the last move; in the lobby the seats with who is host.
 */
internal fun roomCardsOf(t: Table, names: List<String>, shown: List<SeatChip>, playing: Boolean): List<RoomCard> {
    val seats = t.seats.orEmpty()
    val result = t.game?.obj("result")?.takeIf { t.status == "done" && !playing }
    val won = when { result == null -> emptySet(); "winners" in result -> result.ints("winners").toSet(); else -> setOf(result.int("winner")) }
    if (t.status == "lobby" || shown.isEmpty()) return seats.mapIndexed { i, s -> RoomCard(s.account, i, nameAt(names, i), if (i == t.host) "Host" else if (s.bot) "Computer player" else "Guest", false, waiting = true) }
    val leads = leader(shown.map { it.seat to it.points })
    return shown.map { RoomCard(seats.getOrNull(it.seat)?.account.orEmpty(), it.seat, it.name, it.note, it.active && t.status == "playing", it.seat in won, points = it.points, leads = it.seat == leads) }
}

/**
 * The table with the room of a call: above it on a phone held upright, beside it when the screen is wider than high.
 * The board comes first: it gets the width of the phone, and the faces share what is left, though never less than one can see a face in.
 * A touched face grows wide beside the others, and higher only by what a sixth of the board gives. Without a call the table has the whole place.
 * When the game is over and its last move has been seen ([over]) the faces give way, once and without a jump: they become a low row, and the end has the rest.
 */
@Composable
internal fun TableWithRoom(room: CallRoomUi?, cards: List<RoomCard>, kind: String, lobby: Boolean, over: Boolean = false, content: @Composable () -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val wide = maxWidth > maxHeight
    // The board goes to its other place when the phone is turned, with the half word typed at it.
    val now by androidx.compose.runtime.rememberUpdatedState(content)
    val board = remember { androidx.compose.runtime.movableContentOf { now() } }
    val mw = maxWidth
    val mh = maxHeight
    // Back while a face is shown large makes it small again before it leaves the table.
    androidx.activity.compose.BackHandler(room?.grown?.value != null) { room?.grown?.value = null }
    val g by animateFloatAsState(if (room?.grown?.value != null) 1f else 0f, if (Ui.still) snap() else tween(260), label = "grow")
    fun mix(a: Dp, b: Dp) = a + (b - a) * g
    // Whoever was seen large while the game ran is small again when it ends; a touch makes them large there too.
    val told = androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(over) }
    LaunchedEffect(over) { if (over && !told.value) room?.grown?.value = null; told.value = over }
    val low by animateFloatAsState(if (over) 1f else 0f, if (Ui.still) snap() else tween(480), label = "give way")
    val gap = 6.dp
    val beat = remember { mutableStateOf<Burn?>(null) } // the faces beat with the clock of the table
    androidx.compose.runtime.CompositionLocalProvider(app.relay.calls.LocalRoomLow provides over, LocalBeat provides beat) { if (wide) Row(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxHeight()) { board() }
        if (room != null) {
            val base = (mw * 0.24f).coerceIn(176.dp, 300.dp)
            // Beside the board stands a column for the turn and the keys. A large face takes no more than a sixth of the board here either.
            val column = sideColumn(mw - base) + 28.dp
            val side = minOf(mw - base - column, mh - 16.dp).coerceAtLeast(0.dp)
            room.room(cards, true, Modifier.width(mix(base, minOf(mw * 0.42f, mw - column - side * 5f / 6f).coerceAtLeast(base))).fillMaxHeight().navigationBarsPadding().padding(top = 8.dp, end = 8.dp, bottom = 8.dp))
        }
    } else Column(Modifier.fillMaxSize()) {
        if (room != null) {
            val fs = androidx.compose.ui.platform.LocalDensity.current.fontScale
            val foot = androidx.compose.foundation.layout.WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() // the stage keeps clear of it
            val wish = stageWish(kind, mw, fs, cards.any { it.account !in room.accounts }) + foot
            val open = if (lobby) (mh * 0.23f).coerceIn(112.dp, 230.dp) else (mh - gap - wish).coerceIn(112.dp, maxOf(112.dp, minOf(mh * 0.36f, mw * 0.8f)))
            // At the end about 18 % of the height, never less than a face needs; above more than two faces the call's buttons have a strip of their own.
            val base = open + (maxOf(mh * 0.18f, if (room.accounts.size > 2) minOf(open, 122.dp) else 100.dp) - open) * low
            // What the stage has over, and up to a sixth of the board, is what a large face may take.
            // On a small phone it takes at least the height in which the call's buttons still stand in two rows on my narrow picture.
            val spare = if (lobby) base * 0.7f else if (over) maxOf(open, 146.dp) - base else maxOf(mh - gap - base - wish + boardWish(kind, mw) / 6, 140.dp - base, 0.dp)
            room.room(cards, false, Modifier.fillMaxWidth().height(mix(base, minOf(base + spare, maxOf(base, minOf(mh * 0.46f, mw * 0.95f))))).padding(start = 8.dp, end = 8.dp, top = 4.dp))
            Spacer(Modifier.height(gap))
        }
        Box(Modifier.weight(1f).fillMaxWidth()) { board() }
    } }
}
