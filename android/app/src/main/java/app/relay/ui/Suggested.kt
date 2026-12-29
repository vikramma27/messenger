package app.relay.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.relay.R
import app.relay.ai.Assistant
import app.relay.core.Message
import app.relay.work.PlaceService
import kotlinx.coroutines.delay

/**
 * Up to three sentences in this person's own words, hung on the thread like tags: they are not woven in yet, so the thread through them is the dashed
 * one of what is to come. A touch puts the words into the field, a long one says "not this one". The row makes its own room above the field, so that it
 * never lies over a message, and it stays open while the next message is thought about: the page moves once and not at every message. While a finger
 * lies on the messages ([held]) it neither comes nor goes: no message slides away under the finger.
 */
@Composable
internal fun Suggested(chat: String, newest0: Message?, w: Writing, held: State<Boolean>) {
    val a = LocalActs.current; val brain = a.graph.assistant
    var all by remember { mutableStateOf(emptyList<String>()) }
    var of by remember { mutableStateOf<String?>(null) } // the message at the end of the chat when they were thought of
    var some by remember { mutableStateOf(false) }
    var card by remember { mutableStateOf<Assistant.PlaceOffer?>(null) }
    var hint by remember { mutableStateOf<Assistant.Hint?>(null) }
    var no by remember { mutableStateOf<String?>(null) }
    var turn by remember { mutableIntStateOf(0) }
    val life = LocalLifecycleOwner.current
    // The messages come page by page: while the list is read it has no newest one for a moment. Without waiting for it the row was thought of twice, and a touch in between was lost.
    var newest by remember(chat) { mutableStateOf(newest0) }
    LaunchedEffect(newest0) { if (newest0 == null) delay(1_000); newest = newest0 }
    val end = newest?.guid.orEmpty()
    LaunchedEffect(chat, end, newest?.edited, newest?.deleted, turn) {
        if (newest == null) { some = false; return@LaunchedEffect }
        life.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) { // the time of the day goes on, and so does this person
                val now = runCatching { brain.offers(chat) }.getOrElse { if (it is kotlinx.coroutines.CancellationException) throw it; null }
                if (now != null && now.texts.isNotEmpty()) all = now.texts
                some = now != null && now.texts.isNotEmpty(); of = end
                now?.place?.let { card = it }; now?.hint?.let { hint = it }
                delay(4 * 60_000L)
            }
        }
    }
    val last by rememberUpdatedState(end); val free by remember(w) { derivedStateOf { w.text.text.isEmpty() && w.edit == null && (w.reply == null || w.reply?.guid == last) } } // asked with every letter, told only when it changes
    // The field is empty for a moment after sending, before the message stands in the chat: the row does not come back for that.
    var quiet by remember { mutableStateOf(free) }
    LaunchedEffect(free) { if (free) delay(500); quiet = free }
    val want = if (!free || !quiet) 0 else if (card != null) 2 else if (some) 1 else 0
    var stands by remember { mutableIntStateOf(0) }
    LaunchedEffect(want, held.value) { if (!held.value) stands = want }
    val on = free && quiet && some
    val still = Ui.still
    val at = rememberScrollState()
    LaunchedEffect(all) { at.scrollTo(0) }
    val enter = if (still) EnterTransition.None else expandVertically(Motion.soft()) + fadeIn(); val exit = if (still) ExitTransition.None else shrinkVertically(tween(140)) + fadeOut(tween(100))
    AnimatedVisibility(stands == 2, enter = enter, exit = exit) { val o = remember { card }; if (o != null) PlaceCard(chat, o) { card = null; turn++ } }
    AnimatedVisibility(stands == 1, enter = enter, exit = exit) {
        Column(Modifier.fillMaxWidth()) {
            val nav = LocalNav.current; val dye = Ui.dye.solid; val h = hint
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Say(when (h) { null -> "Suggested on this phone"; Assistant.Hint.TIME -> "Learned from what you usually write at this time. Only on this phone."; Assistant.Hint.PLACE -> "Learned from where you are. Change it here." }, Type.caption,
                    Modifier.weight(1f).then(if (h == null) Modifier else Modifier.clickable(onClickLabel = "Show what was learned", role = Role.Button) { nav.go(Page.Learned) }).padding(vertical = 6.dp), if (h == null) Ui.c.text3 else Ui.c.text2)
                Box(Modifier.size(48.dp, 32.dp).clickable(onClickLabel = "About the suggested words", role = Role.Button) { nav.go(Page.Learned) }, Alignment.Center) { Glyph(R.drawable.ic_more_vert, size = 18.dp, tint = Ui.c.text3, label = "About the suggested words") }
            }
            Row(Modifier.fillMaxWidth().drawBehind { thread(Offset(0f, size.height / 2), Offset(size.width, size.height / 2), dye, 2.dp.toPx(), effect = future()) }.horizontalScroll(at).padding(horizontal = 14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                all.forEach { t -> Tag(t, on && of == end, { no = t }) { brain.took(chat, t); w.set(t); w.focus.requestFocus() } }
            }
        }
    }
    no?.let { t -> Ask("Not this one?", "“$t” is not suggested in this chat again.", "Do not suggest it", danger = false, onNo = { no = null }) { no = null; a.run { brain.refuse(chat, t) }; all = all - t; if (all.isEmpty()) some = false; turn++ } }
}

/** Tells whether a finger lies on this, whoever takes the touch. */
internal fun Modifier.held(by: MutableState<Boolean>) = pointerInput(by) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial); by.value = true
        try { do { val e = awaitPointerEvent(PointerEventPass.Initial) } while (e.changes.any { it.pressed }) } finally { by.value = false }
    }
}

/** The app offers by itself to learn places: what one gets first, with a sentence of one's own, then the question. Android asks only after "Turn on". */
@Composable
private fun PlaceCard(chat: String, o: Assistant.PlaceOffer, onDone: () -> Unit) {
    val a = LocalActs.current; val brain = a.graph.assistant
    val ask = rememberPlaceYes(onDone)
    LaunchedEffect(Unit) { brain.placeAsked(chat, o.example) }
    val high = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    // On a low page the words can be moved and the buttons stay in sight.
    Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp).fillMaxWidth().heightIn(max = high * 0.6f).clip(Shape.l).background(Ui.c.surface).border(1.2.dp, Ui.c.line, Shape.l)) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 12.dp), Arrangement.spacedBy(8.dp)) {
            val large = (LocalLetters.current ?: LocalDensity.current.fontScale) >= 1.4f // then the question comes first, and the scene has no room
            if (high >= 480.dp && !large) PlaceScene(o.example)
            Say(if (o.arriving) "You often write “${o.example}” when you arrive. Shall I have it ready for you there?" else "You often write “${o.example}”. Shall I have it ready for you in the right place?", if (large) Type.label else Type.titleSmall, Modifier.semantics { heading() })
            Knotted("Your own words, ready when you get there"); Knotted("Learned only on this phone"); Knotted("No address and no track is kept, and it looks only while the app is open")
        }
        FlowRow(Modifier.align(Alignment.End).padding(8.dp), Arrangement.spacedBy(4.dp)) {
            Button("Not now", kind = Btn.TEXT, small = true, onClick = onDone)
            Button("Turn on", kind = Btn.PRIMARY, small = true, onClick = ask)
        }
    }
}

/** A thread between two places: a bead goes from the one to the other, and there the sentence is hung on it. It plays once and then rests. */
@Composable
private fun PlaceScene(words: String) {
    val still = Ui.still; val go = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(Unit) { if (go.value < 1f) { delay(350); go.animateTo(1f, tween(1_900, easing = LinearEasing)) } }
    val dye = Ui.dye.solid; val bg = Ui.c.surface; val c = Ui.c
    Box(Modifier.fillMaxWidth().height(76.dp).clearAndSetSemantics { }) {
        Canvas(Modifier.fillMaxSize()) {
            val y = size.height * 0.76f; val a = Offset(16.dp.toPx(), y); val b = Offset(size.width - 16.dp.toPx(), y); val u = (go.value / 0.6f).coerceAtMost(1f); val at = u * u * (3 - 2 * u)
            thread(a, b, dye, 2.dp.toPx(), effect = future()); val x = a + (b - a) * at; thread(a, x, dye, 2.5.dp.toPx())
            knot(a, dye, bg, 6.dp.toPx(), open = true, ring = 2.dp.toPx()); knot(b, dye, bg, 6.dp.toPx(), open = at < 1f, ring = 2.dp.toPx()); drawCircle(dye, 5.dp.toPx(), x)
        }
        Text(words, Modifier.align(Alignment.TopEnd).widthIn(max = 260.dp).graphicsLayer { val t = ((go.value - 0.6f) / 0.4f).coerceIn(0f, 1f); alpha = t; translationY = (1 - t) * 14.dp.toPx() }
            .drawBehind { label(c.bg, c.line, dye) }.padding(start = 26.dp, end = 14.dp, top = 7.dp, bottom = 7.dp), color = c.text, style = Type.labelSmall.forText(words), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Says yes to places: Android asks for the rough position, unless it is allowed already. A no there is taken kindly, with the way to change it. */
@Composable
internal fun rememberPlaceYes(onDone: () -> Unit = {}): () -> Unit {
    val a = LocalActs.current; val c = LocalContext.current; val brain = a.graph.assistant
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { yes ->
        a.run { brain.places(yes) }
        if (!yes) a.say("That is fine: time and order still count. You can change it in Android's settings, under Location.", "Open settings") { Access(c).openDetails() }
        onDone()
    }
    return { if (PlaceService.allowed(c)) { a.run { brain.places(true) }; onDone() } else ask.launch(android.Manifest.permission.ACCESS_COARSE_LOCATION) }
}

/** One sentence on a tag. [ready]: false while something newer is thought about, for these words belong to what was before. */
@Composable
private fun Tag(text: String, ready: Boolean, onNo: () -> Unit, onPick: () -> Unit) {
    val c = Ui.c; val dye = Ui.dye.solid
    val room = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() } - 44.dp // a long sentence stands in two lines, whole on the page
    Box(Modifier.heightIn(min = 48.dp).combinedClickable(enabled = ready, onClickLabel = "Put into the text field", role = Role.Button, onLongClickLabel = "Not this one", onLongClick = onNo, onClick = onPick), Alignment.Center) {
        Text(text, Modifier.widthIn(max = minOf(room, 340.dp)).drawBehind { label(c.surface, c.line, dye) }.padding(start = 26.dp, end = 14.dp, top = 8.dp, bottom = 8.dp), color = c.text, style = Type.label.forText(text), maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

/** A tag with its left end cut like a label's, and the hole the thread goes through. */
private fun DrawScope.label(paper: Color, edge: Color, dye: Color) {
    val cut = 9.dp.toPx(); val r = 7.dp.toPx(); val w = size.width; val h = size.height
    val tag = Path().apply { moveTo(cut, 0f); lineTo(w - r, 0f); quadraticTo(w, 0f, w, r); lineTo(w, h - r); quadraticTo(w, h, w - r, h); lineTo(cut, h); lineTo(0f, h / 2 + cut * 0.7f); lineTo(0f, h / 2 - cut * 0.7f); close() }
    drawPath(tag, paper); drawPath(tag, edge, style = Stroke(1.2.dp.toPx()))
    val o = Offset(14.dp.toPx(), h / 2)
    thread(Offset(-2.dp.toPx(), h / 2), o, dye, 2.dp.toPx())
    drawCircle(edge, 4.dp.toPx(), o, style = Stroke(1.5.dp.toPx())); drawCircle(dye, 1.8.dp.toPx(), o)
}
