package app.relay.ui

import androidx.compose.runtime.rememberUpdatedState
import androidx.emoji2.emojipicker.EmojiPickerView
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.graphics.luminance
import android.view.ContextThemeWrapper
import android.Manifest
import android.net.Uri
import android.view.inputmethod.EditorInfo
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.content.MediaType
import androidx.compose.foundation.content.ReceiveContentListener
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.content.hasMediaType
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.delete
import androidx.compose.foundation.text.input.insert
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.semantics.heading
import app.relay.games.Emblem
import app.relay.games.about
import app.relay.games.crowd
import app.relay.games.gameDye
import app.relay.games.gameKinds
import app.relay.R
import app.relay.core.Contact
import app.relay.core.FileRow
import app.relay.core.LinkCard
import app.relay.core.Mention
import app.relay.core.Message
import app.relay.core.Quote
import app.relay.core.b64
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val FIELD = androidx.compose.foundation.shape.RoundedCornerShape(26.dp)

/** What is being written: the text, what it answers or changes, and who it names. */
@Stable
class Writing(start: String) {
    val text = TextFieldState(start)
    var reply by mutableStateOf<Message?>(null)
    var edit by mutableStateOf<Message?>(null)
    val named = mutableStateListOf<Pair<String, String>>() // who, "@Name"
    val focus = FocusRequester()

    fun mentions(all: String): List<Mention> = named.distinct().mapNotNull { (who, tag) -> all.indexOf(tag).takeIf { it >= 0 }?.let { Mention(who, it, it + tag.length) } }
    fun set(s: String) = text.setTextAndPlaceCursorAtEnd(s)
    fun done() { text.clearText(); reply = null; edit = null; named.clear() }
}

/** Lets a keyboard know that nothing typed here may be remembered. Keyboards are asked, not forced. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun PrivateKeys(on: Boolean, content: @Composable () -> Unit) = if (!on) content() else InterceptPlatformTextInput({ request, next ->
    next.startInputMethod(PlatformTextInputMethodRequest { attrs -> request.createInputConnection(attrs).also { attrs.imeOptions = attrs.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING } })
}, content)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Composer(chat: String, w: Writing, people: List<Contact>, name: (String) -> String, embedded: Boolean, onFiles: (List<Uri>, Boolean) -> Unit, onVoice: (FileRow) -> Unit, onSent: () -> Unit) {
    val a = LocalActs.current
    val c = Ui.c
    val tap = haptics()
    val s by a.engine.settings.collectAsStateWithLifecycle()
    var attach by remember { mutableStateOf(false) }
    var emoji by remember { mutableStateOf(false) }
    var later by remember { mutableStateOf(false) }
    var shelf by remember { mutableStateOf(false) }
    val here = LocalContext.current
    val keys = LocalSoftwareKeyboardController.current
    val rec = rememberRecording(onVoice)
    val text = w.text.text.toString()
    val card = linkCard(text, s.linkPreviews && w.edit == null)

    LaunchedEffect(chat) { snapshotFlow { w.text.text.toString() }.drop(1).collectLatest { t ->
        if (t.isNotEmpty()) a.chats.typing(chat, true)
        if (w.edit == null) { delay(500); a.run { chats.change(chat) { it.copy(draft = t) } } }
    } }
    DisposableEffect(chat) { onDispose { val t = if (w.edit == null) w.text.text.toString() else ""; a.run { if (engine.tx { chat(chat) } != null) chats.change(chat) { it.copy(draft = t) } }; a.chats.typing(chat, false) } }

    fun send(at: Long? = null) {
        val t = w.text.text.toString().trim()
        if (t.isEmpty()) return
        val m = w.mentions(t)
        val edit = w.edit
        val reply = w.reply
        val link = card?.takeIf { t.contains(it.url) }
        w.done()
        tap.play(Tap.SEND)
        a.chats.typing(chat, false)
        a.run {
            try { if (edit != null) chats.edit(edit, t, m) else if (at != null) { chats.schedule(chat, due(at), t, reply = reply, mentions = m, link = link); say("It goes out ${dayAndTimeIn(here, at)}.") } else { chats.send(chat, t, reply = reply, mentions = m, link = link); chats.change(chat) { it.copy(draft = "") } } }
            catch (x: Exception) { if (w.text.text.isEmpty()) w.set(t); throw x } // nothing typed is ever lost
        }
        onSent()
    }

    Column(Modifier.fillMaxWidth().background(Ui.dye.ground)) {
        val at = remember(text, w.text.selection) { mentionAt(text, w.text.selection) }
        if (at != null && people.isNotEmpty()) {
            val fit = people.filter { it.shown.contains(at.second, true) || it.handle.startsWith(at.second, true) }.take(20)
            val all = people.size > 1 && "everybody".startsWith(at.second, true) // a group: name all members at once
            if (fit.isNotEmpty() || all) LazyColumn(Modifier.fillMaxWidth().heightIn(max = 200.dp).background(c.surface)) {
                if (all) item("*") { Item("Everybody", "Reaches all members, also those who muted the group") { w.text.edit { delete(at.first, w.text.selection.end); insert(at.first, "@everybody ") }; w.named += app.relay.core.Everyone.WHO to "@everybody" } }
                items(fit, { it.id }) { p -> Item(p.shown, "@${p.handle}", end = { Avatar(p.id, p.shown, p.avatar, 32.dp) }) { val tag = "@" + p.shown; w.text.edit { delete(at.first, w.text.selection.end); insert(at.first, "$tag ") }; w.named += p.id to tag } }
            }
        }
        val quote = w.edit?.let { Quote(it.guid, it.sender, it.body) } ?: w.reply?.let { Quote(it.guid, it.sender, it.body) }
        if (quote != null) Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 6.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            Glyph(if (w.edit != null) R.drawable.ic_edit else R.drawable.ic_reply, Modifier.padding(horizontal = 6.dp), 20.dp, c.text2, if (w.edit != null) "Editing" else "Replying to")
            QuoteBlock(quote, false, name, Modifier.weight(1f))
            IconBtn(R.drawable.ic_close, "Cancel") { if (w.edit != null) w.text.clearText(); w.edit = null; w.reply = null }
        }
        if (card != null) Say("${card.title} · ${Uri.parse(card.url).host}", Type.caption, Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp), c.text2, 1)
        if (rec.active && rec.locked) RecordingBar(rec)
        else Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 10.dp), Arrangement.spacedBy(6.dp), Alignment.Bottom) {
            if (!rec.active && !embedded && w.edit == null) IconBtn(R.drawable.ic_add, "Attach", Modifier.padding(vertical = 2.dp), c.text, size = 26.dp) { keys?.hide(); attach = true }
            if (rec.active) RecordingHint(rec, Modifier.weight(1f))
            else Row(Modifier.weight(1f).heightIn(min = 52.dp).clip(FIELD).background(c.surface).border(1.dp, c.line, FIELD), verticalAlignment = Alignment.Bottom) {
                Box(Modifier.size(18.dp))
                PrivateKeys(s.privateKeyboard) {
                    BasicTextField(
                        w.text, Modifier.weight(1f).padding(vertical = 14.dp).focusRequester(w.focus).semantics { contentDescription = "Message" }
                            .contentReceiver(object : ReceiveContentListener { override fun onReceive(transferableContent: androidx.compose.foundation.content.TransferableContent) = transferableContent.let { t -> if (!t.hasMediaType(MediaType.Image)) t else t.consume { item -> item.uri?.let { onFiles(listOf(it), true); true } ?: false } } }),
                        textStyle = Type.body.forText(text).copy(color = c.text), cursorBrush = SolidColor(Ui.dye.solid), lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 6),
                        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = if (s.enterSends) ImeAction.Send else ImeAction.Default), onKeyboardAction = if (s.enterSends) { { send() } } else null,
                        decorator = { inner -> Box { if (text.isEmpty()) Say("Message", Type.body, color = c.text2, lines = 1); inner() } },
                    )
                }
                IconBtn(if (emoji) R.drawable.ic_keyboard else R.drawable.ic_mood, if (emoji) "Keyboard" else "Emoji", Modifier.padding(vertical = 2.dp), c.text2) { if (emoji) { emoji = false; w.focus.requestFocus(); keys?.show() } else { keys?.hide(); emoji = true } }
                val nav = LocalNav.current
                if (text.isEmpty() && !embedded) IconBtn(R.drawable.ic_photo_camera, "Camera", Modifier.padding(vertical = 2.dp), c.text2) { nav.go(Page.Camera(chat)) }
                else if (text.isNotBlank() && !embedded && w.edit == null) IconBtn(R.drawable.ic_schedule, "Send later", Modifier.padding(vertical = 2.dp), c.text2) { keys?.hide(); later = true }
            }
            val writes = text.isNotBlank() || w.edit != null
            MainButton(writes, w.edit != null, rec, if (w.edit == null && !embedded) { { keys?.hide(); later = true } } else null) { send() }
        }
        if (emoji) {
            if (!embedded) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp)) { Chip("Emoji", !shelf) { shelf = false }; Chip("Stickers", shelf) { shelf = true } }
            if (shelf && !embedded) StickerShelf(chat, { w.reply.also { w.reply = null } }, Modifier.fillMaxWidth().height(280.dp), onSent) else EmojiPad(Modifier.fillMaxWidth().height(280.dp)) { e -> w.text.edit { insert(selection.end, e) } }
        }
    }
    if (later) TimeSheet("Send later", WAITS_HERE, "Send", { later = false }) { send(it) }
    if (attach) AttachSheet(chat, { attach = false }, { attach = false; emoji = true; shelf = true }, onFiles)
    rec.Permission()
}

/** The "@nam" just before the cursor, if there is one: where it starts and what was typed of the name. */
private fun mentionAt(t: String, sel: TextRange): Pair<Int, String>? {
    if (!sel.collapsed || sel.end > t.length) return null
    val i = t.lastIndexOf('@', (sel.end - 1).coerceAtLeast(0))
    if (i < 0 || i >= sel.end || i > 0 && !t[i - 1].isWhitespace()) return null
    val q = t.substring(i + 1, sel.end)
    return if (q.length > 24 || '\n' in q) null else i to q
}

/** A page's title, asked for by this phone only when the person allowed it. */
@Composable
private fun linkCard(text: String, on: Boolean): LinkCard? {
    val url = if (on) links(text).firstOrNull()?.value?.takeIf { it.startsWith("https://", true) } else null
    return produceState<LinkCard?>(null, url) { value = null; if (url != null) { delay(600); value = WebCard.read(url) } }.value
}

// ---- the round button: send, or hold to talk

@Composable
private fun MainButton(writes: Boolean, edits: Boolean, rec: Recording, onLater: (() -> Unit)?, onSend: () -> Unit) {
    val c = Ui.c
    // Pulled down, the button hangs on the thread of what is still to come: let go, and choose the time.
    val pull = remember { androidx.compose.animation.core.Animatable(0f) }
    val scope = rememberCoroutineScope()
    val tap = haptics()
    val far = with(androidx.compose.ui.platform.LocalDensity.current) { 24.dp.toPx() }
    val grow = if (rec.active) 20.dp * rec.level else 0.dp
    Box(Modifier.size(52.dp).then(if (writes) Modifier.clip(Shape.full).combinedClickable(onClickLabel = if (edits) "Save" else "Send", onLongClickLabel = if (onLater != null) "Send later" else null, onLongClick = onLater?.let { { tap.play(Tap.LONG); it() } }, onClick = onSend).then(if (onLater == null) Modifier else Modifier.draggable(androidx.compose.foundation.gestures.rememberDraggableState { d -> val was = pull.value; val next = (was + d).coerceIn(0f, far * 1.2f); if (was < far && next >= far) tap.play(Tap.THRESHOLD); scope.launch { pull.snapTo(next) } }, androidx.compose.foundation.gestures.Orientation.Vertical, onDragStopped = { if (pull.value >= far) onLater(); pull.animateTo(0f, Motion.tie()) })) else Modifier.recordOnHold(rec)).semantics { contentDescription = if (writes) (if (edits) "Save" else "Send") else "Hold to record a voice message" }, Alignment.Center) {
        if (rec.active) Canvas(Modifier.size(52.dp)) { drawCircle(c.ink, size.minDimension / 2 + (grow + 6.dp).toPx(), alpha = 0.35f, style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx())); drawCircle(c.ink, size.minDimension / 2 + (grow / 2).toPx(), alpha = 0.3f) }
        if (pull.value > 0f) Canvas(Modifier.size(52.dp)) { drawLine(c.ink, center, Offset(center.x, center.y + pull.value), 2.4.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round, future()) }
        Box(Modifier.offset { IntOffset(0, pull.value.roundToInt()) }.size(52.dp).clip(Shape.full).background(c.ink), Alignment.Center) {
            AnimatedContent(writes to edits, transitionSpec = { fadeIn(Motion.fast()) togetherWith fadeOut(Motion.fast()) }, label = "send") { (w, e) -> Glyph(if (!w) R.drawable.ic_mic else if (e) R.drawable.ic_check else R.drawable.ic_arrow_upward, tint = c.onInk) }
        }
    }
}

@Stable
class Recording(private val acts: Acts, private val c: android.content.Context, private val tap: Haptics, private val scope: kotlinx.coroutines.CoroutineScope, private val onDone: (FileRow) -> Unit) {
    private var r: Recorder? = null
    var active by mutableStateOf(false)
    var locked by mutableStateOf(false)
    var paused by mutableStateOf(false)
    var level by mutableFloatStateOf(0f)
    var millis by mutableLongStateOf(0)
    var slide by mutableStateOf(Offset.Zero)
    val loud = mutableStateListOf<Float>()
    var asking by mutableStateOf(false)

    fun allowed() = Access(c).has(Manifest.permission.RECORD_AUDIO)

    fun start(): Boolean {
        if (!allowed()) { asking = true; return false }
        if (acts.graph.calls.busy.value) { acts.say("End the call first. Then you can record."); return false }
        acts.graph.voice.pause()
        val x = Recorder(c)
        try { x.start() } catch (_: Exception) { x.cancel(); acts.say("The microphone is in use by another app."); return false }
        r = x
        active = true; locked = false; paused = false; loud.clear(); slide = Offset.Zero
        tap.play(Tap.START)
        scope.launch { while (r === x) { level = level * 0.5f + x.level() * 0.5f; millis = x.millis; if (!paused) { loud += level; if (loud.size > 48) loud.removeAt(0) }; if (x.millis > 15 * 60_000) finish(); delay(50) } }
        return true
    }

    fun lock() { locked = true; tap.play(Tap.LOCK) }
    fun hold() { r?.let { if (paused) it.resume() else it.pause(); paused = !paused } }
    fun cancel() { r?.cancel(); end() }
    fun finish() {
        val done = r?.finish()
        end()
        if (done == null) return acts.say("Hold to record, let go to send.")
        acts.run { onDone(Attach.voice(engine, done.first, done.second, done.third)) }
    }
    private fun end() { r = null; active = false; locked = false; level = 0f; millis = 0 }

    @Composable
    fun Permission() {
        if (!asking) return
        val access = Access(LocalContext.current)
        var refused by remember { mutableStateOf(false) }
        val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) asking = false else refused = true }
        Ask("Use the microphone?", if (refused) "Android is not allowing it at the moment. You can change that in the app's settings." else "To record voice messages. Nothing is recorded until you hold the button.", if (refused) "Open settings" else "Continue", danger = false, no = "Not now", onNo = { asking = false }) {
            if (refused) { asking = false; access.openDetails() } else ask.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
}

@Composable
private fun rememberRecording(onDone: (FileRow) -> Unit): Recording {
    val a = LocalActs.current
    val c = LocalContext.current
    val tap = haptics()
    val scope = rememberCoroutineScope()
    val latest = androidx.compose.runtime.rememberUpdatedState(onDone)
    val r = remember { Recording(a, c, tap, scope) { latest.value(it) } }
    DisposableEffect(Unit) { onDispose { if (r.active) r.cancel() } }
    return r
}

private fun Modifier.recordOnHold(r: Recording) = pointerInput(r) {
    val far = 96.dp.toPx()
    awaitEachGesture {
        val down = awaitFirstDown()
        if (r.locked || !r.start()) return@awaitEachGesture
        var moved = Offset.Zero
        while (true) {
            val e = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
            if (e.changedToUp()) break
            moved += e.positionChange()
            e.consume()
            r.slide = moved
            if (moved.x < -far) { r.cancel(); return@awaitEachGesture }
            if (moved.y < -far * 0.7f) { r.lock(); return@awaitEachGesture }
        }
        if (r.active && !r.locked) r.finish()
    }
}

@Composable
private fun RecordingHint(r: Recording, modifier: Modifier) = Row(modifier.heightIn(min = 52.dp).padding(horizontal = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
    Box(Modifier.size(10.dp).clip(Shape.full).background(Ui.c.danger))
    Text(length(r.millis), color = Ui.c.text, style = Type.meta.copy(fontSize = Type.bodySmall.fontSize))
    Say("‹ Slide to cancel", Type.bodySmall, Modifier.weight(1f).offset { IntOffset(r.slide.x.coerceIn(-160f, 0f).roundToInt(), 0) }, Ui.c.text2, 1)
    Column(horizontalAlignment = Alignment.CenterHorizontally) { Glyph(R.drawable.ic_arrow_upward, size = 16.dp, tint = Ui.c.text2); Say("Lock", Type.caption, color = Ui.c.text2) }
}

@Composable
private fun RecordingBar(r: Recording) = Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 10.dp).heightIn(min = 52.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
    val c = Ui.c
    IconBtn(R.drawable.ic_delete, "Delete the recording", tint = c.danger) { r.cancel() }
    Text(length(r.millis), color = c.text, style = Type.meta.copy(fontSize = Type.bodySmall.fontSize))
    Canvas(Modifier.weight(1f).height(32.dp).padding(horizontal = 6.dp)) { val step = size.width / 48; r.loud.forEachIndexed { i, v -> val h = (size.height * v).coerceAtLeast(3.dp.toPx()); drawRoundRect(c.ink, Offset(i * step, (size.height - h) / 2), Size(step * 0.6f, h), CornerRadius(step * 0.3f)) } }
    IconBtn(if (r.paused) R.drawable.ic_mic else R.drawable.ic_pause, if (r.paused) "Go on recording" else "Pause") { r.hold() }
    Box(Modifier.size(52.dp).clip(Shape.full).background(c.ink).clickable(onClickLabel = "Send") { r.finish() }.semantics { contentDescription = "Send" }, Alignment.Center) { Glyph(R.drawable.ic_arrow_upward, tint = c.onInk) }
}

@Composable
fun EmojiPad(modifier: Modifier, onPick: (String) -> Unit) {
    val dark = Ui.c.bg.luminance() < 0.5f
    val pick by rememberUpdatedState(onPick)
    AndroidView({ c -> EmojiPickerView(ContextThemeWrapper(c, if (dark) R.style.EmojiDark else R.style.Emoji)).apply { setOnEmojiPickedListener { pick(it.emoji) } } }, modifier)
}

// ---- attach

@Composable
private fun AttachSheet(chat: String, onClose: () -> Unit, onShelf: () -> Unit, onFiles: (List<Uri>, Boolean) -> Unit) {
    val nav = LocalNav.current
    var part by remember { mutableStateOf("") }
    val media = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { onClose(); if (it.isNotEmpty()) onFiles(it, false) }
    val docs = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { onClose(); if (it.isNotEmpty()) onFiles(it.take(20), true) }
    val sound = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { onClose(); if (it.isNotEmpty()) onFiles(it.take(20), false) }
    when (part) {
        "poll" -> return PollSheet(chat, onClose)
        "list" -> return NewListSheet(chat, onClose)
    }
    if (part == "game") return Sheet(onClose) {
        Say("Play together", Type.headline, Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        fun open(kind: String) { onClose(); nav.go(Page.NewGame(kind, chat)) }
        gameKinds.forEach { kind -> Item(gameName(kind), "${about(kind)} ${crowd(kind)}.", end = { Emblem(kind, 36.dp, gameDye(kind).solid) }) { open(kind) } }
    }
    Sheet(onClose) {
        val all = listOf(
            Way("Gallery", R.drawable.ic_photo_library) { media.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
            Way("Camera", R.drawable.ic_photo_camera) { onClose(); nav.go(Page.Camera(chat)) },
            Way("Document", R.drawable.ic_description) { docs.launch(arrayOf("*/*")) },
            Way("Location", R.drawable.ic_location_on) { onClose(); nav.go(Page.PickPlace(chat)) },
            Way("Contact", R.drawable.ic_contact) { onClose(); nav.go(Page.GiveCard(chat)) },
            Way("Audio", R.drawable.ic_music_note) { sound.launch(arrayOf("audio/*")) },
            Way("Poll", R.drawable.ic_ballot) { part = "poll" },
            Way("Event", R.drawable.ic_event) { onClose(); nav.go(Page.Meeting(chat)) },
            Way("Sticker", R.drawable.ic_sticker, go = onShelf),
            Way("Drawing", R.drawable.ic_gesture) { onClose(); nav.go(Page.Sketch(chat)) },
            Way("List", R.drawable.ic_checklist) { part = "list" },
            Way("Game", R.drawable.ic_game) { part = "game" },
        )
        Say("Send something", Type.headline, Modifier.padding(horizontal = 20.dp).semantics { heading() })
        // Beads on three strings. A string answers when one of its beads is touched.
        val across = if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.45f) 3 else 4
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 8.dp)) {
            all.chunked(across).forEach { Beads(it, Modifier.padding(top = 14.dp)) }
        }
    }
}

internal class Way(val name: String, val icon: Int, val danger: Boolean = false, val go: () -> Unit)

/** Beads on one string. The string answers when a bead is touched. */
@Composable
internal fun Beads(row: List<Way>, modifier: Modifier = Modifier, bead: androidx.compose.ui.unit.Dp = 64.dp) {
    val pluck = rememberPluck()
    val scope = rememberCoroutineScope()
    val line = Ui.c.lineStrong; val bg = Ui.c.bg
    Row(modifier.fillMaxWidth().drawBehind { val y = bead.toPx() / 2; thread(Offset(0f, y), Offset(size.width, y), line, 2.dp.toPx(), pluck, 5.dp.toPx(), 2f) }.padding(horizontal = 8.dp)) {
        row.forEachIndexed { i, x ->
            val color = if (x.danger) Ui.c.danger else Ui.c.text
            Column(Modifier.weight(1f).clickable(quiet(), null, role = androidx.compose.ui.semantics.Role.Button) { scope.launch { pluck.go() }; x.go() }, Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
                Box(Modifier.offset { IntOffset(0, (5.dp.toPx() * pluck.at((i + 0.5f) / row.size, 2f)).roundToInt()) }.size(bead).clip(Shape.full).background(bg).border(1.5.dp, line, Shape.full), Alignment.Center) { Glyph(x.icon, size = if (bead > 60.dp) 26.dp else 24.dp, tint = color) }
                Say(x.name, Type.caption, color = color, align = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}

@Composable
private fun PollSheet(chat: String, onClose: () -> Unit) = Sheet(onClose) {
    val a = LocalActs.current
    var q by remember { mutableStateOf("") }
    val options = remember { mutableStateListOf("", "") }
    var many by remember { mutableStateOf(false) }
    val good = options.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    LazyColumn(Modifier.padding(horizontal = 20.dp).weight(1f, false).animateContentSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Say("Poll", Type.title) }
        item { Field(q, { q = it.take(200) }, "Question", single = false, lines = 3, keyboard = KeyboardOptions(KeyboardCapitalization.Sentences)) }
        items(options.size) { i -> Field(options[i], { options[i] = it.take(100); if (i == options.lastIndex && it.isNotEmpty() && options.size < 12) options += "" }, "", hint = "Choice ${i + 1}", keyboard = KeyboardOptions(KeyboardCapitalization.Sentences)) }
        item { Box(Modifier.clip(Shape.m)) { Toggle("Several choices", null, many) { many = it } } }
        item { Button("Send", enabled = q.isNotBlank() && good.size >= 2) { onClose(); a.run { chats.sendPoll(chat, app.relay.core.Poll(q.trim(), good, many)) } } }
    }
}

@Composable
fun NewListSheet(chat: String, onClose: () -> Unit) = Sheet(onClose) {
    val a = LocalActs.current
    val nav = LocalNav.current
    var t by remember { mutableStateOf("") }
    Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) {
        Say("New list", Type.title)
        Say("Everybody in this chat can add to it and tick things off.", Type.bodySmall, color = Ui.c.text2)
        Field(t, { t = it.take(120) }, "Name", hint = "Shopping", keyboard = KeyboardOptions(KeyboardCapitalization.Sentences))
        Button("Create", enabled = t.isNotBlank()) { onClose(); a.run { nav.go(Page.OneList(chats.createList(chat, t.trim()))) } }
    }
}
