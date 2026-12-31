package app.relay.calls

import android.app.Activity
import androidx.activity.compose.LocalActivity
import android.app.KeyguardManager
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.relay.R
import app.relay.core.Bond
import app.relay.core.ChatItem
import app.relay.core.ChatKind
import app.relay.core.Everyone
import app.relay.core.MessageItem
import app.relay.core.SendState
import app.relay.ui.Btn
import app.relay.ui.Button
import app.relay.ui.Chip
import app.relay.ui.Field
import app.relay.ui.Glyph
import app.relay.ui.IconBtn
import app.relay.ui.LocalActs
import app.relay.ui.Motion
import app.relay.ui.Say
import app.relay.ui.SendKey
import app.relay.ui.Shape
import app.relay.ui.StateMark
import app.relay.ui.StrandMark
import app.relay.ui.dyeOnBubble
import app.relay.ui.Tap
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.haptics
import app.relay.ui.preview
import app.relay.ui.spoken
import app.relay.ui.writers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/*
 * One speaks, the other cannot: then the other one writes, and both stay in the call. What is written stands on the call
 * page the moment it comes, large enough to read at a glance, stays as long as it takes to read and goes by itself; the
 * line to write in is one touch away, with a few answers ready for whoever has no hands free. All of it is ordinary
 * messages of the chat, encrypted as every other, and still there when the call is over.
 *
 * Over a locked phone, over the app's own lock and in a hidden chat nothing that was written is shown, only that
 * something came: a call may be answered there, but the chat is not opened by it.
 */

/** How long words stay on the page: time to look up, and time to read. */
internal fun stays(text: String): Long = (6_000L + 70L * text.length).coerceAtMost(25_000L)

/** Answers for one touch. */
internal val QUICK = listOf("I hear you, but I cannot speak now.", "Yes", "No", "One moment.", "Say that again, please.")

private const val LONGEST = 2_000
private const val LOST = "That could not be sent."

/** What was written since the page of this call was first shown, and whether it may be shown. */
@Stable
internal class Words(val chat: ChatItem?, val all: List<MessageItem>, val open: Boolean, val near: Boolean, val writable: Boolean) {
    val waits get() = all.count { !it.message.mine && !it.message.read }
}

@Composable
internal fun rememberWords(c: Call): Words {
    val a = LocalActs.current
    val x by remember(c) { a.dao.chatFlow(c.chat) }.collectAsStateWithLifecycle(null)
    LaunchedEffect(c) { if (c.from < 0) c.from = a.engine.tx { newestId(c.chat) } }
    val from = c.from
    val all by remember(c, from) { if (from < 0) flowOf(emptyList()) else a.dao.sinceFlow(c.chat, from) }.collectAsStateWithLifecycle(emptyList())
    val locked by a.graph.lock.shown.collectAsStateWithLifecycle()
    val open = !c.shut && !c.veiled && !locked && x?.chat?.locked == false
    val near = rememberNear(!c.camera && c.others.none { it.camera })
    val me = a.engine.me.collectAsStateWithLifecycle().value?.id
    var admin by remember { mutableStateOf(false) }
    LaunchedEffect(x?.chat?.everyone, me) { admin = me != null && a.engine.tx { member(c.chat, me)?.admin == true } }
    val chat = x?.chat
    val writable = chat != null && !chat.left && (chat.kind != ChatKind.DIRECT || x?.contact?.bond == Bond.FRIEND) && (admin || !Everyone.quiet(chat.everyone))

    // What stands on this page raises no notification besides.
    LifecycleResumeEffect(c, open) {
        if (open) a.graph.calls.telling = c.chat
        onPauseOrDispose { if (a.graph.calls.telling == c.chat) a.graph.calls.telling = null }
    }
    // Whoever comes back from the chat has seen what stands there, and what they sent from it: none of it comes up as new here, and none makes its sound.
    val activity = LocalActivity.current
    LifecycleResumeEffect(c) {
        val looks = if (!c.away) null else lifecycleScope.launch {
            if (c.from >= 0) a.engine.tx { knownSince(c.chat, c.from) }.forEach { if (it.guid !in c.told) c.told += it.guid; if (it.id > c.heard) c.heard = it.id }
            c.away = false
        }
        onPauseOrDispose { looks?.cancel(); if (activity?.isChangingConfigurations != true) c.away = true }
    }
    val newest = all.firstOrNull { !it.message.mine }?.message
    LaunchedEffect(newest?.id, open, near) {
        if (newest == null || !open || near) return@LaunchedEffect // with the phone at the ear nobody has read it
        delay(400)
        a.engine.chats.readFrom(c.chat, from)
    }
    val tap = haptics()
    LaunchedEffect(newest?.id, c.away) {
        val id = newest?.id ?: return@LaunchedEffect
        if (c.away) return@LaunchedEffect
        if (id > c.heard) { c.heard = id; tap.play(Tap.PICK); a.graph.calls.wrote() } // also at the ear: somebody has written
    }
    return remember(x, all, open, near, writable) { Words(x, all, open, near, writable) }
}

/** The phone is held to the ear, where the screen is dark. */
@Composable
private fun rememberNear(voiceOnly: Boolean): Boolean {
    val context = LocalContext.current
    var near by remember { mutableStateOf(false) }
    DisposableEffect(voiceOnly) {
        val all = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val s = all?.getDefaultSensor(Sensor.TYPE_PROXIMITY)
        val l = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) { near = e.values[0] < minOf(e.sensor.maximumRange, 5f) }
            override fun onAccuracyChanged(s: Sensor?, n: Int) = Unit
        }
        if (voiceOnly && s != null) all.registerListener(l, s, SensorManager.SENSOR_DELAY_NORMAL)
        onDispose { all?.unregisterListener(l); near = false }
    }
    return near
}

private fun Words.who(m: MessageItem, c: Call): String = if (!c.group || m.message.mine) "" else c.seats.find { it.who == m.message.sender }?.name ?: "Somebody"

/** What was written, over the picture. While somebody writes here, all of it; else only what is new, for as long as it takes to read. */
@Composable
internal fun WordsOver(c: Call, w: Words, most: Dp, home: () -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val reader = (context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager).isTouchExplorationEnabled
    val writing = c.writing
    Column(modifier.widthIn(max = 520.dp).fillMaxWidth().testTag("call-words"), Arrangement.spacedBy(6.dp)) {
        if (!w.open) {
            // Own words are shown to whoever writes them; what came is only counted.
            val n = w.waits
            if (n > 0) Row(Modifier.fillMaxWidth().clip(Shape.m).background(Ui.c.surface).padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Glyph(R.drawable.ic_chat_bubble_fill, size = 20.dp, tint = Ui.c.text2)
                Say(if (n == 1) "Something was written to you" else "$n messages were written to you", Type.bodySmall, Modifier.weight(1f), Ui.c.text, 2)
                if (c.shut) Button("Unlock", kind = Btn.TEXT, small = true) { (context as? Activity)?.let { context.getSystemService(KeyguardManager::class.java).requestDismissKeyguard(it, null) } }
                else Button("Open the chat", kind = Btn.TEXT, small = true, onClick = home)
            }
        }
        val shown = if (w.open) w.all else w.all.filter { it.message.mine }
        if (writing) {
            val list = rememberLazyListState()
            LaunchedEffect(shown.firstOrNull()?.message?.id) { list.animateScrollToItem(0) }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = most), list, reverseLayout = true, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(shown, { it.message.guid }) { m -> Said(c, m, w.who(m, c), true, Modifier.animateItem()) { act(c, m, home) } }
            }
        } else shown.take(3).asReversed().forEach { m ->
            key(m.message.guid) {
                val fresh = m.message.guid !in c.told && !c.away
                val seen = remember { MutableTransitionState(false) }
                seen.targetState = fresh
                // Read at the ear is not read: the time begins when the screen can be seen.
                LaunchedEffect(w.near, reader) { if (fresh && !w.near && !reader) { delay(stays(preview(m.message, m.files.firstOrNull()?.kind ?: -1))); c.told += m.message.guid } }
                val side = if (m.message.mine) 1 else -1
                AnimatedVisibility(seen, enter = if (Ui.still) fadeIn(Motion.fast()) else slideInHorizontally(Motion.snappy(true)) { it / 3 * side } + fadeIn(Motion.fast()) + expandVertically(Motion.snappy(true)), exit = fadeOut(Motion.fast()) + if (Ui.still) fadeOut() else shrinkVertically(Motion.snappy(true))) {
                    Said(c, m, w.who(m, c), false, if (m.message.mine) Modifier else Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { act(c, m, home) }
                }
            }
        }
        Hand(c, w)
    }
}

/** A touch: words open the whole exchange; anything else is seen in the chat. */
private fun act(c: Call, m: MessageItem, home: () -> Unit) { if (m.message.body.isNotBlank() && m.files.isEmpty() && m.message.kind == app.relay.core.MessageKind.TEXT) c.writing = true else home() }

/** Somebody is writing right now: their own thread, as in the chat. */
@Composable
private fun Hand(c: Call, w: Words) {
    val all = writers(c.chat) { id -> c.seats.find { it.who == id }?.name ?: w.chat?.title ?: "Somebody" }
    val one = all.firstOrNull() ?: return
    if (c.veiled) return
    val line = spoken(if (c.group) all else all.map { it.copy(name = w.chat?.title ?: it.name) })
    Row(Modifier.clip(Shape.full).background(Ui.c.surface).padding(horizontal = 14.dp, vertical = 8.dp).semantics(mergeDescendants = true) { contentDescription = line }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        StrandMark(one, Ui.dye.solid)
        Say("$line…", Type.bodySmall, color = Ui.c.text, lines = 1)
    }
}

/** One message on the call page: large, theirs held by a thread in their colour, mine in ink. */
@Composable
private fun Said(c: Call, m: MessageItem, who: String, whole: Boolean, modifier: Modifier, onTap: () -> Unit) {
    val a = LocalActs.current
    val mine = m.message.mine
    val p = Ui.c
    val dye = Ui.dye.solid
    val lost = mine && m.message.state == SendState.FAILED
    val words = preview(m.message, m.files.firstOrNull()?.kind ?: -1).let { if (whole && m.message.body.isNotBlank()) m.message.body else it }
    Box(modifier.fillMaxWidth(), if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
        Column(
            Modifier.widthIn(max = 420.dp).padding(start = if (mine) 40.dp else 0.dp, end = if (mine) 0.dp else 40.dp).clip(if (mine) RoundedCornerShape(20.dp, 5.dp, 20.dp, 20.dp) else RoundedCornerShape(20.dp, 20.dp, 20.dp, 5.dp)).background(if (mine) p.bubbleOut else p.surface)
                .then(if (mine) Modifier else Modifier.drawBehind { val x = 10.dp.toPx(); drawLine(dye, Offset(x, 12.dp.toPx()), Offset(x, size.height - 12.dp.toPx()), 3.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round) })
                .clickable(onClickLabel = if (lost) "Try again" else if (whole) null else "Read and answer", role = Role.Button) { if (lost) a.run { chats.retry(m.message.guid) } else if (!whole) onTap() else if (m.files.isNotEmpty()) onTap() }
                .padding(start = if (mine) 14.dp else 20.dp, end = 14.dp, top = 9.dp, bottom = 9.dp),
        ) {
            if (who.isNotEmpty()) Say(who, Type.label, color = dye, lines = 1)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
                Say(words, Type.body, Modifier.weight(1f, false), if (mine) p.onBubbleOut else p.text, if (whole) Int.MAX_VALUE else 5)
                if (mine) StateMark(m.message.state, p.bubbleOutMeta, Modifier.padding(bottom = 4.dp), read = dyeOnBubble())
            }
            if (lost) Say("Not sent. Touch to try again.", Type.caption, color = p.onBubbleOut)
        }
    }
}

/** The way to the writing line, above the buttons of the call. */
@Composable
internal fun WriteHandle(c: Call, w: Words, modifier: Modifier) {
    if (!w.writable) return
    val name = if (c.veiled) "" else if (c.group) " to the group" else " to ${w.chat?.title ?: c.name}"
    Row(modifier.fillMaxWidth().clip(Shape.full).background(Ui.c.surface2).clickable(onClickLabel = "Write", role = Role.Button) { c.writing = true }.padding(horizontal = 18.dp, vertical = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Glyph(R.drawable.ic_chat_bubble, size = 20.dp, tint = Ui.c.text2)
        Say(c.draft.trim().ifEmpty { "Write$name" }, Type.body, Modifier.weight(1f), if (c.draft.isBlank()) Ui.c.text2 else Ui.c.text, 1)
    }
}

/** The writing line in the place of the buttons: what is written goes into the chat, and the call goes on. */
@Composable
internal fun WriteLine(c: Call, w: Words) {
    val a = LocalActs.current
    val focus = remember { FocusRequester() }
    val tap = haptics()
    BackHandler { c.writing = false }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    DisposableEffect(c) { onDispose { a.chats.typing(c.chat, false) } }
    LaunchedEffect(w.writable) { if (!w.writable && w.chat != null) c.writing = false }
    fun send(t: String) {
        val text = t.trim()
        if (text.isEmpty()) return
        tap.play(Tap.SEND)
        a.chats.typing(c.chat, false)
        a.graph.scope.launch {
            try { a.chats.send(c.chat, text) }
            catch (x: kotlinx.coroutines.CancellationException) { throw x }
            catch (_: Exception) { if (text !in QUICK) c.draft = listOf(text, c.draft.trim()).filter(String::isNotEmpty).joinToString(" "); c.note = LOST; delay(6_000); if (c.note == LOST) c.note = "" } // nothing typed is lost
        }
    }
    Column(Modifier.fillMaxWidth()) {
        if (c.many && !c.group) Say("Only ${w.chat?.title ?: c.name} reads this. The others in the call do not.", Type.caption, Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp), Ui.c.text2)
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            IconBtn(R.drawable.ic_keyboard_arrow_down, "Back to the buttons") { c.writing = false }
            Field(c.draft, { t -> val less = t.length < c.draft.length; c.draft = t.take(LONGEST); if (t.isEmpty()) a.chats.typing(c.chat, false) else a.chats.typed(c.chat, less) }, "", Modifier.weight(1f).focusRequester(focus),
                hint = "Message", single = false, lines = 3, keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send), actions = KeyboardActions(onSend = { val t = c.draft; c.draft = ""; send(t) }))
            // The same round key as in a chat.
            val ready = c.draft.isNotBlank()
            SendKey("Send", text = c.draft, enabled = ready) { val t = c.draft; c.draft = ""; send(t) }
        }
        if (c.draft.isBlank()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) { QUICK.forEach { q -> Chip(q) { send(q) } } }
    }
}
