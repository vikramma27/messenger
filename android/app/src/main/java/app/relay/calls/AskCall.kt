package app.relay.calls

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.Graph
import app.relay.R
import app.relay.core.Bond
import app.relay.core.ChatKind
import app.relay.ui.Avatar
import app.relay.ui.Btn
import app.relay.ui.Button
import app.relay.ui.Dyed
import app.relay.ui.Film
import app.relay.ui.Glyph
import app.relay.ui.Hanging
import app.relay.ui.Say
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.Waits
import app.relay.ui.cord
import app.relay.ui.elsewhere

/** A call that somebody has asked for and not yet said yes to: [name] and [face] of whom it rings, [room] a table, [note] what else is good to know before. */
internal class Wish(val chat: String, val video: Boolean, val name: String, val face: String?, val group: Boolean, val note: String = "", val room: String? = null) {
    val words get() = "${if (video) "Video" else "Voice"} call to $name?"
}

/** Whom a call from this chat would ring; null when there is nobody. In a large group the person chooses, see [rememberCaller]. */
internal suspend fun Graph.wish(chat: String, video: Boolean): Wish? = engine.tx {
    val item = chat(chat)
    if (item?.kind != ChatKind.GROUP) { val p = contact(chat); return@tx Wish(chat, video, p?.shown?.ifBlank { null } ?: "Contact", p?.avatar, false, if (video) SEEN else "") }
    val n = members(chat).count { it != engine.me.value?.id }
    if (n == 0) null else Wish(chat, video, item.title.ifBlank { "the group" }, item.avatar, true, rung(n, video))
}

/** The same from a table without a call: its people, over the chat it stands in. Null when nobody there can be rung; [callTable] says why. */
internal suspend fun Graph.tableWish(room: String, video: Boolean): Wish? {
    val people = tables.rooms.value[room]?.seats.orEmpty().filter { !it.bot && !it.left && it.account != engine.me.value?.id }.map { it.account }.distinct()
    val chat = tableChat(room, people) ?: return null
    return engine.tx {
        val one = people.singleOrNull()?.let { contact(it) }
        if (one != null) Wish(chat, video, one.shown.ifBlank { "Contact" }, one.avatar, false, if (video) SEEN else "", room)
        else Wish(chat, video, "the table", chat(chat)?.avatar, true, rung(people.size, video), room)
    }
}

/** The chat a table is called from: the one it was posted in, or the one with the only other person. */
internal suspend fun Graph.tableChat(room: String, people: List<String>): String? = if (people.isEmpty()) null else engine.tx {
    gameMessage(room)?.chat?.takeIf { chat(it) != null } ?: people.singleOrNull()?.takeIf { chat(it) != null && contact(it)?.bond == Bond.FRIEND }
}

private const val SEEN = "Your camera is on from the start."
/** In a large call every camera starts switched off, see [Calls.ring]. */
private fun rung(n: Int, video: Boolean) = "It rings ${if (n == 1) "one person" else "$n people"}." + if (!video) "" else if (n < Calls.VIDEO_PEOPLE) " $SEEN" else " In a call this large your camera starts switched off."

/**
 * The question before every call: nothing rings, and neither the microphone nor the camera is asked for, before the yes. The face of whom it rings hangs
 * between two threads, theirs and the own, whose ends have come together behind it. Says yes once, however often the button is touched.
 */
@Composable
internal fun AskCall(w: Wish, onNo: () -> Unit, onYes: () -> Unit) = Dyed(w.chat) { Waits {
    Hanging(w.words, false, onNo, onYes, {
        if (!w.group && elsewhere(w.chat)) Say("They are on another call right now.", Type.titleSmall, Modifier.fillMaxWidth(), Ui.dye.solid, align = TextAlign.Center)
        if (app.relay.ui.LocalActs.current.engine.online.collectAsStateWithLifecycle().value == app.relay.core.Online.OFF) Say("This phone is not connected right now. The call cannot reach them until it is.", Type.body, Modifier.fillMaxWidth(), Ui.c.text2, align = TextAlign.Center)
        if (w.note.isNotEmpty()) Say(w.note, Type.body, Modifier.fillMaxWidth(), Ui.c.text2, align = TextAlign.Center)
    }, head = { Held(w) }) { go ->
        Button("Not now", kind = Btn.TEXT, small = true, onClick = onNo)
        Button("Call", small = true, icon = if (w.video) R.drawable.ic_videocam else R.drawable.ic_call, onClick = go)
    }
} }

@Composable
private fun Held(w: Wish) {
    val still = Ui.still; val theirs = Ui.dye.solid; val own = Ui.c.lineStrong; val ground = Ui.c.surface; val ink = Ui.c.ink
    val met = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(Unit) { if (met.value < 1f) met.animateTo(1f, tween(420, 120, Film.enter)) }
    Box(Modifier.fillMaxWidth().height(104.dp).clearAndSetSemantics { }, Alignment.Center) {
        Canvas(Modifier.matchParentSize().clipToBounds()) {
            val mid = size.width / 2; val y = size.height / 2; val u = met.value
            for (side in intArrayOf(-1, 1)) {
                val edge = mid + side * mid; val end = edge + (mid - edge) * u; val sag = 16.dp.toPx() * (1f - 0.55f * u)
                cord(Path().apply { moveTo(edge, y - 10.dp.toPx()); quadraticTo((edge + end) / 2, y + sag, end, y) }, if (side < 0) theirs else own, 5.dp.toPx(), false)
            }
        }
        Avatar(w.chat, w.name, w.face, 88.dp, Modifier.drawBehind { drawCircle(ground, size.minDimension / 2 + 4.dp.toPx()) }, group = w.group)
        Box(Modifier.align(Alignment.Center).offset(32.dp, 32.dp).height(30.dp).drawBehind { drawCircle(ground, 18.dp.toPx()); drawCircle(ink, 15.dp.toPx()) }, Alignment.Center) { Glyph(if (w.video) R.drawable.ic_videocam else R.drawable.ic_call_fill, size = 17.dp, tint = Ui.c.onInk) }
    }
}
