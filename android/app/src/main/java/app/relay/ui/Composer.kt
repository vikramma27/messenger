package app.relay.ui

import android.Manifest
import android.net.Uri
import android.view.ContextThemeWrapper
import android.view.inputmethod.EditorInfo
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.content.MediaType
import androidx.compose.foundation.content.ReceiveContentListener
import androidx.compose.foundation.content.TransferableContent
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.content.hasMediaType
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.delete
import androidx.compose.foundation.text.input.insert
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.emoji2.emojipicker.EmojiPickerView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.Contact
import app.relay.core.Extra
import app.relay.core.FileKind
import app.relay.core.FileRow
import app.relay.core.LinkCard
import app.relay.core.Mention
import app.relay.core.Message
import app.relay.core.Quote
import app.relay.core.Rhythm
import app.relay.core.Writes
import app.relay.core.b64
import app.relay.core.json
import app.relay.games.Emblem
import app.relay.games.about
import app.relay.games.crowd
import app.relay.games.gameDye
import app.relay.games.gameKinds
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Where the field begins on the page: 9 dp after the plus as it is drawn, whose middle is 24 dp from the edge. */
private val FIELD_FROM = 41.dp
/** From the key to the edge of the page; its cloth is 2 dp farther in. */
private val KEY_END = 6.dp
private val FIELD = androidx.compose.foundation.shape.RoundedCornerShape(26.dp)

/** What is being written: the text, what it answers or changes, and who it names. */
@Stable
class Writing(start: String) {
    val text = TextFieldState(start)
    var reply by mutableStateOf<Message?>(null)
    /** A sent message that is being changed; set with [change], ended with [unchange]. */
    var edit by mutableStateOf<Message?>(null)
        private set
    val named = mutableStateListOf<Pair<String, String>>() // who, "@Name"
    val focus = FocusRequester()
    /** The pack of stickers somebody wants to see: the shelf opens there. */
    var pack by mutableStateOf<String?>(null)
    /** What was being written before a change began. It comes back when the change ends. */
    private var aside: Triple<String, List<Pair<String, String>>, Message?>? = null

    /** Puts [words] behind what stands in the field already; nothing written is lost. */
    fun insert(words: String) { val had = text.text.toString().trimEnd(); text.setTextAndPlaceCursorAtEnd(if (had.isEmpty()) words else "$had\n$words"); runCatching { focus.requestFocus() } }

    /** The chat's draft: what is in the field, or what waits aside while a message is changed. */
    val draft: String get() = aside?.first ?: text.text.toString()

    /**
     * Where each named person stands in [all]. [named] is in the order of the text, so two people with the same name are told
     * apart by place: the first "@Name" is the first of them. A name inside a longer one ("@Ann" in "@Anna") does not count.
     */
    fun mentions(all: String): List<Mention> {
        val from = HashMap<String, Int>()
        return named.mapNotNull { (who, tag) ->
            var i = all.indexOf(tag, from[tag] ?: 0)
            while (i >= 0 && i + tag.length < all.length && all[i + tag.length].isLetterOrDigit()) i = all.indexOf(tag, i + 1)
            if (i < 0) return@mapNotNull null
            from[tag] = i + tag.length
            Mention(who, i, i + tag.length)
        }
    }

    /** Names [who] as [tag] where [put] writes it at [at]; the others stay in the order of the text. */
    fun name(who: String, tag: String, at: Int, put: () -> Unit) {
        val now = text.text.toString()
        val sure = mentions(now)
        val before = sure.count { it.from < at }
        put()
        named.clear(); named += sure.map { it.who to now.substring(it.from, it.to) }
        named.add(before, who to tag)
    }

    /** The people the chat's draft names: kept with its words. */
    val draftNamed: List<Pair<String, String>> get() = aside?.second ?: named.toList()
    fun set(s: String) = text.setTextAndPlaceCursorAtEnd(s)

    /** Changes a sent message: its words and the people it names come into the field, the draft waits aside. */
    fun change(m: Message) {
        if (edit == null) aside = Triple(text.text.toString(), named.toList(), reply)
        edit = m; reply = null
        named.clear()
        val extra = runCatching { if (m.extra.isEmpty()) null else json.decodeFromString(Extra.serializer(), m.extra) }.getOrNull()
        extra?.mentions.orEmpty().forEach { x -> if (x.from >= 0 && x.from < x.to && x.to <= m.body.length) named += x.who to m.body.substring(x.from, x.to) }
        set(m.body)
    }

    /** Ends a change, saved or not: the draft comes back as it was. */
    fun unchange() {
        val a = aside
        aside = null; edit = null; named.clear()
        if (a == null) { text.clearText(); return }
        set(a.first); named += a.second; reply = a.third
    }

    fun done() { if (edit != null) unchange() else { text.clearText(); reply = null; named.clear() } }

    /** Kept by guid: the messages are read again when the page comes back, and one that went meanwhile is let go. */
    private var waiting: Triple<String, String, String>? = null // reply, edit, the reply aside

    /** After the lock, turning the phone or Android ending the app: what this answered or changed comes back. */
    suspend fun reread(find: suspend (String) -> Message?) {
        val (r, e, ar) = waiting ?: return
        waiting = null
        fun alive(m: Message?) = m?.takeIf { !it.deleted }
        if (e.isNotEmpty()) { val m = alive(find(e)); if (m != null) { edit = m; aside = aside?.copy(third = if (ar.isEmpty()) null else alive(find(ar))) } else if (aside != null) unchange() } // without a draft aside, the words stay as a new message
        else if (r.isNotEmpty()) reply = alive(find(r))
    }

    companion object {
        internal fun pairs(l: List<Pair<String, String>>) = l.joinToString("\u0002") { it.first + "\u0001" + it.second }
        internal fun pairs(s: String) = if (s.isEmpty()) emptyList() else s.split('\u0002').mapNotNull { x -> x.split('\u0001').takeIf { it.size == 2 }?.let { it[0] to it[1] } }

        val saver = androidx.compose.runtime.saveable.listSaver<Writing, String>(
            save = { w -> listOf(w.text.text.toString(), w.reply?.guid.orEmpty(), w.edit?.guid.orEmpty(), pairs(w.named.toList()), if (w.aside == null) "0" else "1", w.aside?.first.orEmpty(), pairs(w.aside?.second.orEmpty()), w.aside?.third?.guid.orEmpty()) },
            restore = { l ->
                Writing(l[0]).apply {
                    named += pairs(l[3])
                    if (l[4] == "1") aside = Triple(l[5], pairs(l[6]), null)
                    waiting = Triple(l[1], l[2], l[7]).takeIf { l[1].isNotEmpty() || l[2].isNotEmpty() }
                }
            },
        )
    }
}

/** Lets a keyboard know that nothing typed here may be remembered. Keyboards are asked, not forced. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun PrivateKeys(on: Boolean, content: @Composable () -> Unit) {
    val now by rememberUpdatedState(on) // the pages inside stay as they are when the setting is turned
    val asks = remember { androidx.compose.ui.platform.PlatformTextInputInterceptor { request, next ->
        next.startInputMethod(PlatformTextInputMethodRequest { attrs -> request.createInputConnection(attrs).also { if (now) attrs.imeOptions = attrs.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING } })
    } }
    InterceptPlatformTextInput(asks, content)
}

/** Pictures, stickers and GIFs that a keyboard or the clipboard hands over: all of them together, as pictures. The rest goes on as text. */
@OptIn(ExperimentalFoundationApi::class)
internal fun pictures(t: TransferableContent, take: Boolean, onPictures: (List<Uri>) -> Unit): TransferableContent? {
    if (!take || !t.hasMediaType(MediaType.Image)) return t
    val all = ArrayList<Uri>()
    val rest = t.consume { item -> item.uri?.also { all += it } != null }
    if (all.isNotEmpty()) onPictures(all.take(20))
    return rest
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Composer(chat: String, w: Writing, people: List<Contact>, name: (String) -> String, embedded: Boolean, onFiles: (List<Uri>, Boolean) -> Unit, onVoice: suspend (FileRow) -> Unit, onCamera: (() -> Unit)? = null, hint: String = "Message", onSent: () -> Unit) {
    val a = LocalActs.current
    val c = Ui.c
    val tap = haptics()
    val nav = LocalNav.current
    val s by a.engine.settings.collectAsStateWithLifecycle()
    var attach by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) } // open sheets come back after the lock
    var emoji by remember { mutableStateOf(false) }
    var later by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var shelf by remember { mutableStateOf(false) }
    var unsay by remember { mutableStateOf<Message?>(null) }
    val here = LocalContext.current
    val keys = LocalSoftwareKeyboardController.current
    val rec = rememberRecording(chat, onVoice)
    val stage = LocalTheatre.current
    // Never the words themselves: whoever reads them here is gone through anew with every letter, and with them all that stands around the field. Only what is
    // asked of them, which seldom changes; what needs the letters asks for them in a place of its own.
    val empty by remember(w) { derivedStateOf { w.text.text.isEmpty() } }
    val blank by remember(w) { derivedStateOf { w.text.text.isBlank() } }
    var closed by androidx.compose.runtime.saveable.rememberSaveable(chat) { mutableStateOf(emptySet<String>()) } // cards taken away by hand
    val looked = linkCard(w.text, s.linkPreviews && w.edit == null, closed)
    val card = looked?.first
    val files by rememberUpdatedState(onFiles)

    val was = remember(chat) { intArrayOf(w.text.text.length) }
    LaunchedEffect(chat) { snapshotFlow { w.text.text.toString() }.drop(1).collectLatest { t ->
        // Only the rhythm goes out (core Rhythm): an edit, and whether it took something away. All of it erased ends the thread.
        val back = t.length < was[0]; was[0] = t.length
        if (t.isNotEmpty()) a.chats.typed(chat, back) else a.chats.typing(chat, false)
        if (w.edit == null) { delay(DRAFT_AFTER); val n = Writing.pairs(w.draftNamed); a.run { chats.change(chat) { it.copy(draft = graph.going.with(chat, t)) }; chats.keepNames(chat, n) } }
    } }
    // Whoever leaves the app before that pause finds the last letters as well.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { if (w.edit == null) { val t = w.draft; val n = Writing.pairs(w.draftNamed); a.run { if (engine.tx { chat(chat) } != null) { chats.change(chat) { it.copy(draft = graph.going.with(chat, t)) }; chats.keepNames(chat, n) } } } }
    DisposableEffect(chat) { onDispose { val t = w.draft; val n = Writing.pairs(w.draftNamed); a.run { if (engine.tx { chat(chat) } != null) { chats.change(chat) { it.copy(draft = graph.going.with(chat, t)) }; chats.keepNames(chat, n) } }; a.chats.typing(chat, false) } }
    // Back while recording hands free: keep it as a draft, or throw it away. Nothing is thrown away without being asked.
    BackHandler(rec.active) { rec.leaving = true }
    LaunchedEffect(w.pack) { if (w.pack != null) { keys?.hide(); emoji = true; shelf = true } }
    BackHandler(emoji && !rec.active) { emoji = false } // Back closes the emoji first, as the keyboard does
    if (rec.active) KeepScreenOn() // hands free for minutes: the screen must not go dark and end it
    // What else is being made shows as its own gesture of the thread on the other side, said again every few seconds.
    val making = when { rec.active -> Writes.VOICE; attach -> Writes.PHOTO; emoji && shelf -> Writes.STICKER; else -> null }
    LaunchedEffect(making) { val k = making ?: return@LaunchedEffect; try { while (true) { a.chats.making(chat, k); delay(Rhythm.GAP + 100) } } finally { a.chats.typing(chat, false) } }

    fun send(at: Long? = null) {
        val t = w.text.text.toString().trim()
        if (t.isEmpty()) { w.edit?.let { unsay = it }; return } // every word of a change erased: offer to delete it instead
        val m = w.mentions(t)
        val edit = w.edit
        val reply = w.reply
        val shown = looked?.takeIf { t.contains(it.first.url) }
        if (edit == null) a.graph.going.put(chat, t)
        if (edit == null && at == null) stage?.thrown(t)
        w.done()
        tap.play(Tap.SEND)
        a.chats.typing(chat, false)
        a.run { val turn = graph.turns.getOrPut(chat) { Mutex() }
            if (edit == null && (shown?.second != null || turn.isLocked)) chats.change(chat) { it.copy(draft = graph.going.with(chat, w.draft)) } // it may take seconds: kept until they are a message
            turn.withLock {
            val link = shown?.let { (k, picture) -> WebCard.finish(k, picture, engine.media) } // its picture is fetched only now
            /** They are a message now. What is kept may be older than the last letters: then what stands in the field counts. */
            suspend fun gone() { graph.going.drop(chat, t); chats.change(chat) { it.copy(draft = if (it.draft.startsWith(t)) OnTheWay.less(it.draft, t) else graph.going.with(chat, w.draft)) } }
            try { if (edit != null) chats.edit(edit, t, m) else if (at != null) { chats.schedule(chat, due(at), t, reply = reply, mentions = m, link = link); gone(); say("It goes out ${dayAndTimeIn(here, at)}.") } else { chats.send(chat, t, reply = reply, mentions = m, link = link); gone() } }
            catch (x: Exception) { if (edit == null && at == null) stage?.caught(); graph.going.drop(chat, t); if (edit != null && x.message != "gone") { w.change(edit); w.set(t) } else if (w.text.text.isBlank()) w.set(t) else w.set(w.text.text.toString().trimEnd() + " " + t); throw x } // nothing typed is ever lost, also when the message went meanwhile
        } }
        if (at != null) { if (s.sounds) Sounds.later(here) } else if (edit == null) onSent()
    }

    // One and the same as long as the field stands: a new one with each letter would be a new field for the keyboard.
    val sent by rememberUpdatedState(onSent)
    val brought = remember(chat, w, embedded) { object : ReceiveContentListener { override fun onReceive(transferableContent: TransferableContent) = pictures(transferableContent, w.edit == null) { all ->
        // One small sticker from the keyboard goes out at once, as it does everywhere; anything else gets its last look.
        val one = all.singleOrNull(); if (one == null || embedded) files(all, false) else a.run {
            val x = BringIn.fromKeys(here, one) ?: return@run files(all, false)
            val r = w.reply; w.reply = null
            try { chats.send(chat, "", listOf(engine.media.prepare(app.relay.core.FileKind.STICKER, x.mime, width = x.width, height = x.height) { it.write(x.bytes) }), r) } catch (e: Exception) { if (w.reply == null) w.reply = r; throw e }
            sent()
        }
    } } }
    val tall by remember(w) { derivedStateOf { w.text.text.any { it in '\u0B80'..'\u0BFF' } } } // Tamil letters need a taller line, see forText
    Column(Modifier.fillMaxWidth().background(Ui.dye.ground)) {
        val asked by remember(w) { derivedStateOf { mentionAt(w.text.text, w.text.selection) } }
        val at = asked
        if (at != null && people.isNotEmpty()) {
            val fit = people.filter { it.shown.contains(at.second, true) || it.handle.startsWith(at.second, true) }.take(20)
            val all = people.size > 1 && "everybody".startsWith(at.second, true) // a group: name all members at once
            if (fit.isNotEmpty() || all) LazyColumn(Modifier.fillMaxWidth().heightIn(max = 200.dp).background(c.surface)) {
                if (all) item("*") { Item("Everybody", "Reaches all members, also those who muted the group") { w.name(app.relay.core.Everyone.WHO, "@everybody", at.first) { w.text.edit { delete(at.first, w.text.selection.end); insert(at.first, "@everybody ") } } } }
                items(fit, { it.id }) { p -> Item(p.shown, "@${p.handle}", end = { Avatar(p.id, p.shown, p.avatar, 32.dp) }) { val tag = "@" + p.shown; w.name(p.id, tag, at.first) { w.text.edit { delete(at.first, w.text.selection.end); insert(at.first, "$tag ") } } } }
            }
        }
        val about = w.edit ?: w.reply
        // What it is, and its small picture, as in the quote that is sent; never the picture of what may be seen once. Without words nothing is said until that is known.
        val file by produceState<Pair<String, FileRow?>?>(null, about?.guid) { value = about?.let { m -> m.guid to a.engine.tx { files(m.guid).firstOrNull() } } }
        val f = file?.takeIf { it.first == about?.guid }
        val quote = about?.takeIf { f != null || it.body.isNotBlank() }?.let { Quote(it.guid, it.sender, it.body, f?.second?.kind ?: -1, f?.second?.takeIf { x -> !x.once && (x.kind == FileKind.IMAGE || x.kind == FileKind.VIDEO) }?.thumb?.b64().orEmpty()) }
        if (quote != null) Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 6.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            Glyph(if (w.edit != null) R.drawable.ic_edit else R.drawable.ic_reply, Modifier.padding(horizontal = 6.dp), 20.dp, c.text2, if (w.edit != null) "Editing" else "Replying to")
            QuoteBlock(quote, false, name, Modifier.weight(1f))
            IconBtn(R.drawable.ic_close, "Cancel") { if (w.edit != null) w.unchange() else w.reply = null }
        }
        if (card != null) Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp, top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Say("${card.title} · ${Uri.parse(card.url).host}", Type.caption, Modifier.weight(1f), c.text2, 1)
            IconBtn(R.drawable.ic_close, "Send without the preview", Modifier.size(32.dp), size = 18.dp) { closed = closed + card.url }
        }
        // Never more than one row above the field: whatever else stands there comes first.
        if (s.stickerHints && !embedded && !emoji && !rec.active && rec.step != Recording.Step.DRAFT && about == null && card == null && (at == null || people.isEmpty()))
            StickerHints(w.text) { p -> val was = w.text.text.toString(); w.done(); a.run { try { sendPatch(chat, p, null) } catch (x: Exception) { if (w.text.text.isBlank()) w.set(was); throw x } }; onSent() }
        when {
            rec.step == Recording.Step.DRAFT && w.edit == null -> DraftBar(rec) // while a message is changed, the voice draft waits
            rec.locked -> RecordingBar(rec)
            else -> Row(Modifier.fillMaxWidth().padding(end = KEY_END, top = 6.dp, bottom = 10.dp), verticalAlignment = Alignment.Bottom) {
                // The plus is touched on 48 dp; the last of them lie under the empty beginning of the field, so that no gap stands between the two.
                if (!rec.active && !embedded && w.edit == null) IconBtn(R.drawable.ic_add, "Attach", Modifier.padding(vertical = 2.dp).layout { m, k -> val p = m.measure(k); layout(FIELD_FROM.roundToPx(), p.height) { p.placeRelative(0, 0) } }, c.text, size = 26.dp) { keys?.hide(); attach = true }
                else Box(Modifier.size(8.dp))
                if (rec.active) RecordingHint(rec, Modifier.weight(1f))
                else Row(Modifier.weight(1f).heightIn(min = 52.dp).onPlaced { stage?.field = it }.clip(FIELD).background(c.surface).border(1.dp, c.line, FIELD), verticalAlignment = Alignment.Bottom) {
                    Box(Modifier.size(17.dp))
                    PrivateKeys(s.privateKeyboard) {
                        BasicTextField(
                            w.text, Modifier.weight(1f).padding(vertical = 14.dp).focusRequester(w.focus).dressKeys(w.text).semantics { contentDescription = "Message" }
                                .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial); emoji = false } } // a tap in the field brings the keyboard, not both
                                .contentReceiver(brought),
                            textStyle = Type.body.forText(if (tall) TALL else "").written().copy(color = c.text), cursorBrush = SolidColor(Ui.dye.solid), lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 6),
                            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = if (s.enterSends) ImeAction.Send else ImeAction.Default), onKeyboardAction = if (s.enterSends) { { send() } } else null, outputTransformation = rememberDressing(),
                            decorator = { inner -> Box { if (empty) Whole(hint, Type.body, color = c.text2, least = 0.5f); inner() } },
                        )
                    }
                    val two = !embedded && (blank || w.edit == null) // the camera, or the clock in the very same place
                    FieldSign(if (emoji) R.drawable.ic_keyboard else R.drawable.ic_mood, if (emoji) "Keyboard" else "Emoji", 22.dp, if (two) 14.dp else 20.dp) { if (emoji) { emoji = false; w.focus.requestFocus(); keys?.show() } else { keys?.hide(); emoji = true } }
                    if (two && blank) FieldSign(R.drawable.ic_photo_camera, "Camera", 16.dp, 20.dp) { onCamera?.invoke() ?: nav.go(Page.Camera(chat)) }
                    else if (two) FieldSign(R.drawable.ic_schedule, "Send later", 16.dp, 20.dp) { keys?.hide(); later = true }
                }
                Box(Modifier.size(7.dp)) // with the 2 dp between the key and its cloth the same 9 dp as beside the plus
                val writes = !blank || w.edit != null
                MainButton(w.text, writes, w.edit != null, rec, if (w.edit == null && !embedded) { { keys?.hide(); later = true } } else null) { send() }
            }
        }
        if (!rec.active && (rec.step != Recording.Step.DRAFT || w.edit != null)) FormBar(w.text)
        if (emoji) {
            if (!embedded) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp)) { Chip("Emoji", !shelf) { shelf = false }; Chip("Stickers", shelf) { shelf = true } }
            if (shelf && !embedded) StickerShelf(chat, { w.reply.also { w.reply = null } }, Modifier.fillMaxWidth().height(shelfHigh()), w.pack, { w.pack = null }, onSent) else EmojiPad(Modifier.fillMaxWidth().height(280.dp)) { e -> w.text.edit { insert(selection.end, e) } }
        }
    }
    if (later) TimeSheet("Send later", WAITS_HERE, "Send", { later = false }) { send(it) }
    unsay?.let { m -> Ask("Delete this message?", "No words are left in it. It can be deleted for everybody instead.", "Delete", onNo = { unsay = null }) { unsay = null; w.done(); a.run { chats.delete(listOf(m), true) } } }
    if (attach) AttachSheet(chat, { attach = false }, { attach = false; emoji = true; shelf = true }, onFiles, onCamera)
    if (rec.leaving) KeepAsk({ rec.leaving = false; rec.review(); nav.back() }, { rec.leaving = false; rec.cancel(); nav.back() }) { rec.leaving = false }
    rec.Permission()
}

/**
 * A sign at the end of the field. Two of them stand 10 dp apart as they are drawn, and the last one 10 dp from the edge, but each is touched on a place of
 * its own that is 36 dp wide or more and as high as the field: [before] and [after] are its shares on both sides of the middle of the sign.
 */
@Composable
private fun FieldSign(@DrawableRes icon: Int, label: String, before: Dp, after: Dp, onClick: () -> Unit) {
    val touch = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Box(Modifier.size(before + after, 52.dp).clickable(touch, null, onClickLabel = label, role = Role.Button, onClick = onClick)) {
        Box(Modifier.align(Alignment.CenterStart).offset(before - 20.dp).wrapContentWidth(Alignment.Start, unbounded = true).size(40.dp).indication(touch, androidx.compose.material3.ripple(false, 20.dp)), Alignment.Center) { Glyph(icon, tint = Ui.c.text2, label = label) }
    }
}

/** So long the hand rests until the draft is written down; leaving the chat or the app does it at once. */
private const val DRAFT_AFTER = 1_500L
private const val TALL = "\u0B85"

/** The "@nam" just before the cursor, if there is one: where it starts and what was typed of the name. */
private fun mentionAt(t: CharSequence, sel: TextRange): Pair<Int, String>? {
    if (!sel.collapsed || sel.end > t.length) return null
    val i = t.lastIndexOf('@', (sel.end - 1).coerceAtLeast(0))
    if (i < 0 || i >= sel.end || i > 0 && !t[i - 1].isWhitespace()) return null
    val q = t.substring(i + 1, sel.end)
    return if (q.length > 24 || '\n' in q) null else i to q
}

/** A page's title, asked for by this phone only when the person allowed it. */
@Composable
private fun linkCard(text: TextFieldState, on: Boolean, closed: Set<String>): Pair<LinkCard, String?>? {
    val url by remember(text, on, closed) { derivedStateOf { if (on && text.text.contains("://")) links(text.text.toString()).firstOrNull()?.value?.takeIf { it.startsWith("https://", true) && it !in closed } else null } }
    return produceState<Pair<LinkCard, String?>?>(null, url) { value = null; val u = url; if (u != null) { delay(600); value = WebCard.stand?.let { it(u)?.to(u.takeIf { WebCard.pictures != null }) } ?: WebCard.look(u) } }.value
}

// ---- the round button: send, or talk

private val LOCK_AT = 67.dp // how far up the finger slides to record hands free
private val CANCEL_AT = 80.dp // how far to the left the recording is thrown away at once; from half of it on, letting go does it, and the line says so

@Composable
private fun MainButton(text: TextFieldState, writes: Boolean, edits: Boolean, rec: Recording, onLater: (() -> Unit)?, onSend: () -> Unit) {
    val c = Ui.c
    // Pulled down, the button hangs on the thread of what is still to come: let go, and choose the time.
    val pull = remember { androidx.compose.animation.core.Animatable(0f) }
    val scope = rememberCoroutineScope()
    val tap = haptics()
    val still = Ui.still
    val density = androidx.compose.ui.platform.LocalDensity.current
    val far = with(density) { 24.dp.toPx() }
    val lockAt = with(density) { LOCK_AT.toPx() }
    val holding = rec.step == Recording.Step.HOLDING
    val grow = if (rec.active) 20.dp * rec.level else 0.dp
    // Held, the button swells a little, as a bead picked up from the cloth.
    val big by androidx.compose.animation.core.animateFloatAsState(if (holding) 1.16f else 1f, Motion.tie(still), label = "hold")
    val ground = Ui.dye.ground
    val stage = LocalTheatre.current
    // While there is something to send, the needle lies on the cloth in place of the microphone, see ui/SendSign.kt.
    val sends = writes && !edits
    val yarn = sendYarn; val dye = Ui.dye.solid
    val touch = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val needle = rememberNeedle(sends, touch.collectIsPressedAsState()) { if (sends) text.text else "" }
    LaunchedEffect(rec.active) { if (rec.active) needle.stop() }
    LaunchedEffect(needle) { snapshotFlow { pull.value / far }.drop(1).collect { p -> needle.hand = p.coerceIn(0f, 1f); needle.clock = gentle(p * 2f) } }
    val later: (() -> Unit)? = onLater?.let { open -> { tap.play(Tap.LONG); if (still || !sends) open() else scope.launch { needle.goesRound(open) } } }
    Box(Modifier.size(SEND_TOUCH, 52.dp).onPlaced { stage?.button = it }.then(if (writes) Modifier.combinedClickable(touch, androidx.compose.material3.ripple(false, SEND_CLOTH / 2), onClickLabel = if (edits) "Save" else "Send", onLongClickLabel = if (onLater != null) "Send later" else null, onLongClick = later, onClick = { onSend(); if (!still && !edits) needle.shoot(scope) }).then(if (onLater == null) Modifier else Modifier.draggable(androidx.compose.foundation.gestures.rememberDraggableState { d -> val was = pull.value; val next = (was + d).coerceIn(0f, far * 1.2f); if (was < far && next >= far) tap.play(Tap.THRESHOLD); scope.launch { pull.snapTo(next) } }, androidx.compose.foundation.gestures.Orientation.Vertical, onDragStopped = { if (pull.value >= far) onLater(); pull.animateTo(0f, Motion.tie()) }))
        else Modifier.recordOnHold(rec, androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl) { tap.play(Tap.THRESHOLD) }).semantics {
        if (writes) contentDescription = if (edits) "Save" else "Send"
        else { contentDescription = "Record a voice message"; onClick("Record hands free") { rec.start(lock = true); true } }
    }, Alignment.Center) {
        if (holding) {
            // The way to hands free: a loose thread up to an open knot. The finger pulls it up; at the top the knot closes.
            val up = (-rec.slide.y / lockAt).coerceIn(0f, 1f)
            Canvas(Modifier.size(52.dp).clearAndSetSemantics { }) {
                val x = center.x; val base = -6.dp.toPx(); val top = -(LOCK_AT + 8.dp).toPx()
                // A lane of its own: the last message lies behind it, and the line must not run through its time.
                drawRoundRect(c.surface, Offset(x - 17.dp.toPx(), top - 14.dp.toPx()), androidx.compose.ui.geometry.Size(34.dp.toPx(), 24.dp.toPx() - top), androidx.compose.ui.geometry.CornerRadius(17.dp.toPx()))
                drawLine(c.lineStrong, Offset(x, base), Offset(x, top), 2.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round, future())
                if (up > 0f) drawLine(c.ink, Offset(x, base), Offset(x, base + (top - base) * up), 2.6.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round)
                knot(Offset(x, top), c.ink, ground, 7.dp.toPx() * (1f + 0.25f * up), open = true)
            }
            // Above the knot, on ground of its own: the chat lies behind it. It grows upward with the size of the text.
            Box(Modifier.offset { IntOffset(0, -(LOCK_AT + 75.dp).roundToPx()) }.size(52.dp).wrapContentSize(Alignment.BottomCenter, unbounded = true).clip(Shape.full).background(c.surface).padding(horizontal = 9.dp, vertical = 3.dp).clearAndSetSemantics { testTag = "lock" }) {
                Say("Lock", Type.caption, color = c.text2, lines = 1)
            }
        }
        if (rec.active) Canvas(Modifier.size(SEND_CLOTH)) { drawCircle(c.ink, size.minDimension / 2 + (grow + 6.dp).toPx(), alpha = 0.35f, style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx())); drawCircle(c.ink, size.minDimension / 2 + (grow / 2).toPx(), alpha = 0.3f) }
        if (pull.value > 0f) Canvas(Modifier.size(52.dp)) { drawLine(c.ink, center, Offset(center.x, center.y + pull.value), 2.4.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round, future()) }
        Box(Modifier.offset { IntOffset(0, pull.value.roundToInt()) }.graphicsLayer { scaleX = big * (1f - 0.07f * needle.pressNow); scaleY = scaleX }.size(SEND_CLOTH).drawBehind {
            needleKey(needle, c.ink, c.onInk, yarn, c.ink, dye, needle.seen(sends))
        }, Alignment.Center) {
            AnimatedContent(writes to edits, transitionSpec = { fadeIn(Motion.fast()) togetherWith fadeOut(Motion.fast()) }, label = "send") { (w, e) -> if (w && !e) Box(Modifier.size(24.dp)) else Glyph(if (!w) R.drawable.ic_mic else R.drawable.ic_check, Modifier.graphicsLayer { alpha = 1f - needle.seen(sends) }, size = 22.dp, tint = c.onInk) }
        }
    }
}

/**
 * A voice message from the first sound to sending: held (let go sends it), locked (hands free, with pause), or a draft to hear first.
 * A draft is kept sealed on this phone, so it waits in the chat when the person leaves it or the app.
 */
@Stable
class Recording(private val chat: String, private val acts: Acts, private val c: android.content.Context, private val tap: Haptics, private val scope: kotlinx.coroutines.CoroutineScope, private val onDone: suspend (FileRow) -> Unit) {
    enum class Step { IDLE, HOLDING, LOCKED, DRAFT }

    private var r: Mic? = null
    var step by mutableStateOf(Step.IDLE)
        private set
    val active get() = step == Step.HOLDING || step == Step.LOCKED
    val locked get() = step == Step.LOCKED
    var paused by mutableStateOf(false)
        private set
    var level by mutableFloatStateOf(0f)
        private set
    var millis by mutableLongStateOf(0)
        private set
    var slide by mutableStateOf(Offset.Zero)
    /** The last moments, 20 a second, and how many there were in all. */
    val loud = mutableStateListOf<Float>()
    var count by mutableIntStateOf(0)
        private set
    var asking by mutableStateOf(false)
    var draft by mutableStateOf<VoiceDraft?>(null)
        private set
    var leaving by mutableStateOf(false)

    fun allowed() = Access(c).has(Manifest.permission.RECORD_AUDIO)

    // A call or another app that takes the sound ends the recording: what was said waits as a draft.
    private val audio = c.getSystemService(android.media.AudioManager::class.java)
    private val hold = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
        .setOnAudioFocusChangeListener { if (it < 0 && active) acts.say("The recording stopped for another sound, such as a call. " + if (review()) "It waits here as a draft." else if (why == LOST) "Nothing of it could be kept." else "It was too short to keep.") }.build()
    private fun letGo() { runCatching { audio?.abandonAudioFocusRequest(hold) } }

    /** [lock]: hands free from the start, as after a tap. */
    fun start(lock: Boolean = false): Boolean {
        if (step != Step.IDLE) return false
        if (!allowed()) { asking = true; return false }
        if (acts.graph.calls.busy.value) { acts.say("End the call first. Then you can record."); return false }
        acts.graph.voice.pause()
        val x = Rig.mic(c)
        try { x.start() } catch (_: Exception) { x.cancel(); acts.say("The microphone is in use by another app."); return false }
        r = x
        quiets = acts.engine.settings.value.lessNoise && Rig.quiet(c); if (quiets) x.calm(true)
        runCatching { audio?.requestAudioFocus(hold) }
        paused = false; loud.clear(); count = 0; slide = Offset.Zero; millis = 0
        step = if (lock) Step.LOCKED else Step.HOLDING
        tap.play(if (lock) Tap.LOCK else Tap.START)
        scope.launch {
            while (r === x) {
                level = level * 0.5f + x.level() * 0.5f; millis = x.millis
                if (!paused) { loud += level; if (loud.size > 48) loud.removeAt(0); count++ }
                if (quiets && x.uncalm) { quiets = false; acts.say("This phone's filter against noise did not start. Your voice is recorded as it is.") }
                if (x.millis > LONGEST) { review(); acts.say("A voice message can be 15 minutes long. Listen to it and send it.") }
                delay(50)
            }
        }
        return true
    }

    /** Its filter was asked for. */
    private var quiets = false
    fun calm(on: Boolean) { quiets = on; r?.calm(on) }

    fun lock() { if (step == Step.HOLDING) { step = Step.LOCKED; slide = Offset.Zero; tap.play(Tap.LOCK) } }
    fun hold() { val x = r ?: return; if (paused) x.resume() else x.pause(); paused = !paused }

    /** Throws away what is being recorded, or the draft: also one still being sealed, which goes once it is. */
    fun cancel() {
        r?.cancel(); r = null
        val was = step == Step.DRAFT || draft != null
        draft?.let { d -> acts.graph.voice.stop(d.file) }
        val s = saving
        if (was || s != null) acts.graph.scope.launch { s?.join(); acts.graph.voice.drafts.drop(chat) }
        saving = null
        clear()
    }

    /** Slid away while held: it is felt and said that nothing was sent. */
    fun throwAway() { if (step != Step.HOLDING) return; cancel(); tap.play(Tap.THRESHOLD); acts.say("Not sent. The recording is deleted.") }

    /** The chat was emptied or deleted: its voice draft is gone. */
    internal fun gone() { if (step == Step.DRAFT && saving?.isActive != true) { draft?.let { acts.graph.voice.stop(it.file) }; clear() } }

    private var saving: kotlinx.coroutines.Job? = null

    /** Sends what is being recorded at once. */
    fun finish() {
        val x = r ?: return
        r = null
        val long = x.millis >= Recorder.SHORTEST
        val done = x.finish()
        clear()
        if (done == null) return acts.say(if (long) LOST else SHORT)
        val g = acts.graph
        acts.run {
            // Sealed as a draft first: if it cannot go (left the group, no longer connected), it waits in the chat instead of being lost.
            val d = withContext(Dispatchers.IO) { val (f, ms, wave) = done; VoiceDraft(chat, ms, wave, Recorder.MIME, f.readBytes()).also { f.delete() } }
            try { onDone(engine.media.prepare(FileKind.VOICE, d.mime, millis = d.millis, wave = d.wave) { it.write(d.bytes) }) }
            catch (x: Exception) { if (x !is kotlinx.coroutines.CancellationException) { if (step == Step.IDLE) { draft = d; step = Step.DRAFT }; runCatching { g.voice.drafts.put(d) } }; throw x }
        }
    }

    /** Why the last [review] kept nothing. */
    private var why = SHORT

    /** Stops and keeps what was said as a draft, to hear before it goes. False when nothing could be kept, see [why]. */
    fun review(): Boolean {
        val x = r ?: return false
        r = null
        why = if (x.millis >= Recorder.SHORTEST) LOST else SHORT
        val done = x.finish()
        letGo()
        level = 0f; slide = Offset.Zero; paused = false
        if (done == null) { clear(); return false }
        step = Step.DRAFT
        val g = acts.graph
        saving = g.scope.launch {
            val d = withContext(Dispatchers.IO) { val (f, ms, wave) = done; VoiceDraft(chat, ms, wave, Recorder.MIME, f.readBytes()).also { f.delete() } }
            if (step != Step.DRAFT) return@launch // thrown away meanwhile
            if (draft == null) draft = d
            try { g.voice.drafts.put(d) } // outlives this page
            catch (_: java.io.IOException) { acts.say("This phone is full, so the draft cannot be kept. Send it now, or free up space first.") }
        }
        return true
    }

    /** The draft goes out as a voice message. */
    fun sendDraft() {
        val d = draft ?: return
        acts.graph.voice.stop(d.file)
        clear()
        tap.play(Tap.SEND)
        acts.run {
            try { onDone(engine.media.prepare(FileKind.VOICE, d.mime, millis = d.millis, wave = d.wave) { it.write(d.bytes) }) }
            catch (x: Exception) { if (step == Step.IDLE) { draft = d; step = Step.DRAFT }; throw x }
            graph.scope.launch { graph.voice.drafts.drop(chat) }
        }
    }

    /** "Stop and listen". */
    fun listen() { if (active && !review()) acts.say(why) }

    /** The person leaves the chat or the app: what is being said waits as a draft. */
    fun keep() { if (active) review() }

    /** A draft left here before comes back. */
    suspend fun restore() {
        if (step != Step.IDLE) return
        val d = acts.graph.voice.drafts.get(chat) ?: return
        if (step == Step.IDLE) { draft = d; step = Step.DRAFT }
    }

    private fun clear() { letGo(); step = Step.IDLE; draft = null; paused = false; level = 0f; millis = 0; slide = Offset.Zero }

    @Composable
    fun Permission() {
        if (!asking) return
        val access = Access(LocalContext.current)
        var refused by remember { mutableStateOf(false) }
        val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) asking = false else refused = true }
        Ask("Use the microphone?", if (refused) "Android is not allowing it at the moment. You can change that in the app's settings." else "To record voice messages. Nothing is recorded until you touch the button.", if (refused) "Open settings" else "Continue", danger = false, no = "Not now", onNo = { asking = false }) {
            if (refused) { asking = false; access.openDetails() } else ask.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    companion object {
        const val LONGEST = 15 * 60_000L; const val TAP = 300L
        private const val SHORT = "That was too short. Hold to record and let go to send, or tap to record hands free."
        private const val LOST = "The recording could not be kept. This phone may be full, or another app took the microphone."
    }
}

@Composable
private fun rememberRecording(chat: String, onDone: suspend (FileRow) -> Unit): Recording {
    val a = LocalActs.current
    val c = LocalContext.current
    val tap = haptics()
    val scope = rememberCoroutineScope()
    val latest = rememberUpdatedState(onDone)
    val r = remember(chat) { Recording(chat, a, c, tap, scope) { latest.value(it) } }
    LaunchedEffect(r) {
        r.restore()
        var had = false
        a.graph.voice.drafts.chats.collect { all -> if (chat in all) had = true else if (had) { had = false; r.gone() } }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { r.keep() }
    DisposableEffect(r) { onDispose { r.keep() } }
    return r
}

/**
 * Hold to talk, let go to send; slide up for hands free, left to throw away. A short tap records hands free at once.
 * What the line says is what happens: from half the way to the left on it says "Let go to cancel", and then nothing is sent.
 * A finger that Android takes away (its own Back begins at the same edge) never sends: what was said waits as a draft.
 */
private fun Modifier.recordOnHold(r: Recording, rtl: Boolean, onEdge: () -> Unit) = systemGestureExclusion().pointerInput(r, rtl) {
    val cancelAt = CANCEL_AT.toPx()
    val lockAt = LOCK_AT.toPx()
    awaitEachGesture {
        val down = awaitFirstDown()
        if (r.step != Recording.Step.IDLE || !r.start()) return@awaitEachGesture
        var moved = Offset.Zero
        var up = 0L
        while (up == 0L) {
            val e = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
            if (!e.pressed && !e.changedToUp()) break // taken away
            val was = r.slide
            moved += e.positionChange().let { if (rtl) Offset(-it.x, it.y) else it } // toward the start of the line, also right to left
            e.consume()
            if (r.step != Recording.Step.HOLDING) return@awaitEachGesture // a call came, or the page was left
            r.slide = moved
            // A thumb moves in a bow: what counts is where it goes most.
            if (moved.x < -cancelAt && -moved.x >= -moved.y) { r.throwAway(); return@awaitEachGesture }
            if (moved.y < -lockAt && -moved.y > -moved.x) { r.lock(); return@awaitEachGesture }
            if (goes(was, cancelAt) != goes(moved, cancelAt)) onEdge()
            if (!e.pressed) up = e.uptimeMillis
        }
        if (r.step != Recording.Step.HOLDING) return@awaitEachGesture
        r.slide = Offset.Zero
        when {
            up == 0L -> r.listen()
            goes(moved, cancelAt) -> r.throwAway()
            up - down.uptimeMillis < Recording.TAP && moved.getDistance() < viewConfiguration.touchSlop -> r.lock()
            else -> r.finish()
        }
    }
}

/** Whether letting go here throws the recording away. */
private fun goes(slide: Offset, cancelAt: Float) = slide.x < -cancelAt / 2 && -slide.x >= -slide.y

/** While held: how long, what the microphone hears, and the way to throw it away. Each has its own place, at any size of the letters. */
@Composable
private fun RecordingHint(r: Recording, modifier: Modifier) = BoxWithConstraints(modifier.heightIn(min = 52.dp).padding(horizontal = 8.dp), Alignment.CenterStart) {
    val c = Ui.c
    val density = androidx.compose.ui.platform.LocalDensity.current
    val far = with(density) { CANCEL_AT.toPx() }
    val off = (-r.slide.x / far).coerceIn(0f, 1f)
    val going = goes(r.slide, far)
    val time = Type.meta.copy(fontSize = Type.bodySmall.fontSize)
    val measure = androidx.compose.ui.text.rememberTextMeasurer()
    // The yarn takes what the time and the words leave free; where that is too little, it stays away.
    val words = remember(density, maxWidth) { with(density) { (measure.measure("00:00", time).size.width + maxOf(measure.measure(TO_CANCEL, Type.bodySmall).size.width, measure.measure(LET_GO, Type.bodySmall).size.width)).toDp() } + 26.dp }
    val yarn = (maxWidth - words).coerceAtMost(106.dp)
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        if (going) Box(Modifier.size(26.dp), Alignment.Center) { Glyph(R.drawable.ic_delete, size = 20.dp, tint = c.danger) }
        val rest = if (going) yarn - 36.dp else yarn
        if (rest >= 30.dp) Spinning(r.loud, r.count, r.level, r.millis, false, off, c.ink, c.surface, c.danger, Modifier.width(rest).height(30.dp))
        else if (rest > 10.dp) Box(Modifier.width(rest - 10.dp)) // the time does not jump
        Text(length(r.millis), Modifier.semantics { testTag = "recorded" }, color = c.text, style = time, maxLines = 1, softWrap = false)
        // It leans the way of the finger, but never leaves its own place.
        Say(if (going) LET_GO else TO_CANCEL, Type.bodySmall, Modifier.weight(1f).offset { IntOffset(if (going) 0 else (-8.dp.toPx() * off).roundToInt(), 0) }.semantics { testTag = "cancel" }, if (going) c.danger else c.text2, 2)
    }
}

private const val TO_CANCEL = "‹ Slide to cancel"
private const val LET_GO = "Let go to cancel"

/** Hands free: throw away, pause, stop to listen first, or send. */
@Composable
private fun RecordingBar(r: Recording) = Column(Modifier.fillMaxWidth().arrive()) { LessNoise(r::calm); RecordingLine(r) }

@Composable
private fun RecordingLine(r: Recording) = Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = KEY_END, top = 6.dp, bottom = 10.dp).heightIn(min = 52.dp), Arrangement.spacedBy(2.dp), Alignment.CenterVertically) {
    val c = Ui.c
    IconBtn(R.drawable.ic_delete, "Delete the recording", tint = c.danger) { r.cancel() }
    Text(length(r.millis), color = if (r.paused) c.text2 else c.text, style = Type.meta.copy(fontSize = Type.bodySmall.fontSize))
    Spinning(r.loud, r.count, r.level, r.millis, r.paused, 0f, if (r.paused) c.text3 else c.ink, c.bg, c.danger, Modifier.weight(1f).height(36.dp).padding(horizontal = 6.dp))
    IconBtn(if (r.paused) R.drawable.ic_mic else R.drawable.ic_pause, if (r.paused) "Go on recording" else "Pause") { r.hold() }
    IconBtn(R.drawable.ic_stop, "Stop and listen") { r.listen() }
    SendKey("Send") { r.finish() }
}

/** A voice draft: hear it, move along it, throw it away or send it. */
@Composable
private fun DraftBar(r: Recording) {
    val a = LocalActs.current
    val c = Ui.c
    val d = r.draft
    val now by a.graph.voice.now.collectAsStateWithLifecycle()
    val marks by a.graph.voice.marks.collectAsStateWithLifecycle()
    val f = d?.file
    val on = now?.takeIf { f != null && it.file.id == f.id }
    val at = on?.at ?: f?.let { marks[it.id] }
    val playing = on?.playing == true
    Row(Modifier.fillMaxWidth().arrive().padding(start = 4.dp, end = KEY_END, top = 6.dp, bottom = 10.dp).heightIn(min = 52.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        IconBtn(R.drawable.ic_delete, "Throw away the voice draft", tint = c.danger) { r.cancel() }
        Bobbin(1f - (if (d != null && d.millis > 0) (at ?: 0L).toFloat() / d.millis else 0f), playing, on?.speed ?: 1f, Ui.dye.solid, Ui.dye.onSolid, Modifier.size(44.dp).clip(Shape.full).clickable(enabled = d != null, onClickLabel = if (playing) "Pause" else "Listen") { d?.let { a.graph.voice.play(it) } }) {
            Glyph(if (playing) R.drawable.ic_pause else R.drawable.ic_play_arrow, tint = Ui.dye.onSolid, label = if (playing) "Pause" else "Listen")
        }
        YarnLine(d?.wave.orEmpty(), d?.millis ?: 0L, at, playing, on?.speed ?: 1f, c.text, c.bg, Modifier.weight(1f).padding(start = 7.dp, end = 6.dp)) { s -> f?.let { a.graph.voice.seek(it, s) } }
        Text(if (at != null && at > 0) length(at) else length(d?.millis ?: 0L), color = c.text2, style = Type.meta)
        SendKey("Send the voice message", enabled = d != null, action = "Send") { r.sendDraft() }
    }
}

/** Rises into its place when it first appears; at once when the person wants no movement. */
@Composable
private fun Modifier.arrive(): Modifier {
    val still = Ui.still
    val t = remember { androidx.compose.animation.core.Animatable(if (still) 1f else 0f) }
    LaunchedEffect(Unit) { t.animateTo(1f, Motion.soft(still)) }
    return graphicsLayer { alpha = t.value.coerceIn(0f, 1f); translationY = (1f - t.value) * 12.dp.toPx() }
}

@Composable
private fun KeepAsk(onKeep: () -> Unit, onThrow: () -> Unit, onStay: () -> Unit) = Hanging("Keep the recording?", false, onStay, onKeep, { Say("It waits in this chat as a voice draft. You can listen to it before you send it.", Type.body, color = Ui.c.text2) }) { keep ->
    Button("Throw away", kind = Btn.TEXT, small = true, onClick = onThrow)
    Button("Keep", small = true, onClick = keep)
}

@Composable
fun EmojiPad(modifier: Modifier, onPick: (String) -> Unit) {
    val dark = Ui.c.bg.luminance() < 0.5f
    val pick by rememberUpdatedState(onPick)
    AndroidView({ c -> EmojiPickerView(ContextThemeWrapper(c, if (dark) R.style.EmojiDark else R.style.Emoji)).apply { setOnEmojiPickedListener { pick(it.emoji) } } }, modifier)
}

// ---- attach

@Composable
private fun AttachSheet(chat: String, onClose: () -> Unit, onShelf: () -> Unit, onFiles: (List<Uri>, Boolean) -> Unit, onCamera: (() -> Unit)?) {
    val nav = LocalNav.current
    var part by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    // Gone to pick, as to the camera: a hidden chat stays open for it (see Conversation), the lock decides on the way back.
    val lock = LocalActs.current.graph.lock
    // Held on to, so that what was picked can still be read when Android ended the app meanwhile; let go once sent or closed.
    val c = LocalContext.current
    fun held(all: List<Uri>) = all.onEach { hold(c, it, true) }
    val camera = { onClose(); onCamera?.invoke() ?: nav.go(Page.Camera(chat)) }
    val media = rememberGallery(20, films = true, onCamera = camera) { onClose(); onFiles(held(it), false) }
    val docs = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { lock.returned(it.isNotEmpty()); onClose(); if (it.isNotEmpty()) onFiles(held(it.take(20)), true) }
    val sound = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { lock.returned(it.isNotEmpty()); onClose(); if (it.isNotEmpty()) onFiles(held(it.take(20)), false) }
    if (media.front) return // it lies in a window of its own; this one is there again when nothing was chosen
    when (part) {
        "poll" -> return PollSheet(chat, onClose)
        "list" -> return NewSharedSheet(chat, onClose = onClose)
    }
    if (part == "game") return Sheet(onClose, own = true) {
        Say("Play together", Type.headline, Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        fun open(kind: String) { onClose(); nav.go(Page.NewGame(kind, chat)) }
        val e = LocalActs.current.engine; val two by androidx.compose.runtime.produceState(false, chat) { value = e.tx { chat(chat) }?.kind == app.relay.core.ChatKind.DIRECT }
        Column(Modifier.verticalScroll(rememberScrollState())) {
            if (two) {
                Item("Word chain", "One word each, on one thread. Whenever there is time.", R.drawable.ic_link) { onClose(); nav.go(Page.NewChain(chat)) }
            }
            gameKinds.forEach { kind -> Item(gameName(kind), "${about(kind)} ${crowd(kind)}.", end = { Emblem(kind, 36.dp, gameDye(kind).solid) }) { open(kind) } } }
    }
    Sheet(onClose, own = true) {
        val all = listOf(
            Way("Gallery", R.drawable.ic_photo_library) { media.open() },
            Way("Camera", R.drawable.ic_photo_camera) { camera() },
            Way("Document", R.drawable.ic_description) { lock.trip(); docs.launch(arrayOf("*/*")) },
            Way("Location", R.drawable.ic_location_on) { onClose(); nav.go(Page.PickPlace(chat)) },
            Way("Contact", R.drawable.ic_contact) { onClose(); nav.go(Page.GiveCard(chat)) },
            Way("Audio", R.drawable.ic_music_note) { lock.trip(); sound.launch(arrayOf("audio/*")) },
            Way("Poll", R.drawable.ic_ballot) { part = "poll" },
            Way("Event", R.drawable.ic_event) { onClose(); nav.go(Page.Meeting(chat)) },
            Way("Countdown", R.drawable.ic_cord) { onClose(); nav.go(Page.NewThread(chat)) },
            Way("Sticker", R.drawable.ic_sticker, go = onShelf),
            Way("Drawing", R.drawable.ic_gesture) { onClose(); nav.go(Page.Sketch(chat)) },
            Way("List", R.drawable.ic_checklist) { part = "list" },
            Way("Game", R.drawable.ic_game) { part = "game" },
            Way("Worlds", R.drawable.ic_map) { onClose(); nav.go(Page.Worlds) },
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
                Whole(x.name, Type.caption.copy(textAlign = androidx.compose.ui.text.style.TextAlign.Center), Modifier.padding(horizontal = 2.dp), color, least = 0.5f) // one word, never broken in two
            }
        }
    }
}

@Composable
private fun PollSheet(chat: String, onClose: () -> Unit) = Sheet(onClose, own = true) {
    val a = LocalActs.current
    val k = rememberKept("poll/$chat", PollDraft.serializer()) { PollDraft() }
    var sent by remember { mutableStateOf(false) }
    val d = k.value
    val q = d.q; val options = d.options; val many = d.many
    val good = options.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    val at = androidx.compose.foundation.lazy.rememberLazyListState()
    LazyColumn(Modifier.padding(horizontal = 20.dp).weight(1f, false).fades(at, Ui.c.surface).animateContentSize(), at, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Say("Poll", Type.title) }
        item { Field(q, { k.value = k.value.copy(q = it.take(200)) }, "Question", single = false, lines = 3, keyboard = KeyboardOptions(KeyboardCapitalization.Sentences)) }
        items(options.size) { i -> PollChoice(i, options) { Field(options[i], { t -> val o = k.value.options.toMutableList().also { it[i] = t.take(100) }; if (i == o.lastIndex && t.isNotEmpty() && o.size < 12) o += ""; k.value = k.value.copy(options = o) }, "", hint = "Choice ${i + 1}", keyboard = KeyboardOptions(KeyboardCapitalization.Sentences)) } }
        item { Box(Modifier.outBy(20.dp)) { Toggle("Several choices", null, many) { k.value = k.value.copy(many = it) } } }
        item { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Say("Closes by itself", Type.label, color = Ui.c.text2)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { POLL_ENDS.forEach { (name, ms) -> Chip(name, d.lasts == ms) { k.value = k.value.copy(lasts = ms) } } }
        } }
    }
    // Below the part that moves, so that it stands whole over the keyboard.
    Button("Send", Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp), enabled = q.isNotBlank() && good.size >= 2) { if (sent) return@Button; sent = true; k.done(); onClose(); a.run { chats.sendPoll(chat, app.relay.core.Poll(q.trim(), good, many, until = if (d.lasts > 0) engine.now() + d.lasts else 0)) } }
}

/** A choice of a poll being written, on the thread of all of them: its knot is open until it has words, and the last one, which nobody needs, is only dashed. */
@Composable
private fun PollChoice(i: Int, all: List<String>, field: @Composable () -> Unit) {
    val dye = Ui.dye.solid; val ground = Ui.c.surface; val soft = Ui.c.lineStrong
    val tied by animateFloatAsState(if (all[i].isNotBlank()) 1f else 0f, if (Ui.still) snap() else Motion.tie(), label = "tied")
    val follows = i < all.lastIndex; val whole = follows && all[i + 1].isNotBlank(); val loose = i == all.lastIndex && all[i].isBlank()
    Box(Modifier.drawBehind {
        val o = Offset(10.dp.toPx(), size.height / 2); val far = size.height + 10.dp.toPx() // to the knot of the next one
        if (follows) thread(o, o + Offset(0f, far), if (whole) dye else soft, (if (whole) 3.dp else 2.dp).toPx(), effect = if (whole) null else future())
        val r = 6.5.dp.toPx(); val w = 2.2.dp.toPx()
        drawCircle(ground, r + 3.dp.toPx(), o)
        drawCircle(if (tied > 0f) dye else soft, r - w / 2, o, style = Stroke(w, pathEffect = if (loose) PathEffect.dashPathEffect(floatArrayOf(2.6.dp.toPx(), 2.6.dp.toPx())) else null))
        if (tied > 0f) drawCircle(dye, r * tied.coerceIn(0f, 1.2f), o)
    }.padding(start = 30.dp)) { field() }
}

@Composable
fun NewListSheet(chat: String, onClose: () -> Unit) = Sheet(onClose) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val k = rememberKept("list/$chat", kotlinx.serialization.serializer<String>()) { "" }
    var t by k::value
    Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) {
        Say("New list", Type.title)
        Say("Everybody in this chat can add to it and tick things off.", Type.bodySmall, color = Ui.c.text2)
        Field(t, { t = it.take(120) }, "Name", hint = "Shopping", keyboard = KeyboardOptions(KeyboardCapitalization.Sentences))
        Button("Create", enabled = t.isNotBlank()) { onClose(); a.run { nav.go(Page.OneList(chats.createList(chat, t.trim()), chat)) } }
    }
}

/** A poll being written: it waits through the lock and turning the phone. */
@kotlinx.serialization.Serializable internal data class PollDraft(val q: String = "", val options: List<String> = listOf("", ""), val many: Boolean = false, val lasts: Long = 0)
private const val HOUR = 3_600_000L
/** After how long a poll closes by itself. */
private val POLL_ENDS = listOf("Never" to 0L, "In 1 hour" to HOUR, "In 1 day" to 24 * HOUR, "In 1 week" to 7 * 24 * HOUR)

/** Keeps the right to read a picked file across the end of the app, or gives it back. Pictures from the camera are this app's own. */
internal fun hold(c: android.content.Context, u: Uri, on: Boolean) {
    if (u.scheme != "content") return
    val f = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
    runCatching { if (on) c.contentResolver.takePersistableUriPermission(u, f) else c.contentResolver.releasePersistableUriPermission(u, f) }
}
