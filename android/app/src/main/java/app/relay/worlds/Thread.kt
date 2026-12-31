package app.relay.worlds

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import app.relay.core.Message
import app.relay.core.WorldCard
import app.relay.ui.LocalNav
import app.relay.ui.Page
import app.relay.ui.TopBar

// NOT BUILT YET: only the place where it goes.
@Suppress("UNUSED_PARAMETER") @Composable fun ThreadPage(chat: String, id: String) { val nav = LocalNav.current; Column { TopBar("Countdown", { nav.back() }) } }
@Suppress("UNUSED_PARAMETER") @Composable fun NewThreadPage(chat: String) { val nav = LocalNav.current; Column { TopBar("A new countdown", { nav.back() }) } }
/** The countdown as it stands in its chat. */
@Suppress("UNUSED_PARAMETER") @Composable internal fun ThreadPiece(m: Message, w: WorldCard, quiet: Color, time: @Composable () -> Unit) { val nav = LocalNav.current; Column(Modifier.clickable { nav.go(Page.Thread(m.chat, w.seed)) }) { time() } }
