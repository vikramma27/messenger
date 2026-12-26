package app.relay.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.core.FileRow
import app.relay.core.FileState
import app.relay.core.Message
import app.relay.core.Online
import app.relay.core.Straight
import app.relay.core.Straight.Step

/** What a file that goes straight from phone to phone does now, in few words. [had]: how many of the [people] in the chat have an own file by now. [net]: this phone has a connection; without one Android calls every network a paid one. */
internal fun farWords(f: FileRow, now: Straight.Now?, had: Int = 0, people: Int = 1, net: Boolean = true): String = when (now?.step) {
    Step.WAITS -> "Waits for the other phone"
    Step.WIFI -> if (net) "Waits for Wi-Fi" else "Waits for the network"
    Step.THEIR_WIFI -> "Waits for Wi-Fi on the other phone"
    Step.ADDRESS -> "Waits for your yes"
    Step.THEIR_ADDRESS -> "Waits for a yes on the other phone"
    Step.HELD -> "On hold"
    Step.THEIR_HOLD -> "On hold on the other phone"
    Step.FULL -> "This phone is too full for it"
    Step.TURN -> "Waits for its turn"
    Step.MEETS -> "Looks for the other phone"
    Step.NO_WAY -> "No way to the other phone right now"
    Step.GETS, Step.GIVES -> "${(now.done * 100 / now.size.coerceAtLeast(1)).coerceIn(0, 99)} %" + now.left?.let { " · " + remains(it) }.orEmpty()
    Step.CHECKS -> "All here, being checked"
    null -> when {
        f.state != FileState.READY -> if (f.state == FileState.ASKED) "Waits for the other phone" else "Tap to load"
        had == 0 -> "Goes when both phones are online"
        had < people -> "Arrived on $had of $people phones"
        else -> "Arrived"
    }
}

/** How long it takes from now on, rounded as people say it. */
internal fun remains(seconds: Long): String = when {
    seconds < 60 -> "less than a minute"
    seconds < 3_600 -> plural((seconds / 60).toInt(), "minute")
    else -> "about ${plural(((seconds + 1_800) / 3_600).toInt(), "hour")}"
}

/** The line under a large file; a touch tells more, and lets the person decide. Nothing for what goes through the service. */
@Composable
internal fun FarLine(m: Message, f: FileRow, color: Color, modifier: Modifier = Modifier) {
    val a = LocalActs.current
    val e = a.engine
    if (!e.straight.far(f.size) || f.once || m.deleted || e.media.making(f)) return
    val all by e.straight.now.collectAsStateWithLifecycle()
    val now = all[f.id]
    val me by e.me.collectAsStateWithLifecycle()
    val online by e.online.collectAsStateWithLifecycle()
    val given = m.mine && f.state == FileState.READY
    if (!given && f.state == FileState.READY) return // it is here, like any other
    if (given && m.chat == me?.id && now == null) return // a note to oneself
    val has by remember(m.guid, f.hash) { e.straight.has(m.guid, f.hash) }.collectAsStateWithLifecycle(emptySet())
    val people by remember(m.chat) { e.dao.countFlow(m.chat) }.collectAsStateWithLifecycle(0)
    val others = (people - 1).coerceAtLeast(1)
    var open by remember(f.id) { mutableStateOf(false) }
    val had = (has - setOfNotNull(me?.id)).size
    val words = farWords(f, now, had, others, online == Online.ON)
    Say(words, Type.bodySmall, modifier.clickable(onClickLabel = "More about this") { open = true }.padding(vertical = 6.dp), color)
    if (open) FarSheet(f, now, words, given && (now != null || had < others)) { open = false }
}

@Composable
private fun FarSheet(f: FileRow, now: Straight.Now?, words: String, goes: Boolean, onClose: () -> Unit) = Sheet(onClose) {
    val a = LocalActs.current
    val c = LocalContext.current
    Column(Modifier.padding(horizontal = 20.dp).fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        Say("${size(c, f.size)}, straight from phone to phone", Type.title)
        Say("A file this large does not go through the service. It goes directly from one phone to the other while both are online. After a break it goes on where it stopped.", Type.body, color = Ui.c.text2)
        Say(words, Type.titleSmall, Modifier.heightIn(min = 24.dp))
        when (now?.step) {
            Step.WIFI -> Button("Go now over mobile data", Modifier.fillMaxWidth()) { a.run { engine.straight.allow(f.id) }; onClose() }
            Step.ADDRESS -> {
                Say("You hide your internet address in calls. On the direct way the other phone would see it.", Type.body, color = Ui.c.text2)
                Button("Go all the same", Modifier.fillMaxWidth()) { a.run { engine.straight.allow(f.id) }; onClose() }
            }
            Step.FULL -> Button("Free up space", Modifier.fillMaxWidth()) { onClose(); freeSpace(c) }
            Step.NO_WAY -> Say("Some networks let no phone through to another. It tries again by itself. In the same Wi-Fi at home it usually works.", Type.body, color = Ui.c.text2)
            Step.HELD -> {
                Say("Nobody gets it from this phone until you let it go on. If you delete the message for everyone, it stops for good.", Type.body, color = Ui.c.text2)
                Button("Go on", Modifier.fillMaxWidth()) { a.run { engine.straight.release(f.id) }; onClose() }
            }
            else -> Unit
        }
        if (goes && now?.step != Step.HELD) Button("Not now", Modifier.fillMaxWidth(), Btn.TONAL) { a.run { engine.straight.hold(f.id) }; onClose() }
        if (f.state != FileState.READY) {
            if (now == null && f.state != FileState.ASKED) Button("Load", Modifier.fillMaxWidth()) { onClose(); a.run { load(f) } }
            else Button("Not now", Modifier.fillMaxWidth(), Btn.TONAL) { a.run { engine.straight.stop(f.id) }; onClose() }
            val came = remember(f.path, now == null) { a.engine.straight.came(f) }
            if (now == null && came > 0) Button("Delete the ${size(c, came)} that came", Modifier.fillMaxWidth(), Btn.TEXT) { a.run { engine.straight.discard(f.id) }; onClose() }
        }
    }
}
