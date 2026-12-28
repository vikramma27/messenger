package app.relay.games

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import app.relay.ui.Sheet
import app.relay.ui.Spinner
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.Bond
import app.relay.core.ChatItem
import app.relay.core.ChatKind
import app.relay.ui.Button
import app.relay.ui.Item
import app.relay.ui.LocalActs
import app.relay.ui.LocalNav
import app.relay.ui.Page
import app.relay.ui.rememberThere
import app.relay.ui.Say
import app.relay.ui.Section
import app.relay.ui.TopBar
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.Avatar
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.clickable
import app.relay.ui.gameName

/** Friends and groups an invitation can be posted in. */
@Composable
fun chatTargets(): List<ChatItem> {
    val dao = LocalActs.current.dao
    val chats by remember { dao.chatListFlow() }.collectAsStateWithLifecycle(emptyList())
    return chats.filter {
        !it.chat.locked && ((it.chat.kind == ChatKind.DIRECT && it.contact?.bond == Bond.FRIEND) || (it.chat.kind == ChatKind.GROUP && !it.chat.left))
    }
}

@Composable
fun ChatRows(chats: List<ChatItem>, enabled: Boolean, onPick: (String) -> Unit) {
    if (chats.isEmpty()) Say("No friends or groups yet. Invite somebody first, or play against the app.", Type.body, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), Ui.c.text2)
    chats.forEach { x ->
        Row(Modifier.fillMaxWidth().clickable(enabled = enabled) { onPick(x.chat.id) }.padding(horizontal = 20.dp, vertical = 9.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Avatar(x.chat.id, x.title, x.avatar, 44.dp, group = x.chat.kind == ChatKind.GROUP); Say(x.title, Type.titleSmall, Modifier.weight(1f), lines = 1) }
    }
}

@Composable
fun NewGamePage(kind: String, chat: String?) {
    val acts = LocalActs.current
    val nav = LocalNav.current
    val page = Page.NewGame(kind, chat)
    var busy by remember { mutableStateOf(false) }

    // Without a chat the second seat goes to the app; more can be added in the lobby.
    fun open(target: String?, alone: Boolean = false) {
        if (busy) return
        busy = true
        acts.run {
            try {
                val t = graph.tables.open(kind) { t -> if (target != null) chats.inviteToGame(target, t) else if (!alone) graph.tables.op(t.id, "addBot") }
                val table = Page.Game(t.id, t.secret)
                // Whoever has gone back meanwhile is not pulled to the table: it says where it is.
                if (nav.stack.lastOrNull() == page) nav.replace(table) else say("Your table is open. You find it under Play.", "Open") { nav.go(table) }
            } finally {
                busy = false
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar("New ${gameName(kind)} game", { nav.back() })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
                GameHead(kind, about(kind))
                // How the host of Hushword plays, as it was chosen last; it can be changed at the table too.
                if (kind == "words") {
                    var letters by remember { mutableStateOf<Int?>(null) }; var clock by remember { mutableStateOf<Int?>(null) }
                    androidx.compose.runtime.LaunchedEffect(Unit) { letters = acts.graph.tables.lastLetters(); clock = acts.graph.tables.lastClock(kind) }
                    val n = letters; val s = clock
                    if (n != null && s != null) app.relay.ui.Card {
                        LettersChoice(n) { letters = it; acts.run { graph.tables.keepLetters(it) } }
                        Say("Time for a guess", Type.titleSmall, Modifier.padding(horizontal = 16.dp).padding(top = 8.dp))
                        ClockChoice(s) { clock = it; acts.run { graph.tables.keepClock(kind, it) } }
                    }
                }
                if (chat == null) {
                    if (kind == "words") Item("Play alone", "Four words, one after the other, just for you.", R.drawable.ic_person, enabled = !busy) { open(null, alone = true) }
                    if (kind == "pairs") Item("Play alone", "The whole tray is yours. Beat your own fewest tries.", R.drawable.ic_person, enabled = !busy) { open(null, alone = true) }
                    Item("Play against the app", if (kind == "beads") "A computer player takes the other seat." else if (kind == "words") "Four words, one after the other. You guess in turns, on shared rows. You can add more computers there." else "A computer player takes a seat. You can add more before you start.", R.drawable.ic_casino, enabled = !busy) { open(null) }
                    Section("Or invite a chat")
                    ChatRows(chatTargets(), !busy) { open(it) }
                } else {
                    Say("An invitation is posted in this chat. Start the game when everyone has joined.", Type.body, Modifier.padding(20.dp), Ui.c.text2)
                    Button("Open a table", Modifier.padding(horizontal = 20.dp), busy = busy) { open(chat) }
                }
            }
        }
    }
}

/**
 * "Play" on a person's page: the games for this chat. One tap on a game opens a table at the calm pace, posts the
 * invitation in the chat and goes to the table, so a person is two taps from a game. Over a call, calls/TableCall.kt does it.
 */
@Composable
fun PlayWith(chat: String, name: String, onClose: () -> Unit) {
    val acts = LocalActs.current
    val nav = LocalNav.current
    var busy by remember { mutableStateOf<String?>(null) }
    val there = rememberThere()
    Sheet(onClose, own = true) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 8.dp)) {
            Say("Play with $name", Type.headline, Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
            Say("An invitation is posted in your chat. At the table you can switch on a turn timer.", Type.bodySmall, Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp), Ui.c.text2)
            gameKinds.forEach { kind ->
                Item(gameName(kind), "${about(kind)} ${crowd(kind)}.", enabled = busy == null, end = { if (busy == kind) Spinner(24.dp) else Emblem(kind, 36.dp, gameDye(kind).solid) }) {
                    if (busy != null) return@Item
                    busy = kind
                    val from = nav.stack.lastOrNull()
                    acts.run {
                        try {
                            val t = graph.tables.open(kind) { chats.inviteToGame(chat, it) }
                            val table = Page.Game(t.id, t.secret)
                            if (there() && nav.stack.lastOrNull() == from) { onClose(); nav.go(table) } else say("Your table is open. You find it under Play.", "Open") { nav.go(table) }
                        } finally {
                            busy = null
                        }
                    }
                }
            }
        }
    }
}
