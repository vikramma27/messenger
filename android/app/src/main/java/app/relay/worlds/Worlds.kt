package app.relay.worlds

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import app.relay.R
import app.relay.core.Message
import app.relay.core.WorldCard
import app.relay.ui.Glyph
import app.relay.ui.HEM_ROOM
import app.relay.ui.Hall
import app.relay.ui.LocalActs
import app.relay.ui.LocalNav
import app.relay.ui.Page
import app.relay.ui.PickChats
import app.relay.ui.Room
import app.relay.ui.Say
import app.relay.ui.Timed
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.asCard
import app.relay.ui.endless
import app.relay.ui.low
import app.relay.ui.room
import app.relay.ui.safeBottom

/** The way to the worlds. Each has its own file; here hangs only one cloth for each, with a small living scene of it. */
@Composable
fun WorldsPage() {
    val nav = LocalNav.current; val t = endless(1f, 90_000, "worlds"); val two = room() != Room.COMPACT || low()
    Hall("Worlds", R.drawable.ic_blur_on, Ui.c.dyes[5], { nav.back() }) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = HEM_ROOM, bottom = 24.dp).safeBottom(), Arrangement.spacedBy(14.dp)) {
            val gates = listOf<@Composable (Modifier) -> Unit>(
                { WorldGate("Gravity", "Throw suns and planets, and see where they go", R.drawable.ic_star, 5, it, t, DrawScope::skyScene) { nav.go(Page.Gravity()) } },
                { WorldGate("Small garden", "Plants, grazers and hunters that live by themselves", R.drawable.ic_auto_stories, 2, it, t, DrawScope::gardenScene) { nav.go(Page.Garden()) } },
                { WorldGate("Atlas of history", "Turn the years and watch the map", R.drawable.ic_map, 4, it, t, DrawScope::atlasScene) { nav.go(Page.Atlas()) } },
                { WorldGate("Shapes of sound", "See a song, a voice or this room", R.drawable.ic_blur_on, 7, it, t, DrawScope::soundScene) { nav.go(Page.Shapes()) } },
            )
            if (two) gates.chunked(2).forEach { pair -> Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(14.dp)) { pair.forEach { it(Modifier.weight(1f).fillMaxHeight()) } } } else gates.forEach { it(Modifier) }
        }
    }
}

/** The doors to the worlds on the page for playing: the atlas large, with the card of this day, and the others beside each other. [moves]: false while they are scrolled away. */
@Composable
fun WorldDoors(moves: Boolean) {
    val nav = LocalNav.current; val run = remember { androidx.compose.animation.core.Animatable(0f) }; val still = Ui.still
    // The scenes play for half a minute after one has come, then they rest: a page that is only lying open draws nothing.
    androidx.compose.runtime.LaunchedEffect(moves, still) { if (moves && !still) run.animateTo(run.value + 1f / 3, androidx.compose.animation.core.tween(30_000, easing = androidx.compose.animation.core.LinearEasing)) }
    val t = { run.value % 1f }; val kept = rememberAtlas(); val day = remember(kept) { kept?.atlas?.ofDay(java.time.LocalDate.now()) }
    val large = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f
    Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp)) {
        WorldGate("Atlas of history", day?.let { "Today: ${it.title}, ${it.date}" } ?: "Turn the years and watch the map", R.drawable.ic_map, 4, Modifier, t, DrawScope::atlasScene) { nav.go(Page.Atlas()) }
        if (large) app.relay.ui.Card(out = 0.dp) {
            app.relay.ui.Item("Gravity", "Throw suns and planets", R.drawable.ic_star) { nav.go(Page.Gravity()) }; app.relay.ui.Line()
            app.relay.ui.Item("Small garden", "It lives by itself", R.drawable.ic_auto_stories) { nav.go(Page.Garden()) }; app.relay.ui.Line()
            app.relay.ui.Item("Shapes of sound", "See a song or a voice", R.drawable.ic_blur_on) { nav.go(Page.Shapes()) }
        } else Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(10.dp)) {
            val m = Modifier.weight(1f).fillMaxHeight()
            WorldDoor("Gravity", 5, m, t, DrawScope::skyScene) { nav.go(Page.Gravity()) }
            WorldDoor("Small garden", 2, m, t, DrawScope::gardenScene) { nav.go(Page.Garden()) }
            WorldDoor("Shapes of sound", 7, m, t, DrawScope::soundScene) { nav.go(Page.Shapes()) }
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
