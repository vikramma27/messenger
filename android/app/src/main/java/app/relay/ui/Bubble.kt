package app.relay.ui

import android.graphics.drawable.AnimatedImageDrawable
import android.os.Build
import android.widget.ImageView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.greets
import app.relay.core.sos
import app.relay.core.CallEnd
import app.relay.core.CallNote
import app.relay.core.Content
import app.relay.core.Extra
import app.relay.core.FileKind
import app.relay.core.FileRow
import app.relay.core.FileState
import app.relay.core.GameInvite
import app.relay.core.LinkCard
import app.relay.core.Mention
import app.relay.core.Message
import app.relay.core.MessageItem
import app.relay.core.MessageKind
import app.relay.core.Notes
import app.relay.core.Notice
import app.relay.core.Place
import app.relay.core.Poll
import app.relay.core.Quote
import app.relay.core.SendState
import app.relay.core.json
import app.relay.core.play
import app.relay.core.world
import app.relay.graph
import app.relay.work.PlaceService
import app.relay.work.ShareProvider
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What a bubble needs to know about the chat around it, and what it reports back. */
@Stable
class Thread(
    val me: String, val group: Boolean, val self: Boolean, val name: (String) -> String, val picture: (String) -> String?,
    val onLong: (MessageItem) -> Unit, val onPick: (MessageItem) -> Unit, val onReply: (Message) -> Unit, val onForward: (Message) -> Unit, val onQuote: (String) -> Unit, val onFile: (MessageItem, FileRow) -> Unit, val onWho: (String) -> Unit,
    val onPlay: (MessageItem, FileRow) -> Unit, val onCall: (Boolean) -> Unit,
    /** How far the thread of the page is off its line beside a message, while it swings. */ val sway: (String) -> Float = { 0f }, val fresh: (Message) -> Boolean = { false },
    /** Whether a new message takes over the thread its sender was working ([Handover]). */ val tied: (Message) -> Boolean = { false },
    /** Set in the notes to oneself: there every message is a patch on the cloth ([NotesHead]). */ val kept: Patches? = null,
    /** How many people belong to the chat. */ val crowd: () -> Int = { Int.MAX_VALUE },
    /** Whether its reader said that the answer comes later. */ val promised: (String) -> Boolean = { false },
)

/** Position in a run of messages from one sender. */
class Run(val first: Boolean, val last: Boolean)

@Composable
fun DayMark(at: Long, thread: androidx.compose.ui.unit.Dp = 10.dp) = DayTag(day(at), thread)

@Composable
fun NewMark(n: Int, onSum: (() -> Unit)? = null) = Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp, start = 16.dp, end = 14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    val c = Ui.dye.solid
    Box(Modifier.weight(1f).height(1.dp).background(c.copy(alpha = 0.45f)))
    Say(if (n == 1) "1 new message" else "$n new messages", Type.captionBold, color = c)
    if (onSum != null) Text("Sum up", Modifier.clip(Shape.full).clickable(role = Role.Button, onClickLabel = "Let the assistant sum up what is new", onClick = onSum).border(1.dp, c, Shape.full).padding(horizontal = 12.dp, vertical = 8.dp), color = c, style = Type.captionBold)
    Box(Modifier.weight(1f).height(1.dp).background(c.copy(alpha = 0.45f)))
}

@Composable
fun SystemLine(m: Message, t: Thread) {
    val n = remember(m.extra) { json.decodeFromString(Notice.serializer(), m.extra) }
    val nav = LocalNav.current
    if (n.what == "nudge") return NudgeLine(n.value, n.who.firstOrNull()?.let { t.name(it) } ?: "Somebody")
    Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Say(noticeWords(n) { t.name(it) }, Type.caption, color = Ui.c.text2, align = TextAlign.Center)
        if (n.what == "key") Button("Check", kind = Btn.TEXT, small = true) { nav.go(Page.Safety(n.who.first())) }
        if ((n.what == "pinned" || n.what == Notice.OFF || n.what == Notice.MOVED) && n.value.isNotEmpty()) Button("Show", kind = Btn.TEXT, small = true) { t.onQuote(n.value.substringBefore(' ')) }
    }
}

/** One message: the bubble, what hangs on it, and the gestures. */
@Composable
fun Bubble(x: MessageItem, run: Run, t: Thread, picked: Boolean, picking: Boolean, lit: Boolean, swipe: Boolean, /** Nothing can be written here: a message can still be sent on. */ closed: Boolean = false, /** It comes just now, before the eyes of the reader. */ came: Boolean = false, /** Its place, counted from the newest. */ place: Int = 0) {
    val m = x.message
    val c = Ui.c
    val tap = haptics()
    val shift = remember { mutableFloatStateOf(0f) } // set at once with the finger: a step that waits in line would come after the finger is gone and stop the way back
    val wash = remember { Animatable(0f) }
    LaunchedEffect(lit) { if (lit) { wash.snapTo(1f); wash.animateTo(0f, tween(1_600)) } }
    val stands = LocalSought.current?.at == m.guid // the search is here: it stays lit
    val density = androidx.compose.ui.platform.LocalDensity.current
    val far = with(density) { 64.dp.toPx() }
    val canReply = !m.deleted && m.kind != MessageKind.LOST && m.kind != MessageKind.CALL
    val answers = canReply && !closed
    val sends = canReply && forwards(m) && x.files.none { it.once }
    // The same on every message, whoever wrote it: to the right it is answered, to the left it is sent on. Where one of them cannot be, it does not move that way.
    val drag = rememberDraggableState { d ->
        val was = abs(shift.floatValue) >= far
        val next = (shift.floatValue + d).coerceIn(if (sends) -far * 1.15f else 0f, if (answers) far * 1.15f else 0f)
        shift.floatValue = next
        if (!was && abs(next) >= far) tap.play(Tap.THRESHOLD)
    }
    val said = say(x, t)
    val still = Ui.still
    val named = t.group && !m.mine
    val kept = t.kept
    val done = kept != null && x.done(t.me)
    val weave = if (kept != null) x.weft.color() else Color.Unspecified
    val seam = if (done) c.lineStrong else weave
    val tieAt = if (named) maxOf(28f, 19f * density.fontScale).dp / 2 - 3.dp else 14.dp // the tie meets the face in a group, the bubble elsewhere
    val tie = if (named) senderColor(m.sender) else Ui.dye.solid
    val ground = Ui.dye.ground
    val stage = LocalTheatre.current
    val fresh = remember(m.guid) { !still && t.fresh(m) }
    val tied = remember(m.guid) { fresh && !m.mine && t.tied(m) } // it was being sewn: it is pulled tight where it is, it does not swing in
    val hang = remember(m.guid) { Animatable(if (fresh && !tied && stage == null) (if (kept != null) -2.5f else if (m.mine) 3f else -6f) else 0f) }
    val grow = remember(m.guid) { Animatable(if (fresh && !tied) 0f else 1f) }
    val cloth = if (stage == null) null else rememberFabric(m.guid, came && m.mine)
    // What others wrote is woven while one looks; what one wrote oneself flies in from the field.
    val woven = remember(m.guid) { Animatable(if (came && !m.mine && stage != null) 0f else 1f) }
    if (stage != null && cloth != null) { Feels(stage, cloth, x, t.me); Fates(stage, cloth, m, woven) }
    if (stage != null && cloth != null && came) {
        if (m.mine) DisposableEffect(cloth) { stage.land(cloth); onDispose { } }
        else LaunchedEffect(cloth) {
            if (woven.value >= 1f) return@LaunchedEffect
            if (!tied) { delay(stage.turn().toLong()); stage.play(Lasso(cloth, tie, with(density) { (if (named) 0.dp else tieAt).toPx() }) { woven.value }) }
            stage.kick(1.8f)
            woven.animateTo(1f, tween(if (tied) 260 else 380, easing = LinearEasing))
        }
    }
    LaunchedEffect(m.guid) { if (fresh) { launch { grow.animateTo(1f, Motion.tie()) }; hang.animateTo(0f, Motion.tie()) } }
    Box(
        (if (cloth == null) Modifier else Modifier.row(cloth)).fillMaxWidth().background(if (picked) Ui.dye.solid.copy(alpha = 0.14f) else Ui.dye.solid.copy(alpha = maxOf(0.18f * wash.value, if (stands) 0.12f else 0f))).then(if (picking) Modifier.pickOnTap { t.onPick(x) }.clickable { t.onPick(x) } else Modifier)
            .then(if (swipe && (answers || sends) && !picking) Modifier.draggable(drag, Orientation.Horizontal, onDragStopped = {
                val to = shift.floatValue
                if (to >= far) t.onReply(m) else if (to <= -far) t.onForward(m)
                drag.drag { animate(to, 0f, animationSpec = Motion.soft()) { at, _ -> dragBy(at - shift.floatValue) } } // a new finger on it takes over
            }) else Modifier)
            .drawBehind {
                if (kept != null) { val y = 32.dp.toPx(); return@drawBehind drawLine(seam, Offset(24.dp.toPx() + 9.dp.toPx(), y), Offset(52.dp.toPx() + shift.floatValue.coerceAtLeast(0f), y), 2.5.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round) }
                if (m.mine || !run.first) return@drawBehind
                val y = (12.dp + tieAt).toPx(); val x0 = 10.dp.toPx() + t.sway(m.guid)
                drawLine(tie, Offset(x0, y), Offset(33.dp.toPx() + shift.floatValue, y), 2.5.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round)
                knot(Offset(x0, y), tie, ground, 6.dp.toPx() * grow.value)
            }
            .padding(start = if (kept != null) 0.dp else 32.dp, end = 14.dp, top = if (kept != null) 8.dp else if (!run.first) 3.dp else if (named) 9.dp else 12.dp),
    ) {
        if (kept != null) KnotTick(done, seam, preview(m, x.files.firstOrNull()?.kind ?: -1).take(80), !picking && !m.deleted && !closed && m.kind != MessageKind.LOST, Modifier) { kept.onDone(x, it) }
        val pull = (abs(shift.floatValue) / far).coerceAtMost(1f)
        if (pull > 0) Box(Modifier.align(if (shift.floatValue < 0) Alignment.CenterEnd else Alignment.CenterStart).scale(pull).size(36.dp).clip(Shape.full).background(c.surface), Alignment.Center) { Glyph(if (shift.floatValue < 0) R.drawable.ic_forward else R.drawable.ic_reply, size = 20.dp, tint = c.text2) }
        Row(Modifier.fillMaxWidth().padding(start = if (kept != null) 48.dp else 0.dp).offset { IntOffset(shift.floatValue.roundToInt(), 0) }, if (m.mine && kept == null) Arrangement.End else Arrangement.Start, Alignment.Bottom) {
            BoxWithConstraints(Modifier.weight(1f, false)) {
                val room = if (kept != null) minOf(maxWidth, 560.dp) else minOf(maxWidth * 0.86f, 480.dp)
                Column(Modifier.graphicsLayer { rotationZ = hang.value + (stage?.swing(place) ?: 0f) * (if (m.mine && kept == null) -1f else 1f); transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (m.mine && kept == null) 1f else 0f, 0f) }, horizontalAlignment = if (m.mine && kept == null) Alignment.End else Alignment.Start) {
                    if (named && run.first) Row(Modifier.clip(Shape.s).clickable(onClickLabel = "Who is this") { t.onWho(m.sender) }.heightIn(min = 28.dp).padding(end = 8.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
                        Avatar(m.sender, t.name(m.sender), t.picture(m.sender), 22.dp); Say(t.name(m.sender), Type.captionBold, color = tie, lines = 1)
                    }
                    Box(if (named && run.first) Modifier.padding(top = 1.dp) else Modifier) {
                        val big = 20.dp; val small = Shape.tie
                        val shape = if (kept != null) RoundedCornerShape(14.dp) else if (m.mine) RoundedCornerShape(big, if (run.first) small else big, big, big) else RoundedCornerShape(if (run.first) small else big, big, big, big)
                        val sticker = !m.deleted && x.files.singleOrNull()?.kind == FileKind.STICKER && m.body.isEmpty()
                        val base = if (sticker) Modifier else if (kept != null) Modifier.cut(shape).background(c.surface).sewn(seam, 14.dp, fresh, done).padding(3.dp).then(if (x.files.isEmpty()) Modifier else Modifier.cut(RoundedCornerShape(11.dp))) else if (m.mine) Modifier.cut(shape).background(c.bubbleOut) else Modifier.cut(shape).background(if (named) dyeOf(m.sender).tint else Ui.dye.tint)
                        Tint(if (m.mine && !sticker) c.onBubbleOut else c.text) {
                            Pieces(
                                Modifier.widthIn(max = room).pulledTight(tied && !sticker, shape, tie).then(if (cloth == null) Modifier else Modifier.fabric(cloth) { l -> comes(l, woven.value, tied && m.edited == 0L, if (sticker) null else shape, tie, ground) }).then(base).then(if (stage == null || sticker) Modifier else Modifier.fuse(m) { s -> Path().apply { addOutline(shape.createOutline(s, androidx.compose.ui.unit.LayoutDirection.Ltr, density)) } }).onHold({ at, up -> if (cloth != null && !picking) stage?.finger(cloth, at, up) }) { if (!picking) { tap.play(Tap.LONG); t.onLong(x) } }.combinedClickable(onClickLabel = null, onDoubleClick = if (picking || !canReply) null else { { t.onLong(x) } }) { if (picking) t.onPick(x) }
                                    .semantics(mergeDescendants = false) { contentDescription = said; onLongClick("More") { t.onLong(x); true }; customActions = listOfNotNull(if (answers) CustomAccessibilityAction("Reply") { t.onReply(m); true } else null, if (sends) CustomAccessibilityAction("Forward") { t.onForward(m); true } else null, CustomAccessibilityAction("More") { t.onLong(x); true }) },
                            ) {
                                CompositionLocalProvider(LocalComes provides (came && stage != null)) { if (kept != null) Paper { Inside(x, t); kept.rings(m.guid)?.let { RingsAt(it) } } else Inside(x, t, closed) }
                            }
                        }
                    }
                    if (x.reactions.any { kept == null || it.emoji != Notes.DONE }) Reactions(x, t)
                    if (m.state == SendState.FAILED && m.mine) NotSentLine(m) else if (m.state == SendState.WAITING && m.mine) WaitingWhy(m)
                    if (t.promised(m.guid)) PromiseLine(m.mine, t.name(m.chat))
                }
            }
        }
    }
}

/** A message that comes: woven row by row; where somebody was seen writing, the cloth of the writing sign itself grows into it. */
private fun ContentDrawScope.comes(l: GraphicsLayer, v: Float, tied: Boolean, shape: androidx.compose.ui.graphics.Shape?, thread: Color, bed: Color) {
    if (v >= 1f) return drawLayer(l)
    val s = if (tied) { val k = gentle(v * 1.4f); Size(mid(minOf(size.width, 72.dp.toPx()), size.width, k), mid(minOf(size.height, 38.dp.toPx()), size.height, k)) } else size
    val form = Path().apply { if (shape == null) addRect(Rect(Offset.Zero, s)) else addOutline(shape.createOutline(s, layoutDirection, this@comes)) }
    if (tied) clipPath(form) { weaving(l, 0.3f + 0.7f * v, form, thread, bed) } else weaving(l, v, form, thread, bed)
}

/** When the phone will ring for this note. */
@Composable
private fun RingsAt(at: Long) {
    val nav = LocalNav.current
    Row(Modifier.clip(Shape.s).clickable(onClickLabel = "Show the reminders") { nav.go(Page.Reminders) }.heightIn(min = 40.dp).padding(start = 14.dp, end = 14.dp, bottom = 10.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Glyph(R.drawable.ic_alarm, size = 16.dp, tint = Ui.dye.solid)
        Say("Rings ${dayAndTimeIn(LocalContext.current, at)}", Type.caption, color = Ui.c.text2)
    }
}

/** Everything a screen reader says about a message, in one sentence. */
@Composable
private fun say(x: MessageItem, t: Thread): String {
    val m = x.message
    val c = LocalContext.current
    return buildString {
        append(if (m.mine) "You" else t.name(m.sender)).append(": ")
        append(x.files.singleOrNull()?.takeIf { it.kind == FileKind.STICKER && m.body.isEmpty() && !m.deleted }?.let(::stickerSays) ?: preview(m, x.files.firstOrNull()?.kind ?: -1).ifEmpty { "Message" })
        if (m.body.isNotEmpty() && x.files.isNotEmpty()) append(", with ").append(plural(x.files.size, "file"))
        append(", ").append(clock(c, m.at))
        if (m.edited > 0 && !m.deleted) append(", edited")
        if (m.mine && !t.self) append(", ").append(when (m.state) { SendState.WAITING -> "waiting"; SendState.SENT -> "sent"; SendState.DELIVERED -> "delivered"; SendState.READ -> "read"; else -> "not sent" })
        if (t.kept != null) { if (x.done(t.me)) append(", done") }
        else if (x.reactions.isNotEmpty()) append(", ").append(plural(x.reactions.size, "reaction")).append(": ").append(x.reactions.joinToString(" ") { it.emoji })
    }
}

@Composable
private fun Reactions(x: MessageItem, t: Thread) {
    var who by remember { mutableStateOf(false) }
    val a = LocalActs.current
    Row(Modifier.offset(y = (-7).dp).padding(horizontal = 10.dp), Arrangement.spacedBy(4.dp)) {
        x.reactions.filter { t.kept == null || it.emoji != Notes.DONE }.groupBy { it.emoji }.entries.sortedByDescending { it.value.size }.take(5).forEach { (emoji, all) ->
            val mine = all.any { it.who == t.me }
            val pop = remember { Animatable(if (all.size == 1) 0.6f else 1f) }
            LaunchedEffect(all.size) { pop.animateTo(1f, Motion.snappy()) }
            Row(Modifier.scale(pop.value).heightIn(min = 24.dp).clip(Shape.full).background(Ui.c.surface).border(if (mine) 1.5.dp else 1.dp, if (mine) Ui.dye.solid else Ui.c.line, Shape.full).clickable(onClickLabel = "Who reacted") { who = true }.padding(horizontal = 7.dp, vertical = 2.dp),
                Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { Text(emoji, fontSize = 13.sp); if (all.size > 1) Text("${all.size}", color = Ui.c.text2, style = Type.meta) }
        }
    }
    if (who) Sheet({ who = false }) {
        Say(plural(x.reactions.size, "reaction"), Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        x.reactions.forEach { r -> Item(t.name(r.who), if (r.who == t.me) "Tap to take it back" else null, end = { Text(r.emoji, fontSize = 22.sp) }, onClick = if (r.who == t.me) { { who = false; a.run { chats.react(x.message, null) } } } else null) }
    }
}

// ---- content

@Composable
private fun Inside(x: MessageItem, t: Thread, closed: Boolean = false) {
    val m = x.message
    val quiet = if (m.mine) Ui.c.bubbleOutMeta else Ui.c.text2
    if (m.deleted) return Words("Message deleted", x, t, italic = true)
    when (m.kind) {
        MessageKind.NEWER -> Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) { Say("A kind of message this app does not know yet", Type.bubble, color = quiet); Say("Update the app to see it.", Type.caption, color = quiet); Meta(x, t, Modifier.align(Alignment.End)) }
        MessageKind.LOST -> Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) { Say("Waiting for this message", Type.bubble, color = quiet); Say("It could not be opened, so this phone asked for it again. It comes when the sender is online.", Type.caption, color = quiet); Meta(x, t, Modifier.align(Alignment.End)) }
        MessageKind.CALL -> CallPiece(x, t, closed)
        MessageKind.PLACE -> PlacePiece(x, t)
        MessageKind.POLL -> PollPiece(x, t)
        MessageKind.LIST -> ListPiece(x, t)
        MessageKind.WAKE -> WakePiece(m.extra, m.mine, quiet) { Meta(x, t) }
        MessageKind.CARD -> CardPiece(x, t) { Meta(x, t) }
        MessageKind.MEET -> MeetPiece(x, t) { Meta(x, t) }
        MessageKind.GAME -> app.relay.games.InviteCard(m, remember(m.extra) { json.decodeFromString(Content.serializer(), m.extra) as GameInvite }) { Meta(x, t) }
        else -> {
            if (m.forwarded > 0) Row(Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { Glyph(R.drawable.ic_forward, size = 14.dp, tint = quiet); Say(if (m.forwarded > 4) "Forwarded many times" else "Forwarded", Type.caption, color = quiet) }
            if (m.reply.isNotEmpty()) { val q = remember(m.reply) { json.decodeFromString(Quote.serializer(), m.reply) }; val acts = LocalActs.current; val nav = LocalNav.current
                QuoteBlock(q, m.mine, t.name, Modifier.layoutId(FILL).padding(start = 6.dp, end = 6.dp, top = 6.dp), full = true) { if (q.status) acts.run { Stories.open(acts, nav, q) } else t.onQuote(it) } }
            val looks = x.files.filter { (it.kind == FileKind.IMAGE || it.kind == FileKind.VIDEO) && !it.once }
            memoryOf(m)?.let { val sos = it.sos(); if (sos != null) SosLine(sos, m, quiet, Modifier.layoutId(FILL)) else if (it.greets()) GreetScene(it, t.fresh(m), Modifier.layoutId(FILL)) else MemoryLine(it, m.chat, quiet, Modifier.layoutId(FILL)) }
            remember(m.extra) { m.world() }?.let { w -> app.relay.worlds.WorldPiece(m, w, quiet) { Meta(x, t) }; return }
            remember(m.extra) { m.play() }?.chain?.let { chain ->
                ChainPiece(m, chain, t.name(m.chat), quiet) { Meta(x, t) }
                return
            }
            if (looks.isNotEmpty()) Pictures(x, looks, t, m.body.isEmpty() && looks.size == x.files.size)
            val extra = remember(m.extra) { if (m.extra.isEmpty()) Extra() else json.decodeFromString(Extra.serializer(), m.extra) }
            // A document, a recording and a picture for one look have room for the time in their last line: no empty line for it below.
            val last = x.files.lastOrNull { it !in looks }?.takeIf { m.body.isEmpty() && (it.once || it.kind != FileKind.STICKER) && extra.link == null }
            val time: @Composable () -> Unit = { Meta(x, t) }
            x.files.filter { it !in looks }.forEach { f -> when {
                f.once -> OncePiece(x, f, t, if (f === last) time else null)
                f.kind == FileKind.VOICE || f.kind == FileKind.AUDIO -> VoicePiece(x, f, t, if (f === last) time else null)
                f.kind == FileKind.STICKER -> Box(Modifier.size(150.dp).padding(4.dp).semantics { contentDescription = stickerSays(f) }) { Picture(f, Modifier.fillMaxSize(), ContentScale.Fit) } // around it: what moves is a view of its own, and would keep the words to itself
                else -> FilePiece(x, f, t, if (f === last) time else null)
            } }
            extra.link?.let { LinkPiece(it, m.mine) }
            if (m.body.isNotEmpty()) Words(m.body, x, t, extra.mentions)
            else if (last == null && (looks.isEmpty() || looks.size != x.files.size)) Meta(x, t, Modifier.layoutId(TIMED).padding(end = 12.dp, bottom = 8.dp, start = 12.dp), page = x.files.singleOrNull()?.kind == FileKind.STICKER && m.body.isEmpty()) // a sticker has no bubble
        }
    }
}

/** What a piece of a message asks of the card it stands in, see [Pieces]. */
private const val TIMED = "timed"
private const val FILL = "fill"
private const val FRAME = "frame"
private const val WIDE = "wide"

/** As wide as every card in a chat: a picture, a file, a place, a poll. Cards below each other end at one edge. */
private val CARD = 288.dp

/** A piece that is a card by itself: [Pieces] gives it the width of all cards, or of the widest piece beside it; on a narrow phone all the room there is. */
internal fun Modifier.asCard() = layoutId(WIDE)

/**
 * The pieces of a message, one below the other, all of them ending at the edge of one card. The words with the time ([TIMED]) are as wide as
 * the widest of the others, so the time stands at the edge also under a quote or a line that is wider than they are. A quote ([FILL]) and a
 * card in the message ([asCard]) go from edge to edge. Under a picture ([FRAME]) the words keep to its width.
 */
@Composable
private fun Pieces(modifier: Modifier = Modifier, content: @Composable () -> Unit) = Layout(content, modifier) { m, k ->
    val loose = k.copy(minWidth = 0, minHeight = 0)
    val all = arrayOfNulls<Placeable>(m.size)
    m.forEachIndexed { i, one -> if (one.layoutId != TIMED && one.layoutId != FILL && one.layoutId != WIDE) all[i] = one.measure(loose) }
    val own = maxOf(k.minWidth, all.maxOfOrNull { it?.width ?: 0 } ?: 0)
    val room = if (m.any { it.layoutId == FRAME }) own else k.maxWidth
    val wide = maxOf(own, m.maxOfOrNull { one -> when (one.layoutId) { FILL -> one.maxIntrinsicWidth(Constraints.Infinity); WIDE -> CARD.roundToPx(); else -> 0 } } ?: 0).coerceAtMost(room)
    m.forEachIndexed { i, one -> if (one.layoutId == TIMED) all[i] = one.measure(loose.copy(minWidth = wide, maxWidth = room)) }
    val w = maxOf(wide, all.maxOfOrNull { it?.width ?: 0 } ?: 0)
    m.forEachIndexed { i, one -> if (all[i] == null) all[i] = one.measure(loose.copy(minWidth = w, maxWidth = w)) }
    layout(w, maxOf(k.minHeight, all.sumOf { it?.height ?: 0 })) {
        var y = 0
        all.forEach { p -> if (p != null) { p.placeRelative(0, y); y += p.height } }
    }
}

/** The last line of a piece with the [time] of the message at its end; where both have no room side by side, the time stands below it. A row with a Spacer between them had no room left for the time with large text: it was cut, or not there at all. */
@Composable
internal fun Timed(time: (@Composable () -> Unit)?, line: @Composable () -> Unit) {
    if (time == null) return line()
    Layout({ Box { line() }; Box { time() } }, Modifier.fillMaxWidth()) { m, k ->
        val loose = k.copy(minWidth = 0, minHeight = 0)
        val end = m[1].measure(loose); val own = m[0].measure(loose); val both = own.width + 10.dp.roundToPx() + end.width
        val same = both <= k.maxWidth
        val w = maxOf(k.minWidth, if (same) both else maxOf(own.width, end.width)); val h = if (same) maxOf(own.height, end.height) else own.height + end.height
        layout(w, h) { own.placeRelative(0, if (same) (h - own.height) / 2 else 0); end.placeRelative(w - end.width, if (same) (h - end.height) / 2 else own.height) }
    }
}

private val WEB = Regex("""\bhttps?://[^\s<>"]+[^\s<>".,;:!?)\]}']""", RegexOption.IGNORE_CASE)
fun links(text: String) = WEB.findAll(text)

/** Also as people write them by hand: "www.example.org", or "example.org/page". Where it stands, and the address that opens. */
private val BY_HAND = Regex("""(?<![\w@/.:-])(?:www\.(?:[a-z0-9-]+\.)+[a-z]{2,}|(?:[a-z0-9-]+\.)+(?:com|org|net|in|be|io|app|co|me|tv|gl|gg|ly|de|uk|edu|gov)(?=/))(?:[/?#][^\s<>"]*[^\s<>".,;:!?)\]}'])?""", RegexOption.IGNORE_CASE)
internal fun webIn(text: String): List<Pair<IntRange, String>> {
    if ('.' !in text) return emptyList()
    val sure = links(text).map { it.range to it.value }.toList()
    return (sure + BY_HAND.findAll(text).filter { p -> sure.none { it.first.first <= p.range.last && p.range.first <= it.first.last } }.map { it.range to "https://" + it.value }).sortedBy { it.first.first }
}
/** An address short enough for a button: without what is the same in all of them. */
internal fun shortWeb(url: String) = url.substringAfter("://").removePrefix("www.").substringBefore('?').trimEnd('/').let { if (it.length > 34) it.take(33) + "…" else it }

/** The text of a message with its links and mentions; time and state sit at the end of the last line. */
@Composable
private fun Words(text: String, x: MessageItem, t: Thread, mentions: List<Mention> = emptyList(), italic: Boolean = false) {
    val mine = x.message.mine
    val c = Ui.c
    val kept = t.kept
    val strong = if (mine && kept == null) Ui.c.onBubbleOut else Ui.dye.solid
    val struck by androidx.compose.animation.core.animateFloatAsState(if (kept != null && x.done(t.me)) 1f else 0f, tween(if (Ui.still) 0 else 420), label = "struck")
    val sought = LocalSought.current
    val here = sought?.at == x.message.guid
    val marks = remember(text, sought?.words) { if (sought == null || italic) emptyList() else found(text, sought.words) }
    // Quoted lines hang on a thread at the side, lines of a list have a knot there. The whole message makes room for them, so that all its lines begin in one column.
    val rows = remember(text) { if (italic) emptyList() else lined(text) }
    val quiet = if (mine && kept == null) c.bubbleOutMeta else c.text2
    val shown = remember(text, mentions, strong, marks, here, quiet) {
        buildAnnotatedString {
            var at = 0
            val web = links(text).toList(); val taken = web.map { it.range }
            for (l in web) {
                append(text.substring(at, l.range.first))
                withLink(LinkAnnotation.Url(l.value, TextLinkStyles(SpanStyle(if (marks.isEmpty()) strong else Color.Unspecified, textDecoration = TextDecoration.Underline)))) { append(l.value) } // a mark brings its own letters
                if (marks.isNotEmpty()) addStyle(SpanStyle(strong), l.range.first, l.range.last + 1)
                at = l.range.last + 1
            }
            append(text.substring(at))
            mentions.filter { it.from in 0 until it.to && it.to <= text.length }.forEach { addStyle(SpanStyle(strong, fontWeight = FontWeight.Bold), it.from, it.to) }
            for ((f, look) in forms(text, taken)) { addStyle(look, f.first + 1, f.last); addStyle(HIDDEN, f.first, f.first + 1); addStyle(HIDDEN, f.last, f.last + 1) }
            for (r in rows) { addStyle(HIDDEN, r.from, r.from + 2); if (r.dress == Dress.QUOTE) addStyle(SpanStyle(quiet), r.from + 2, r.to) }
            if (kept != null) {
                val head = text.indexOf('\n') // the first line of a longer note is its name
                if (head in 1..60 && text.length > head + 1) addStyle(SpanStyle(fontWeight = FontWeight(680)), 0, head)
                Notes.TAG.findAll(text).forEach { g -> if (taken.none { it.first <= g.range.first && g.range.last <= it.last }) addLink(LinkAnnotation.Clickable(g.value, TextLinkStyles(SpanStyle(if (marks.isEmpty()) strong else Color.Unspecified, fontWeight = FontWeight(620)))) { kept.onTag(g.value.drop(1).lowercase()) }, g.range.first, g.range.last + 1) }
            }
            if (text.any { it in '\u0B80'..'\u0BFF' }) addStyle(SpanStyle(localeList = LocaleList("ta")), 0, text.length)
            for (r in marks) addStyle(SpanStyle(MARK_INK, background = if (here) MARK_HERE else MARK), r.first, r.last + 1)
        }
    }
    val onlyEmoji = !italic && remember(text) { text.length <= 24 && text.isNotBlank() && text.none { it.isLetterOrDigit() || it in '!'..'/' || it in ':'..'@' } && android.icu.text.BreakIterator.getCharacterInstance().run { setText(text.trim()); var n = 0; while (next() != android.icu.text.BreakIterator.DONE) n++; n <= 3 } }
    var lines by remember { mutableStateOf<TextLayoutResult?>(null) }
    var whole by remember { mutableStateOf(false) }
    // The search stands here: the found word itself comes into view, also in a message longer than the screen, or folded.
    val view = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    LaunchedEffect(here, marks, whole, lines?.size) {
        val r = lines; val at = marks.firstOrNull()?.first
        if (!here || at == null || r == null || r.layoutInput.text.text != text) return@LaunchedEffect
        if (!whole && r.hasVisualOverflow && at >= r.getLineEnd(r.lineCount - 1, true)) whole = true else view.bringIntoView(r.getBoundingBox(at).inflate(48f))
    }
    val side = if (rows.isEmpty()) 0.dp else 14.dp
    val back = remember(text) { rows.isNotEmpty() && android.text.TextDirectionHeuristics.FIRSTSTRONG_LTR.isRtl(text, 0, text.length) } // written from the right: the thread is there
    Layout({
        Text(shown, Modifier.bringIntoViewRequester(view).clearAndSetSemantics { }.padding(start = if (back) 0.dp else side, end = if (back) side else 0.dp).drawWithContent { // a thread through what is done
            drawContent()
            val r = lines
            if (r != null && r.layoutInput.text.text == text) sideThread(r, rows, if (back) size.width + 8.dp.toPx() else -8.dp.toPx(), strong)
            if (struck > 0f && r != null) for (i in 0 until r.lineCount) { val k = (struck * r.lineCount - i).coerceIn(0f, 1f); val a = r.getLineLeft(i); val z = r.getLineRight(i); val y = r.getLineTop(i) + (r.getLineBottom(i) - r.getLineTop(i)) * 0.54f; if (k > 0f && z > a) drawLine(c.text2, Offset(a, y), Offset(a + (z - a) * k, y), 1.6.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round) }
        }, color = if (italic) (if (mine) c.bubbleOutMeta else c.text2) else Color.Unspecified,
            style = (if (onlyEmoji) Type.display else Type.bubble).forText(text).written().let { if (italic) it.copy(fontStyle = FontStyle.Italic) else it }, maxLines = if (whole) Int.MAX_VALUE else 24, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, onTextLayout = { lines = it })
        Meta(x, t)
    }, Modifier.layoutId(TIMED).padding(start = 14.dp, end = 13.dp, top = 9.dp, bottom = 9.dp)) { m, k ->
        val body = m[0].measure(k.copy(minWidth = 0, minHeight = 0))
        val meta = m[1].measure(k.copy(minWidth = 0, minHeight = 0))
        val gap = 10.dp.roundToPx()
        val r = lines
        val last = r?.let { if (it.layoutInput.text.text == text) it.getLineRight(it.lineCount - 1).roundToInt() + side.roundToPx() else null } ?: body.width
        val same = last + gap + meta.width <= k.maxWidth
        val w = maxOf(body.width, if (same) last + gap + meta.width else meta.width, k.minWidth)
        val h = if (same) maxOf(body.height, meta.height) else body.height + meta.height
        layout(w, h) { body.place(0, 0); meta.place(w - meta.width, h - meta.height) }
    }
    if (!whole && lines?.hasVisualOverflow == true) Button("Read more", kind = Btn.TEXT, small = true, modifier = Modifier.padding(start = 4.dp)) { whole = true }
}

@Composable
private fun Meta(x: MessageItem, t: Thread, modifier: Modifier = Modifier, over: Boolean = false, page: Boolean = false) {
    val m = x.message
    val color = if (over) Color.White else if (m.mine && !page) Ui.c.bubbleOutMeta else Ui.c.text2
    Row(modifier.clearAndSetSemantics { testTag = "time" }, Arrangement.spacedBy(4.dp, Alignment.End), Alignment.CenterVertically) {
        if (m.starred) Glyph(R.drawable.ic_star_fill, size = 12.dp, tint = color)
        if (m.pinned > 0) Glyph(R.drawable.ic_push_pin_fill, size = 12.dp, tint = color)
        if (m.timer > 0) Glyph(R.drawable.ic_timer, size = 13.dp, tint = color)
        if (m.edited > 0 && !m.deleted) Text("edited", color = color, style = Type.meta)
        Text(clock(LocalContext.current, m.at), color = color, style = Type.meta, softWrap = false)
        if (m.mine && !m.deleted && !t.self) StateMark(m.state, color, read = if (over) color else if (page) Ui.dye.solid else dyeOnBubble())
    }
}

/**
 * While messages are being picked, a touch anywhere on a message picks it: the photo, the poll, the link or the play button in it
 * does not answer then. Seen before the parts of the message see it; a scroll is let through.
 */
@Composable
private fun Modifier.pickOnTap(go: () -> Unit): Modifier {
    val now by rememberUpdatedState(go)
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var far = false
            while (true) {
                val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                if ((c.position - down.position).getDistance() > viewConfiguration.touchSlop) far = true
                if (!c.pressed) { if (!far) { c.consume(); now() }; break }
            }
        }
    }
}

/** A long press anywhere on the message, also on a photo, a quote or a card inside it: seen before the parts see it, and kept from them. */
@Composable
private fun Modifier.onHold(/** Where the finger goes afterwards, and that it was lifted. */ after: (Offset, Boolean) -> Unit, go: () -> Unit): Modifier {
    val now by rememberUpdatedState(go); val then by rememberUpdatedState(after)
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val long = viewConfiguration.longPressTimeoutMillis
            fun here(c: PointerInputChange) = (c.position - down.position).getDistance() < viewConfiguration.touchSlop
            val short = withTimeoutOrNull(long) {
                var only: PointerInputChange?
                do { only = awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull() } while (only != null && only.pressed && here(only))
                listOfNotNull(only)
            }
            // A busy phone hands over the finger's coming and going at once, before the clock above has rung: how long it was down stands in the touch itself.
            val late = short?.singleOrNull()?.takeIf { it.id == down.id && !it.pressed && here(it) && it.uptimeMillis - down.uptimeMillis >= long }
            if (late != null) {
                then(down.position, false); now(); then(late.position, true); late.consume()
            } else if (short == null) {
                then(down.position, false); now()
                do { val e = awaitPointerEvent(PointerEventPass.Initial); e.changes.find { it.id == down.id }?.let { then(it.position, !it.pressed) }; e.changes.forEach { it.consume() } } while (e.changes.any { it.pressed })
            }
        }
    }
}

@Composable
fun QuoteBlock(q: Quote, mine: Boolean, name: (String) -> String, modifier: Modifier = Modifier, full: Boolean = false, onClick: ((String) -> Unit)? = null) {
    val c = Ui.c
    val rule = if (mine) c.bubbleOutMeta else senderColor(q.who)
    Row(modifier.clip(Shape.quote).background(if (mine) Ui.c.onBubbleOut.copy(alpha = 0.12f) else Ui.c.surface.copy(alpha = 0.7f)).then(if (onClick != null) Modifier.clickable { onClick(q.id) } else Modifier).height(IntrinsicSize.Min)) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(rule))
        Column(Modifier.weight(1f, full).padding(horizontal = 8.dp, vertical = 5.dp)) {
            Say(name(q.who), Type.captionBold, color = if (mine) c.onBubbleOut else rule, lines = 1)
            Say(bare(q.text).replace('\n', ' ').ifEmpty { when (q.kind) { FileKind.IMAGE -> "Photo"; FileKind.VIDEO -> "Video"; FileKind.VOICE -> "Voice message"; FileKind.AUDIO -> "Audio"; FileKind.STICKER -> "Sticker"; -1 -> "Message"; else -> "Document" } }, Type.bodySmall, color = if (mine) c.bubbleOutMeta else c.text2, lines = 1)
        }
        QuoteThumb(q)
    }
}

@Composable
private fun LinkPiece(l: LinkCard, mine: Boolean) {
    val c = LocalContext.current
    val a = LocalActs.current
    Column(Modifier.asCard().padding(start = 6.dp, end = 6.dp, top = 6.dp).fillMaxWidth().clip(Shape.quote).background(if (mine) Ui.c.onBubbleOut.copy(alpha = 0.12f) else Ui.c.surface.copy(alpha = 0.7f))
        .clickable { if (l.url.startsWith("https://", true) || l.url.startsWith("http://", true)) if (runCatching { c.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(l.url))) }.isFailure) a.say("There is no browser on this phone.") }.padding(10.dp)) { // a web page, nothing else
        val sign = isSign(l) // a page's own sign stands beside the words; blown up to the width of the bubble it is only large
        if (!sign) LinkPicture(l, Modifier.padding(bottom = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (sign) LinkPicture(l, Modifier.width(52.dp))
            Column(Modifier.weight(1f, false)) {
                Say(android.net.Uri.parse(l.url).host.orEmpty(), Type.caption, color = if (mine) Ui.c.bubbleOutMeta else Ui.c.text2, lines = 1)
                Say(l.title, Type.titleSmall, lines = 2)
            }
        }
        if (l.about.isNotEmpty()) Say(l.about, Type.bodySmall, color = if (mine) Ui.c.bubbleOutMeta else Ui.c.text2, lines = 2)
    }
}

// ---- pictures and files

private val drawn = object : android.util.LruCache<String, ImageBitmap>(48 shl 20) { override fun sizeOf(k: String, v: ImageBitmap) = v.width * v.height * 4 }

/** A picture from an attachment: the tiny copy first, the real one as soon as it is decoded. */
@Composable
fun Picture(f: FileRow, modifier: Modifier, scale: ContentScale = ContentScale.Crop, side: Int = 720, blank: Color = Ui.c.surface2) {
    val e = LocalActs.current.engine
    val small = remember(f.id, f.thumb == null) { tiny(f.thumb) }
    val key = "${f.path}/$side"
    val moving = Build.VERSION.SDK_INT >= 28 && f.kind != FileKind.VIDEO && (f.mime == "image/gif" || f.mime == "image/webp")
    if (moving && f.state == FileState.READY) {
        val still = Ui.still // one that runs already goes back to its first picture
        val d by produceState<android.graphics.drawable.Drawable?>(null, key, still) { value = withContext(Dispatchers.IO) { runCatching { if (Build.VERSION.SDK_INT >= 28) movingPicture(e.media.open(f).use { it.readBytes() }) else null }.getOrNull() } }
        return AndroidView({ ImageView(it) }, modifier, update = { v -> v.scaleType = if (scale == ContentScale.Fit) ImageView.ScaleType.FIT_CENTER else ImageView.ScaleType.CENTER_CROP; v.setImageDrawable(d); if (Build.VERSION.SDK_INT >= 28 && !still) (d as? AnimatedImageDrawable)?.start() })
    }
    val big by produceState(drawn.get(key), key, f.state) {
        if (f.state == FileState.READY && value == null) value = withContext(Dispatchers.IO) {
            runCatching {
                if (f.kind == FileKind.VIDEO) reading { r -> r.setDataSource(ChannelSource { e.media.seek(f) }); if (Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(0, android.media.MediaMetadataRetriever.OPTION_PREVIOUS_SYNC, side, side) else r.getFrameAtTime(0) }
                else decode({ e.media.open(f) }, side)
            }.getOrNull()?.asImageBitmap()
        }?.also { drawn.put(key, it) }
    }
    val b = big ?: small
    if (b != null && LocalTheatre.current != null && scale == ContentScale.Crop) Loomed(small, big, modifier, scale)
    else if (b != null) Image(b, null, modifier, contentScale = scale) else Box(modifier.background(blank))
}

/** Progress, "tap to load" and "tap to retry" for one file. */
@Composable
internal fun Loading(f: FileRow, waiting: Boolean, color: Color = Color.White) {
    val e = LocalActs.current.engine
    val all by e.media.progress.collectAsStateWithLifecycle()
    val p = all[f.id]
    when {
        p != null || waiting && f.state == FileState.READY || f.state == FileState.LOADING -> if (p == null) Spinner(36.dp, color) else ProgressRing(p, 40.dp, color)
        f.state == FileState.FAILED -> { val why by remember(f.id) { e.media.why(f.id) }.collectAsStateWithLifecycle(null); val set by e.settings.collectAsStateWithLifecycle(); Glyph(R.drawable.ic_replay, size = 28.dp, tint = color, label = notLoaded(why, set.atticPlace)) }
        f.state == FileState.REMOTE -> Glyph(R.drawable.ic_download, size = 28.dp, tint = color, label = "Tap to load")
        f.state == FileState.ASKED -> Asking(36.dp, color)
        f.state == FileState.GONE -> Glyph(R.drawable.ic_visibility_off, size = 28.dp, tint = color, label = FILE_GONE)
    }
}

@Composable
private fun Pictures(x: MessageItem, all: List<FileRow>, t: Thread, bare: Boolean) {
    val shown = all.take(4)
    val media = LocalActs.current.engine.media; val nav = LocalNav.current
    val walk = remember(x.message.extra) { if (all.size == 1) walkOf(x.message) else null }
    @Composable fun one(f: FileRow, i: Int, modifier: Modifier, making: Boolean = media.making(f)) = Box(modifier.growsFrom(f.id).cut(Shape.m).clickable(onClickLabel = if (f.state == FileState.READY) "Open" else "Load") { if (walk != null && f.state == FileState.READY) nav.go(Page.WalkSeen(x.message.chat, x.message.guid)) else if (!making) t.onFile(x, f) }.semantics { contentDescription = if (f.kind == FileKind.VIDEO) "Video" else walk?.let(::heardOf) ?: "Photo" }, Alignment.Center) {
        Picture(f, Modifier.fillMaxSize().wovenIn(x.message.guid, walk, f.state == FileState.READY))
        val busy = x.message.mine && x.message.state == SendState.WAITING
        if (f.state != FileState.READY || busy) Box(Modifier.size(56.dp).clip(Shape.full).background(Color.Black.copy(alpha = 0.5f)), Alignment.Center) { Loading(f, busy) }
        if (busy) Stop(x.message.guid) // a cross over the share: takes it back while it has not left this phone
        val word = when (f.state) { FileState.ASKED -> FILE_ASKED; FileState.GONE -> FILE_GONE; else -> null }
        if (word != null && all.size < 3 && !LocalActs.current.engine.straight.far(f.size)) Text(word, Modifier.align(Alignment.BottomCenter).padding(8.dp, 8.dp, 8.dp, 36.dp).clip(Shape.full).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 10.dp, vertical = 4.dp).clearAndSetSemantics { }, color = Color.White, style = Type.meta)
        if (f.state == FileState.READY && !busy && f.kind == FileKind.VIDEO) Box(Modifier.size(52.dp).clip(Shape.full).background(Color.Black.copy(alpha = 0.5f)), Alignment.Center) { Glyph(R.drawable.ic_play_arrow, tint = Color.White, label = "Play") }
        if (f.kind == FileKind.VIDEO) Text(length(f.millis), Modifier.align(Alignment.TopStart).padding(8.dp).clip(Shape.full).background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 8.dp, vertical = 2.dp), color = Color.White, style = Type.meta)
        if (i == 3 && all.size > 4) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)), Alignment.Center) { Text("+${all.size - 4}", color = Color.White, style = Type.headline) }
    }
    Column(Modifier.layoutId(FRAME).padding(4.dp)) {
        val f = shown[0]; val r = if (f.width > 0 && f.height > 0) (f.width.toFloat() / f.height).coerceIn(0.56f, 1.9f) else 1.3f
        val wide = if (shown.size > 1 || r >= 1) 280.dp else (330 * r).dp
        Box {
            if (shown.size == 1) { one(f, 0, Modifier.width(wide).aspectRatio(r)) }
            else Column(Modifier.width(280.dp), Arrangement.spacedBy(3.dp)) { shown.chunked(2).forEachIndexed { row, two -> Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) { two.forEachIndexed { i, f -> one(f, row * 2 + i, Modifier.weight(1f).aspectRatio(if (two.size == 1) 2f else 1f)) } } } }
            if (bare) Meta(x, t, Modifier.align(Alignment.BottomEnd).padding(8.dp).clip(Shape.full).background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 8.dp, vertical = 2.dp), over = true)
        }
        // Below the picture, not on it: there the sign for loading, the length and the time have their places.
        if (all.size < 3) all.forEach { FarLine(x.message, it, if (x.message.mine) Ui.c.bubbleOutMeta else Ui.c.text2, Modifier.width(wide).padding(horizontal = 10.dp)) }
    }
}

/** A photo or video that can be opened once. */
@Composable
private fun OncePiece(x: MessageItem, f: FileRow, t: Thread, time: (@Composable () -> Unit)?) {
    val quiet = if (x.message.mine) Ui.c.bubbleOutMeta else Ui.c.text2
    val open = !x.message.mine && !f.opened && f.state != FileState.GONE
    Row(Modifier.asCard().then(if (open) Modifier.clickable { t.onFile(x, f) } else Modifier).padding(12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Box(Modifier.size(40.dp), Alignment.Center) { if (open && f.state != FileState.READY && f.state != FileState.REMOTE) Loading(f, false, LocalTint()) else Glyph(if (open || x.message.mine) R.drawable.ic_looks_one else R.drawable.ic_visibility_off) }
        Column(Modifier.weight(1f)) { Say(if (f.kind == FileKind.VIDEO) "Video" else "Photo", Type.titleSmall); Timed(time) { Say(if (x.message.mine) (if (f.opened) "Opened" else "Can be opened once") else if (open) "Tap to open once" else "Opened", Type.bodySmall, color = quiet) } }
    }
}

@Composable private fun LocalTint() = androidx.compose.material3.LocalContentColor.current

@Composable
private fun FilePiece(x: MessageItem, f: FileRow, t: Thread, time: (@Composable () -> Unit)?) {
    val c = LocalContext.current
    val mine = x.message.mine
    val card = Modifier.asCard().clickable(onClickLabel = "Open") { t.onFile(x, f) }.padding(12.dp)
    val sign = @Composable {
        Box(Modifier.size(44.dp).clip(Shape.s).background(if (mine) Ui.c.onBubbleOut.copy(alpha = 0.12f) else Ui.c.surface.copy(alpha = 0.7f)), Alignment.Center) {
            val busy = mine && x.message.state == SendState.WAITING
            if (f.state != FileState.READY || busy) Loading(f, busy, LocalTint()) else Glyph(R.drawable.ic_description)
        }
    }
    val words: @Composable (Modifier) -> Unit = { m ->
        Column(m) {
            Say(f.name.ifEmpty { "Document" }, Type.titleSmall, lines = 2)
            Timed(time) { Say(listOf(f.name.substringAfterLast('.', "").uppercase(), size(c, f.size), when (f.state) { FileState.ASKED -> if (LocalActs.current.engine.straight.far(f.size)) "" else FILE_ASKED; FileState.GONE -> FILE_GONE; else -> "" }).filter { it.isNotEmpty() }.joinToString(" · "), Type.bodySmall, color = if (mine) Ui.c.bubbleOutMeta else Ui.c.text2) }
            FarLine(x.message, f, if (mine) Ui.c.bubbleOutMeta else Ui.c.text2)
        }
    }
    // Beside the sign, very large letters have no room even for a short name.
    if ((LocalLetters.current ?: LocalDensity.current.fontScale) > 1.5f) Column(card, Arrangement.spacedBy(8.dp)) { sign(); words(Modifier) }
    else Row(card, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { sign(); words(Modifier.weight(1f)) }
}

@Composable
private fun VoicePiece(x: MessageItem, f: FileRow, t: Thread, time: (@Composable () -> Unit)?) {
    val a = LocalActs.current
    val c = Ui.c
    val mine = x.message.mine
    val now by a.graph.voice.now.collectAsStateWithLifecycle()
    val marks by a.graph.voice.marks.collectAsStateWithLifecycle()
    val s by a.engine.settings.collectAsStateWithLifecycle()
    val on = now?.takeIf { it.file.id == f.id }
    val at = on?.at ?: marks[f.id]
    val long = f.millis.takeIf { it > 0 } ?: on?.file?.millis ?: 0 // of some files only the player knows it
    val quiet = if (mine) c.bubbleOutMeta else c.text2
    val strong = if (mine) Ui.c.onBubbleOut else Ui.dye.solid
    var text by remember(f.id) { mutableStateOf<String?>(null) }
    var tongue by remember(f.id) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val can = a.graph.assistant.canHear || a.graph.scribe.can
    var grows by remember { mutableStateOf("") }; var asks by remember { mutableStateOf(false) }; var work by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    /** An empty text: listened, but nothing was understood. A [language] picked here is kept for this person. [alone]: nobody asked for it, so nothing is asked back. */
    fun hear(language: String? = null, alone: Boolean = false) { if (!busy && (text == null || language != null)) { busy = true; grows = ""; work = a.run { try {
        tongue = language ?: graph.assistant.tongue(f)
        if (graph.assistant.way(tongue) == app.relay.ai.Assistant.Way.NONE) asks = !alone else text = graph.assistant.transcribe(f, language) { grows = it }.orEmpty()
    } catch (x: IllegalStateException) { if (x is kotlinx.coroutines.CancellationException || x.message != "speech_language" || !graph.scribe.can || alone) throw x; asks = true } // Android has not this language, but it can be fetched
    finally { busy = false } } } }
    /** What stands there already is kept. */
    fun stop() { work?.cancel(); if (grows.isNotEmpty()) text = grows }
    androidx.compose.runtime.DisposableEffect(f.id) { onDispose { work?.cancel() } } // out of sight nobody listens on
    LaunchedEffect(f.id, f.state) { if (f.state == FileState.READY) a.graph.voice.measure(a.engine, f) }
    LaunchedEffect(s.transcripts, f.state) { if (s.transcripts && can && f.state == FileState.READY && f.kind == FileKind.VOICE) hear(alone = true) }
    Column(Modifier.asCard().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = if (time != null) 2.dp else 0.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            val ink = if (mine) c.bubbleOut else Ui.dye.onSolid
            val left = if (long > 0) 1f - (at ?: 0L).toFloat() / long else 1f
            Bobbin(left, on?.playing == true, on?.speed ?: 1f, if (mine) Ui.c.onBubbleOut else Ui.dye.solid, ink, Modifier.size(44.dp).clip(Shape.full).clickable(onClickLabel = if (on?.playing == true) "Pause" else "Play") { t.onPlay(x, f) }) {
                if (f.state != FileState.READY) Loading(f, false, ink) else Glyph(if (on?.playing == true) R.drawable.ic_pause else R.drawable.ic_play_arrow, tint = ink, label = if (on?.playing == true) "Pause" else "Play")
            }
            Column(Modifier.weight(1f)) {
                if (f.kind == FileKind.AUDIO && f.name.isNotEmpty()) Say(f.name, Type.titleSmall, lines = 1)
                // Drag along the yarn to choose where it plays from, also before the first play.
                YarnLine(f.wave, long, at, on?.playing == true, on?.speed ?: 1f, if (mine) c.onBubbleOut else c.text, if (mine) c.bubbleOut else Ui.dye.tint, Modifier.unwinds(if (mine) c.onBubbleOut else Ui.dye.solid, if (mine) c.bubbleOut else Ui.dye.tint), lead = f.kind == FileKind.VOICE || f.name.isEmpty()) { share -> a.graph.voice.seek(f, share) }
            }
        }
        Timed(if (text == null) time else null) { androidx.compose.foundation.layout.FlowRow(Modifier.heightIn(min = 32.dp), Arrangement.spacedBy(8.dp), Arrangement.Center, Alignment.CenterVertically) {
            Text(if (at != null && at > 0) "${length(at)} / ${length(long)}" else length(long), color = quiet, style = Type.meta)
            if (f.kind == FileKind.VOICE && !f.once) HeardMark(x.message, t.group, quiet, strong)
            if (on != null) Text(when (on.speed) { 1f -> "1×"; 1.5f -> "1.5×"; else -> "2×" }, Modifier.clip(Shape.full).clickable(onClickLabel = "Speed") { a.graph.voice.faster() }.padding(horizontal = 8.dp, vertical = 6.dp), color = strong, style = Type.captionBold)
            if (on?.ear == true) Glyph(R.drawable.ic_phone, size = 16.dp, tint = quiet, label = "Through the earpiece")
            if (can && f.kind == FileKind.VOICE && f.state == FileState.READY && text == null) Text(if (busy) "Listening… Stop" else "Show text", Modifier.clip(Shape.full).clickable(role = Role.Button) { if (busy) stop() else hear() }.padding(horizontal = 6.dp, vertical = 6.dp), color = strong, style = Type.captionBold)
        } }
        if (busy && grows.isNotEmpty() && text == null) Say(grows, Type.bodySmall, color = quiet)
        text?.let {
            Say((if (busy) grows.ifEmpty { it } else it).ifEmpty { "Nothing could be understood." }, Type.bodySmall)
            if (it.isNotEmpty()) Say(trustShort(tongue), Type.caption, color = quiet)
            Timed(time) { Row(Modifier.padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (busy) Text("Listening… Stop", Modifier.clip(Shape.full).clickable(role = Role.Button) { stop() }.padding(horizontal = 6.dp, vertical = 8.dp), color = strong, style = Type.captionBold)
                else for ((code, word) in listOf("en" to "In English", "ta" to "In Tamil", app.relay.ai.BOTH to "In both")) if (code != tongue && (code != app.relay.ai.BOTH || a.graph.scribe.can))
                    Text(word, Modifier.clip(Shape.full).clickable(role = Role.Button, onClickLabel = "Listen again") { hear(code) }.padding(horizontal = 6.dp, vertical = 8.dp), color = strong, style = Type.captionBold)
            } }
        }
    }
    if (asks) HearSheet("Which language is spoken?", tongue, "Write it down", onClose = { asks = false }) { hear(it) }
}

// ---- calls, places, polls, lists

/** The choices of each person as they count: only those the poll has, and one at most where only one may be chosen, whatever another phone sent. */
internal fun counted(p: Poll, all: List<app.relay.core.Ballot>): Map<String, List<Int>> = all.associate { b ->
    val picks = b.picks.split(',').mapNotNull(String::toIntOrNull).filter { it in p.options.indices }.distinct()
    b.who to if (p.many) picks else picks.take(1)
}

@Composable
private fun CallPiece(x: MessageItem, t: Thread, /** Nobody can be called from here any more. */ closed: Boolean) {
    val n = remember(x.message.extra) { json.decodeFromString(CallNote.serializer(), x.message.extra) }
    val missed = !x.message.mine && n.end == CallEnd.MISSED
    val back = missed && !closed
    val high = androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.4f // the time goes under the words, so that none of them is broken
    @Composable fun Time(m: Modifier = Modifier) = Text(clock(LocalContext.current, x.message.at), m.semantics { testTag = "time" }, color = if (x.message.mine) Ui.c.bubbleOutMeta else Ui.c.text2, style = Type.meta)
    Column(Modifier.asCard()) { Row(Modifier.clickable(onClickLabel = if (missed) "Call back" else "Call") { t.onCall(n.video) }.padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = if (back) 4.dp else 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(Shape.full).background(if (x.message.mine) Ui.c.onBubbleOut.copy(alpha = 0.12f) else Ui.c.surface.copy(alpha = 0.7f)), Alignment.Center) { Glyph(if (n.video) R.drawable.ic_videocam else R.drawable.ic_call, size = 20.dp, tint = if (missed) Ui.c.danger else LocalTint()) }
        Column(Modifier.weight(1f)) { Say(callWords(n, x.message.mine), Type.titleSmall); if (!missed) Say(if (n.millis >= 1000) inAll(n.millis) else "Tap to call", Type.bodySmall, color = if (x.message.mine) Ui.c.bubbleOutMeta else Ui.c.text2); if (high) Time(Modifier.align(Alignment.End)) }
        if (!high) Time(Modifier.align(Alignment.Bottom))
    }
        if (back) CallBackRow(x.message.chat, Modifier.padding(end = 10.dp, bottom = 6.dp)) { t.onCall(n.video) }
    }
}

@Composable
private fun PlacePiece(x: MessageItem, t: Thread) {
    val p = remember(x.message.extra) { json.decodeFromString(Content.serializer(), x.message.extra) as Place }
    val c = LocalContext.current
    val a = LocalActs.current
    val nav = LocalNav.current
    val mine = x.message.mine
    val now = if (p.until > 0) rememberNow(10_000) else 0
    val live = p.until > now && p.until > 0
    val quiet = if (mine) Ui.c.bubbleOutMeta else Ui.c.text2
    val strong = if (mine) Ui.c.onBubbleOut else Ui.dye.solid
    fun see() = nav.go(Page.SeePlace(x.message.guid))
    Column(Modifier.asCard().padding(6.dp)) {
        if (p.map.isNotEmpty()) MapPicture(p, Modifier.fillMaxWidth().height(136.dp).clip(Shape.m), live) { see() }
        Row(Modifier.fillMaxWidth().clip(Shape.s).clickable(onClickLabel = "Open the map") { see() }.padding(horizontal = 6.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Box(Modifier.size(40.dp), Alignment.Center) { if (live) Rings(Modifier.fillMaxSize(), inner = 10.dp, count = 3, color = LocalTint()); Glyph(R.drawable.ic_location_on, size = 24.dp) }
            Column(Modifier.weight(1f)) {
                Say(p.label.ifEmpty { if (p.until > 0) "Live location" else "Location" }, Type.titleSmall)
                Timed(if (mine && live) null else ({ Meta(x, t) })) { Say(when { live -> placeAge(now, maxOf(x.message.edited, x.message.at))?.let { "$it · until ${clock(c, p.until)}" } ?: "Until ${clock(c, p.until)}"; p.until > 0 -> "Sharing has ended"; p.accuracy > 0 -> "Within ${p.accuracy.roundToInt()} m"; p.map.isNotEmpty() -> "Chosen on the map"; else -> "%.5f, %.5f".format(java.util.Locale.ROOT, p.lat, p.lon) }, Type.bodySmall, color = quiet) }
            }
        }
        if (mine && live) Box(Modifier.padding(horizontal = 6.dp)) { Timed({ Meta(x, t) }) {
            Text("Stop sharing", Modifier.clip(Shape.full).clickable { a.run { PlaceService.stop(c, x.message.guid) } }.padding(vertical = 10.dp), color = strong, style = Type.label)
        } }
    }
}

@Composable
private fun PollPiece(x: MessageItem, t: Thread) {
    val a = LocalActs.current
    val p = remember(x.message.extra) { json.decodeFromString(Content.serializer(), x.message.extra) as Poll }
    val c = Ui.c
    val mine = x.message.mine
    val over = p.over(if (p.until > 0 && !p.closed) rememberNow(10_000) else 0) // while it is looked at, it closes at its time
    val here = LocalContext.current
    var closing by remember { mutableStateOf(false) }
    if (closing) Ask("Close the poll?", "Nobody can choose any more, also you. This cannot be undone.", "Close", onNo = { closing = false }) { closing = false; a.run { chats.closePoll(x.message) } }
    val quiet = if (mine) c.bubbleOutMeta else c.text2
    val votes = remember(x.ballots, p) { counted(p, x.ballots) }
    val my = votes[t.me].orEmpty()
    val people = votes.count { it.value.isNotEmpty() }
    var who by remember { mutableStateOf(false) }
    val ink = if (mine) c.onBubbleOut else Ui.dye.solid
    val ground = if (mine) c.bubbleOut else if (t.group) dyeOf(x.message.sender).tint else Ui.dye.tint
    val few = t.crowd() <= HANDFUL
    val most = p.options.indices.maxOfOrNull { i -> votes.count { i in it.value } } ?: 0
    Column(Modifier.asCard().padding(12.dp), Arrangement.spacedBy(6.dp)) {
        Say(p.question, Type.titleSmall)
        Say(if (over) "Closed" else (if (p.many) "Choose one or more" else "Choose one") + if (p.until > 0) ", until ${dayAndTimeIn(here, p.until)}" else "", Type.caption, color = quiet)
        p.options.forEachIndexed { i, o ->
            val n = votes.count { i in it.value }
            val on = i in my
            val won = over && n > 0 && n == most // the one that won, or all that are equal
            val pale = over && !won
            val beads = if (few) votes.filter { i in it.value }.keys.sortedWith(compareBy({ it != t.me }, { it })).map { id -> dyeOf(id).let { if (mine) dyeOnBubble(it) else it.solid }.let { if (pale) it.copy(alpha = 0.45f) else it } } else null
            Column(Modifier.fillMaxWidth().clip(Shape.s).clickable(enabled = !over) { a.run { chats.pick(x.message, i) } }.padding(vertical = 6.dp).semantics(mergeDescendants = true) { contentDescription = "$o, ${plural(n, "vote")}" + (if (on) ", your choice" else "") + if (won) ", the most" else "" }) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    // Once it is over there is nothing to tick any more: only one's own choice keeps its mark.
                    Box(Modifier.size(20.dp).clip(if (p.many) Shape.xs else Shape.full).then(if (on) Modifier.background(if (pale) quiet else ink) else if (over) Modifier else Modifier.border(1.5.dp, quiet, if (p.many) Shape.xs else Shape.full)), Alignment.Center) { if (on) Glyph(R.drawable.ic_check, size = 14.dp, tint = ground) }
                    Say(o, if (won) Type.bodySmall.copy(fontWeight = FontWeight(720)) else Type.bodySmall, Modifier.weight(1f), if (pale) quiet else LocalContentColor.current)
                    Text("$n", color = if (pale) quiet else LocalContentColor.current, style = if (won) Type.meta.copy(fontWeight = FontWeight(720)) else Type.meta)
                }
                Votes(n, people, beads, if (pale) quiet.copy(alpha = 0.6f) else ink, quiet.copy(alpha = 0.5f), ground, won, Modifier.padding(start = 28.dp))
            }
        }
        Timed({ Meta(x, t) }) { Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (people == 0) "No votes yet" else plural(people, "vote"), Modifier.clip(Shape.full).then(if (people > 0) Modifier.clickable { who = true } else Modifier).padding(vertical = 6.dp), color = if (people == 0) quiet else if (mine) Ui.c.onBubbleOut else Ui.dye.solid, style = Type.captionBold)
            if (mine && !over) Text("Close", Modifier.clip(Shape.full).clickable(onClickLabel = "Close the poll") { closing = true }.border(1.2.dp, quiet.copy(alpha = 0.6f), Shape.full).padding(horizontal = 12.dp, vertical = 5.dp), color = Ui.c.onBubbleOut, style = Type.captionBold)
        } }
    }
    if (who) Sheet({ who = false }) {
        Say(p.question, Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        p.options.forEachIndexed { i, o -> val all = votes.filter { i in it.value }.keys; if (all.isNotEmpty()) { Section(o); all.forEach { Item(t.name(it)) } } }
    }
}

/** In a chat of so many people or fewer one sees who chose what. */
private const val HANDFUL = 8

/**
 * What a choice has got, as thread: while the chat is small a bead for every vote, in the colour of the person; else a thread as long as its
 * share of the [people] who voted. The rest is dashed. [tied]: the poll is over and nothing has more: its thread is tied off.
 * Hidden from a screen reader, the choice says its number itself.
 */
@Composable
private fun Votes(n: Int, people: Int, beads: List<Color>?, ink: Color, soft: Color, ground: Color, tied: Boolean, modifier: Modifier) {
    val still = Ui.still
    val to = if (beads != null) beads.size.toFloat() else n.toFloat() / people.coerceAtLeast(1)
    val at by animateFloatAsState(to, if (still) snap() else tween(300), label = "votes")
    val end by animateFloatAsState(if (tied) 1f else 0f, if (still) snap() else tween(300), label = "tied")
    val last = remember { arrayOf(emptyList<Color>()) } // the colours of beads that are on their way off
    if (beads != null && beads.size >= last[0].size || at == to) last[0] = beads.orEmpty()
    val shown = last[0]
    Canvas(modifier.fillMaxWidth().height(18.dp).clearAndSetSemantics { }) {
        val m = size.height / 2; val w = size.width; val tail = 14.dp.toPx() // room for the ends of a tied thread
        val step = minOf(22.dp.toPx(), (w - tail) / HANDFUL)
        val x = if (beads != null) at * step else at * (w - tail)
        if (x < w - 1) thread(Offset(x + (tail - 2.dp.toPx()) * end, m), Offset(w, m), soft, 1.6.dp.toPx(), effect = future())
        if (x > 0.5f) cord(Path().apply { moveTo(1.dp.toPx(), m); lineTo(x, m) }, ink, (if (beads != null) 2.4.dp else 4.dp).toPx())
        if (beads != null) shown.forEachIndexed { k, color ->
            val s = (at - k).coerceIn(0f, 1f); if (s <= 0f) return@forEachIndexed
            val o = Offset((k + 0.5f) * step, m); val r = 6.5.dp.toPx() * s
            drawCircle(ground, r + 1.5.dp.toPx(), o); drawCircle(color, r, o); drawCircle(Color.White.copy(alpha = 0.4f), r * 0.24f, o + Offset(-0.34f * r, -0.36f * r))
        }
        if (end > 0f && x > 0.5f) { // tied off: a knot, and the two ends that stick out of it
            val k = Offset(x + 2.dp.toPx(), m); val far = 9.dp.toPx() * end
            for (q in -1..1 step 2) drawLine(ink, k, k + Offset(far, q * far * 0.62f), 2.4.dp.toPx(), StrokeCap.Round)
            drawCircle(ground, 5.5.dp.toPx() * end, k); drawCircle(ink, 4.dp.toPx() * end, k)
        }
    }
}

@Composable
private fun ListPiece(x: MessageItem, t: Thread) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val id = x.message.extra
    val list by remember(id) { a.dao.listFlow(id) }.collectAsStateWithLifecycle(null)
    val items by remember(id) { a.dao.itemsFlow(id) }.collectAsStateWithLifecycle(emptyList())
    val quiet = if (x.message.mine) Ui.c.bubbleOutMeta else Ui.c.text2
    Column(Modifier.asCard().clickable(onClickLabel = "Open the list") { nav.go(Page.OneList(id, x.message.chat)) }.padding(12.dp), Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Glyph(kindIcon(list?.kind ?: 0), size = 20.dp); Say(list?.title ?: x.message.body, Type.titleSmall, Modifier.weight(1f)) }
        items.filter { !it.done }.take(4).forEach { SayLinked("•  ${it.text}", Type.bodySmall, lines = 1, mark = Color.Unspecified) }
        Timed({ Meta(x, t) }) { Say(if (list?.gone == true) "Removed" else if (items.isEmpty()) "Empty. Tap to add" else "${items.count { it.done }} of ${items.size} done", Type.caption, color = quiet) }
    }
}

/** Opens a document in another app, through a pipe that leaves nothing readable on the storage. */
fun openOutside(c: android.content.Context, f: FileRow) = ShareProvider.view(c, f.name.ifEmpty { "file" }, f.mime) { c.graph.engine.media.open(f) }
