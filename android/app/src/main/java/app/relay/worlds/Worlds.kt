package app.relay.worlds

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.relay.R
import app.relay.core.Message
import app.relay.core.WorldCard
import app.relay.ui.Card
import app.relay.ui.Glyph
import app.relay.ui.Item
import app.relay.ui.LocalNav
import app.relay.ui.Page
import app.relay.ui.PickChats
import app.relay.ui.LocalActs
import app.relay.ui.Say
import app.relay.ui.Timed
import app.relay.ui.TopBar
import app.relay.ui.Type
import app.relay.ui.asCard

/** The way to the worlds. Each has its own file; here stands only one line for each. */
@Composable
fun WorldsPage() {
    val nav = LocalNav.current
    Column {
        TopBar("Worlds", { nav.back() })
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(12.dp)) {
            Card(out = 0.dp) { Item("Gravity", "Throw suns and planets, and see where they go", R.drawable.ic_star) { nav.go(Page.Gravity()) } }
            Card(out = 0.dp) { Item("Small garden", "Plants, grazers and hunters that live by themselves", R.drawable.ic_auto_stories) { nav.go(Page.Garden()) } }
            Card(out = 0.dp) { Item("Atlas of history", "Turn the years and watch the map", R.drawable.ic_map) { nav.go(Page.Atlas()) } }
            Card(out = 0.dp) { Item("Shapes of sound", "See a song, a voice or this room", R.drawable.ic_blur_on) { nav.go(Page.Shapes()) } }
        }
    }
}

/** A world in a message: what it is, and the way into it. */
@Composable
internal fun WorldPiece(m: Message, w: WorldCard, quiet: Color, time: @Composable () -> Unit) {
    val nav = LocalNav.current
    if (w.kind == WorldCard.THREAD) return ThreadPiece(m, w, quiet, time)
    fun open() = nav.go(when (w.kind) { WorldCard.GRAVITY -> Page.Gravity(w.seed); WorldCard.GARDEN -> Page.Garden(w.seed); else -> Page.Atlas(w.seed, m.chat, m.mine) })
    Column(Modifier.asCard().clickable(onClickLabel = "Open") { open() }.padding(12.dp), Arrangement.spacedBy(8.dp)) {
        WorldLook(w, Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Glyph(when (w.kind) { WorldCard.GRAVITY -> R.drawable.ic_star; WorldCard.GARDEN -> R.drawable.ic_auto_stories; else -> R.drawable.ic_map }, size = 20.dp); Say(w.title, Type.titleSmall, Modifier.weight(1f)) }
        Timed(time) { Say(when (w.kind) { WorldCard.GRAVITY -> "A sky. Tap to go on with it"; WorldCard.GARDEN -> "A garden. Tap to grow the same one"; else -> "History. Tap to open" }, Type.caption, color = quiet) }
    }
}

/** The small picture of a world in its message. Each world draws its own. */
@Composable
private fun WorldLook(w: WorldCard, modifier: Modifier) = when (w.kind) { WorldCard.GRAVITY -> GravityLook(w.seed, modifier); WorldCard.GARDEN -> GardenLook(w.seed, modifier); else -> AtlasLook(w.seed, modifier) }

/** Chooses chats and sends [w] into them; [words] is what an older app shows. */
@Composable
internal fun SendWorld(w: WorldCard, words: String, onClose: () -> Unit) {
    val a = LocalActs.current
    PickChats("Send to", 5, onClose) { ids -> onClose(); a.run { ids.forEach { chats.send(it, words, world = w) }; say("Sent") } }
}
