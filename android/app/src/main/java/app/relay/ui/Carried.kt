package app.relay.ui

import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.ChatKind
import app.relay.core.FileKind
import app.relay.core.FileRow
import app.relay.core.Message
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Sending something to somebody: what goes hangs at the top as a patch, those who get it hang on one thread below. So the last look before
// the touch on "Send" answers both questions: what, and to whom.

/** What goes out. [title]: how many of what, or the name of the file; [words]: what is written with it, or all there is. [picture]: of the first of them. */
@Immutable
internal class Goes(val title: String, val words: String, val many: Int = 0, @param:DrawableRes val sign: Int? = null, val picture: (@Composable (Modifier) -> Unit)? = null)

/** "3 photos", "Rental agreement.pdf", "2 files": these files in a few words. */
internal fun filesWords(kinds: List<Int>, name: String): String = when {
    kinds.isEmpty() -> ""
    kinds.all { it == FileKind.IMAGE } -> plural(kinds.size, "photo")
    kinds.all { it == FileKind.VIDEO } -> plural(kinds.size, "video")
    kinds.all { it == FileKind.IMAGE || it == FileKind.VIDEO } -> "${kinds.size} photos and videos"
    kinds.size == 1 -> when (kinds[0]) { FileKind.VOICE -> "Voice message"; FileKind.STICKER -> "Sticker"; else -> name.ifBlank { "1 file" } }
    else -> "${kinds.size} files"
}

private fun fileSign(kind: Int) = when (kind) { FileKind.IMAGE -> R.drawable.ic_image; FileKind.VIDEO -> R.drawable.ic_videocam; FileKind.VOICE -> R.drawable.ic_mic; FileKind.AUDIO -> R.drawable.ic_music_note; FileKind.STICKER -> R.drawable.ic_sticker; else -> R.drawable.ic_description }

/** What another app handed over. */
@Composable
internal fun goesOut(files: List<Uri>, words: String): Goes {
    if (files.isEmpty()) return Goes("", words)
    val c = LocalContext.current
    val all by produceState<List<Attach.Picked>?>(null, files) { value = withContext(Dispatchers.IO) { files.mapNotNull { runCatching { Attach.look(c, it) }.getOrNull() } } }
    val first = all?.firstOrNull { it.kind == FileKind.IMAGE || it.kind == FileKind.VIDEO }
    val seen by produceState<ImageBitmap?>(null, first?.uri) { value = first?.let { f -> runCatching { if (f.kind == FileKind.VIDEO) Attach.frame(c, f.uri, 200) else Attach.bitmap(c, f.uri, 200) }.getOrNull()?.asImageBitmap() } }
    val list = all
    val title = if (list == null) "" else if (list.size < files.size) plural(files.size, "file") else filesWords(list.map { it.kind }, list[0].name)
    val b = seen
    return Goes(title, words, files.size, fileSign(list?.firstOrNull()?.kind ?: -1), if (b == null) null else { m -> Image(b, null, m, contentScale = ContentScale.Crop) })
}

/** What goes on from one chat to others. */
@Composable
internal fun goesOn(list: List<Message>?): Goes {
    val a = LocalActs.current
    val all by produceState<List<FileRow>?>(null, list) { if (list != null) value = a.engine.tx { list.flatMap { files(it.guid) } } }
    val files = all
    if (list.isNullOrEmpty() || files == null) return Goes("", "")
    val first = list[0]; val own = files.filter { it.message == first.guid }
    val shown = files.firstOrNull { !it.once && (it.kind == FileKind.IMAGE || it.kind == FileKind.VIDEO || it.kind == FileKind.STICKER) }
    val picture: (@Composable (Modifier) -> Unit)? = if (shown == null) null else { m -> Picture(shown, m, side = 200) }
    val said = if (own.isNotEmpty() && first.body.isBlank()) "" else preview(first, -1)
    return if (list.size > 1) Goes("${list.size} messages", said.ifEmpty { preview(first, own.firstOrNull()?.kind ?: -1) }, list.size, files.firstOrNull()?.let { fileSign(it.kind) }, picture)
    else Goes(filesWords(own.map { it.kind }, own.firstOrNull()?.name.orEmpty()), said, own.size, own.firstOrNull()?.let { fileSign(it.kind) }, picture)
}

/** The patch that goes out: it hangs from the hem of the cloth on two short threads. Several things lie on each other. Without a title there are two lines of the words. */
@Composable
internal fun HungPatch(x: Goes, dye: Dye, modifier: Modifier = Modifier, large: Boolean = false) {
    val c = Ui.c; val still = Ui.still
    val down = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(Unit) { if (down.value < 1f) down.animateTo(1f, Motion.sag()) } // let down once, when the page comes
    Box(modifier.padding(start = 16.dp, end = 16.dp, top = HEM_ROOM).clearAndSetSemantics { contentDescription = "This goes: " + listOf(x.title, x.words).filter { it.isNotBlank() }.joinToString(", ").ifEmpty { "nothing yet" } }) {
        Row(
            Modifier.graphicsLayer { translationY = -14.dp.toPx() * (1f - down.value) }.drawBehind {
                val r = CornerRadius(16.dp.toPx()); val w = 1.2.dp.toPx()
                drawRoundRect(c.surface, cornerRadius = r); drawRoundRect(if (c.dark) c.lineStrong else c.line, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), r, Stroke(w))
                val i = 5.dp.toPx(); drawRoundRect(dye.solid, Offset(i, i), Size(size.width - 2 * i, size.height - 2 * i), CornerRadius(11.dp.toPx()), Stroke(1.6.dp.toPx(), cap = StrokeCap.Round, pathEffect = seam()), alpha = 0.6f)
                for (at in listOf(28.dp.toPx(), size.width - 28.dp.toPx())) { thread(Offset(at, -HEM_ROOM.toPx() - 6.dp.toPx()), Offset(at, 0f), dye.solid, 2.4.dp.toPx()); knot(Offset(at, 0f), dye.solid, c.bg, 4.dp.toPx(), ring = 1.5.dp.toPx()) }
            }.heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 12.dp),
            Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
        ) {
            if (x.sign != null) Box(Modifier.padding(start = 2.dp).size(if (large) 76.dp else 44.dp).drawBehind {
                // More than one: what lies below looks out.
                val one = CornerRadius(8.dp.toPx())
                for ((n, turn) in listOf(3 to 9f, 2 to -7f)) if (x.many >= n) rotate(turn) { drawRoundRect(c.surface3, cornerRadius = one); drawRoundRect(c.lineStrong, cornerRadius = one, style = Stroke(1.dp.toPx())) }
            }, Alignment.Center) {
                val p = x.picture
                if (p != null) p(Modifier.fillMaxSize().border(1.dp, c.surface, Shape.xs).clip(Shape.xs))
                else Box(Modifier.fillMaxSize().clip(Shape.xs).background(c.surface2).border(1.dp, c.line, Shape.xs), Alignment.Center) { Glyph(x.sign, size = 24.dp, tint = c.text2) }
            }
            Column(Modifier.padding(end = 6.dp)) {
                if (x.title.isNotEmpty()) Say(x.title, if (large) Type.title else Type.titleSmall, color = c.text, lines = if (x.words.isBlank()) 2 else 1)
                if (x.words.isNotBlank() || x.sign == null) Say(x.words.trim().ifEmpty { "Nothing written yet" }, Type.bodySmall, color = if (x.words.isBlank()) c.text3 else if (x.title.isEmpty()) c.text else c.text2, lines = if (x.title.isEmpty()) 2 else 1)
            }
        }
    }
}

/** Those who get it, by the ids that are ticked, in that order. */
@Composable
internal fun whoGets(ids: Set<String>): List<OnThread> {
    val a = LocalActs.current
    val me by a.engine.me.collectAsStateWithLifecycle()
    val chats by remember { a.dao.chatListFlow() }.collectAsStateWithLifecycle(emptyList())
    val friends by remember { a.dao.friendsFlow() }.collectAsStateWithLifecycle(emptyList())
    return remember(ids, me, chats, friends) {
        ids.mapNotNull { id ->
            if (id == me?.id) OnThread(id, NOTES, me?.picture)
            else chats.find { it.chat.id == id }?.let { OnThread(id, it.shown, if (it.chat.kind == ChatKind.GROUP) it.chat.avatar else it.contact?.avatar) }
                ?: friends.find { it.id == id }?.let { OnThread(id, it.shown, it.avatar) }
        }
    }
}

/**
 * The page under the cloth: what goes, the chats to tick, the faces of those who get it, and the [foot] with words and button. Where it is low, as over
 * the keyboard, the chats keep their room: the faces give way first, for the button says how many there are, then the patch. On a phone that lies down both stand beside the chats. [foot] is told when it
 * has to lie side by side.
 */
@Composable
internal fun Handed(x: Goes, who: List<OnThread>, dye: Dye, foot: @Composable (side: Boolean) -> Unit, list: @Composable (Modifier) -> Unit) {
    val lying = low()
    SubcomposeLayout(Modifier.fillMaxSize()) { k ->
        val wide = Constraints(minWidth = k.maxWidth, maxWidth = k.maxWidth)
        val side = lying || k.maxHeight < 330.dp.roundToPx()
        val below = subcompose("foot") { Box(Modifier.background(Ui.c.surface).navigationBarsPadding().padding(horizontal = 12.dp, vertical = if (side) 8.dp else 12.dp)) { foot(side) } }.first().measure(wide.copy(maxHeight = k.maxHeight))
        val free = k.maxHeight - below.height; val rows = (if (side) 132.dp else 164.dp).roundToPx()
        val large = !side && k.maxHeight >= 560.dp.roundToPx() // there the picture has the room to be recognised
        val hung = (HEM_ROOM + maxOf(if (large) 100.dp else 68.dp, 24.dp + Type.bodySmall.lineHeight.toDp() * 2)).roundToPx(); val faces = 60.dp.roundToPx()
        if (lying) { // what goes and who gets it stand to the left of the chats
            val left = if (free < hung + faces) 0 else (k.maxWidth * 0.42f).toInt()
            val goes = if (left == 0) null else subcompose("patch") { Column { HungPatch(x, dye); Gets(who, dye, Modifier.padding(top = 8.dp, start = 10.dp)) } }.first().measure(Constraints(maxWidth = left, maxHeight = free))
            val chats = subcompose("chats") { list(Modifier.padding(top = HEM_ROOM - 8.dp)) }.first().measure(Constraints.fixed(k.maxWidth - left, free.coerceAtLeast(0)))
            return@SubcomposeLayout layout(k.maxWidth, k.maxHeight) { goes?.place(0, 0); chats.place(left, 0); below.place(0, free) }
        }
        val patch = free - hung >= rows; val threaded = free - hung - faces >= rows
        val top = if (!patch) null else subcompose("patch") { HungPatch(x, dye, large = large) }.first().measure(Constraints(maxWidth = k.maxWidth))
        val onIt = if (!threaded) null else subcompose("faces") { Column(Modifier.background(Ui.c.surface)) { Line(); Gets(who, dye, Modifier.padding(top = 8.dp, start = 6.dp, end = 6.dp)) } }.first().measure(wide)
        val middle = (free - (top?.height ?: 0) - (onIt?.height ?: 0)).coerceAtLeast(0)
        val chats = subcompose("chats") { list(Modifier.padding(top = if (patch) 4.dp else HEM_ROOM - 8.dp)) }.first().measure(Constraints.fixed(k.maxWidth, middle))
        layout(k.maxWidth, k.maxHeight) { top?.place(0, 0); chats.place(0, top?.height ?: 0); onIt?.place(0, free - onIt.height); below.place(0, free) }
    }
}

/** The faces on their thread; its place is kept before the first one hangs there, so that nothing moves away from the finger. */
@Composable
private fun Gets(who: List<OnThread>, dye: Dye, modifier: Modifier) {
    val said = if (who.isEmpty()) "Nobody gets it yet" else "It goes to " + named(who.map { it.name })
    Box(modifier.clearAndSetSemantics { contentDescription = said }) {
        FaceThread(who, dye.solid, said = said)
        if (who.isEmpty()) Say("Who gets it?", Type.bodySmall, Modifier.align(Alignment.Center).padding(top = 10.dp), Ui.c.text3, 1)
    }
}

/** A field and the button below it, or the two side by side; one and the same field in both, so that it keeps its words and the keyboard. */
@Composable
internal fun Footed(side: Boolean, field: @Composable () -> Unit, button: @Composable () -> Unit) = Layout({ Box { field() }; Box { button() } }, Modifier.fillMaxWidth()) { m, c ->
    val w = c.maxWidth; val gap = 10.dp.roundToPx()
    val b = m[1].measure(Constraints.fixedWidth(if (side) (w * 0.42f).toInt() else w)); val f = m[0].measure(Constraints.fixedWidth(if (side) w - gap - b.width else w))
    if (side) { val h = maxOf(f.height, b.height); layout(w, h) { f.place(0, (h - f.height) / 2); b.place(w - b.width, (h - b.height) / 2) } }
    else layout(w, f.height + gap + b.height) { f.place(0, 0); b.place(0, f.height + gap) }
}
