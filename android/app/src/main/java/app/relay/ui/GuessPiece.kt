package app.relay.ui

import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.FileKind
import app.relay.core.GuessAsk
import app.relay.core.GuessBook
import app.relay.core.Message
import app.relay.core.Online
import app.relay.core.Play
import app.relay.core.Plays
import app.relay.core.play
import kotlinx.coroutines.delay

/** What a message is beside its words, if it is a question to guess or a word chain. */
@Composable
internal fun playOf(m: Message): Play? = remember(m.extra) { m.play() }

/** How far the answer has opened: it runs once, when it comes while somebody looks. */
@Composable
private fun opening(b: GuessBook): () -> Float {
    val e = LocalActs.current.engine; val still = Ui.still
    val run = remember { Animatable(if (b.open && (still || e.now() - b.opened > 6_000)) 1f else 0f) }
    LaunchedEffect(b.open) { if (!b.open) run.snapTo(0f) else if (still) run.snapTo(1f) else if (run.value < 1f) run.animateTo(1f, tween(1_500, easing = Film.glide)) }
    return { run.value }
}

/** Two halves of cloth over the photo, drawn aside once the answer opens. */
@Composable
internal fun Modifier.curtain(m: Message): Modifier {
    val e = LocalActs.current.engine; val b by remember(m.guid) { e.plays.guessFlow(m.guid) }.collectAsStateWithLifecycle(GuessBook())
    if (m.mine) return this // the one who asked has seen it
    val run = opening(b); val cloth = Ui.dye.cloth; val pleat = Ui.dye.onCloth.copy(alpha = 0.16f)
    return drawWithContent {
        drawContent(); val u = run(); if (u >= 1f) return@drawWithContent
        val half = size.width / 2 * (1f - u)
        for (left in listOf(true, false)) { val x = if (left) 0f else size.width - half
            drawRect(cloth, Offset(x, 0f), Size(half, size.height))
            for (i in 1..5) { val p = x + half * i / 6; drawLine(pleat, Offset(p, 0f), Offset(p, size.height), 3.dp.toPx()) } }
    }
}

/** The question in the chat. The one guess is made in two touches, because nothing takes it back. */
@Composable
internal fun GuessPiece(m: Message, q: GuessAsk, name: String, quiet: Color, time: @Composable () -> Unit) {
    val a = LocalActs.current; val e = a.engine
    val book by remember(m.guid) { e.plays.guessFlow(m.guid) }.collectAsStateWithLifecycle(null)
    val b = book ?: GuessBook(); var chosen by rememberSaveable(m.guid) { mutableIntStateOf(-1) }; val run = opening(b)
    val asks = !m.mine && b.pick < 0 && book != null
    LaunchedEffect(m.guid, b.pick) { if (!m.mine && b.pick >= 0 && b.opened == 0L) e.plays.guessAgain(m.guid) }
    Column(Modifier.asCard().padding(12.dp), Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Glyph(R.drawable.ic_help, size = 20.dp); Say("Guess what I am doing", Type.titleSmall) }
        q.choices.forEachIndexed { i, text -> GuessRow(text, mark(m, b, i, name), i == (if (asks) chosen else b.guess), b.open && i == b.right || m.mine && i == b.right, if (b.open) run else ({ 0f }), if (asks) ({ chosen = i }) else null) }
        if (asks && chosen >= 0) Button("This is my guess", Modifier.fillMaxWidth(), small = true) { val i = chosen; a.run { engine.plays.pick(m.guid, i) } }
        Timed(time) { GuessState(m, q, b, name, quiet) }
    }
}

private fun mark(m: Message, b: GuessBook, i: Int, name: String): String? = when {
    b.open && i == b.right -> if (b.guess == i) (if (m.mine) "$name guessed it" else "Guessed!") else "The answer"
    b.pick >= 0 && i == b.guess -> if (m.mine) "$name's guess" else "Your guess"
    m.mine && i == b.right -> "The answer. Only you see this"
    else -> null
}

/** Where it stands, in one sentence that is true: also when the answer cannot come now. */
@Composable
private fun GuessState(m: Message, q: GuessAsk, b: GuessBook, name: String, quiet: Color) {
    val e = LocalActs.current.engine; val online by e.online.collectAsStateWithLifecycle(); val photo = q.photo != null
    var long by remember(m.guid) { mutableStateOf(e.now() - b.at > 5_000) }
    LaunchedEffect(b.pick, b.at) { long = e.now() - b.at > 5_000; if (!long) { delay(5_000); long = true } }
    Say(when {
        b.bad -> "The answer that came is not the one that was sealed in with the question. So it is not shown."
        b.open -> if (b.guess == b.right) "Right" else "Not this time"
        m.mine && b.right < 0 -> "The answer is on the phone you asked from"
        m.mine -> "$name has one guess. The answer opens on both phones" + if (b.pick < 0) "" else ", as soon as this one is online"
        b.pick < 0 -> if (photo) "You have one guess. A photo comes with the answer" else "You have one guess"
        online != Online.ON -> "Your guess is sealed in and goes out when this phone is online again"
        !long -> "Opening the answer"
        else -> "Your guess is sealed in. The answer lies only on $name's phone and opens as soon as that phone is online"
    }, Type.caption, color = quiet)
}

@Composable
private fun GuessRow(text: String, mark: String?, on: Boolean, right: Boolean, run: () -> Float, onPick: (() -> Unit)?) {
    val ink = androidx.compose.material3.LocalContentColor.current; val dye = Ui.dye
    val state = listOfNotNull(mark, if (onPick != null && on) "Chosen" else null).joinToString()
    Row(Modifier.fillMaxWidth().clip(Shape.m).then(if (onPick != null) Modifier.selectable(on, role = Role.RadioButton, onClick = onPick) else Modifier.semantics(mergeDescendants = true) { }).semantics { if (state.isNotEmpty()) stateDescription = state }
        .drawBehind { seam(ink, dye.solid, right, run()) }.heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Box(Modifier.size(14.dp).then(if (on) Modifier.background(ink, Shape.full) else Modifier.border(1.6.dp, ink.copy(alpha = 0.6f), Shape.full)))
        Column(Modifier.weight(1f)) { Say(text, Type.body); if (mark != null) Say(mark, Type.captionBold) }
        if (right) Glyph(R.drawable.ic_check, size = 20.dp)
    }
}

/** A choice is a strip of cloth; round the right one a seam runs once the answer opens. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.seam(ink: Color, dye: Color, right: Boolean, u: Float) {
    val r = CornerRadius(13.dp.toPx()); val i = 1.dp.toPx(); drawRoundRect(ink.copy(alpha = 0.22f), Offset(i, i), Size(size.width - 2 * i, size.height - 2 * i), r, Stroke(1.2.dp.toPx()))
    if (!right || u <= 0f) return
    clipRect(right = size.width * u) { drawRoundRect(dye.copy(alpha = 0.18f), cornerRadius = r) }
    val k = 3.5.dp.toPx(); val whole = Path().apply { addRoundRect(RoundRect(k, k, size.width - k, size.height - k, CornerRadius(10.dp.toPx()))) }; val part = Path()
    PathMeasure().apply { setPath(whole, false); getSegment(0f, length * u, part, true) }
    drawPath(part, ink, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 5.dp.toPx()))))
}

// ---- asking

/** A question being written: it waits through the lock and turning the phone. */
@kotlinx.serialization.Serializable internal data class GuessDraft(val choices: List<String> = List(Plays.CHOICES) { "" }, val right: Int = -1, val photo: String? = null, val tamil: Boolean = false)

private val IDEAS = listOf("Cooking", "Reading", "Out for a walk", "Waiting for the bus", "Drinking tea", "Doing the laundry", "Watching a film", "Working late", "Lying in bed", "Eating something sweet", "Looking for my keys", "Listening to music", "Shopping", "Talking to the neighbours", "Watering the plants")
private val IDEAS_TAMIL = listOf("சமைக்கிறேன்", "படிக்கிறேன்", "நடக்கிறேன்", "பேருந்துக்காக காத்திருக்கிறேன்", "தேநீர் குடிக்கிறேன்", "துணி துவைக்கிறேன்", "படம் பார்க்கிறேன்", "வேலை செய்கிறேன்", "படுத்திருக்கிறேன்", "இனிப்பு சாப்பிடுகிறேன்", "சாவியைத் தேடுகிறேன்", "பாட்டு கேட்கிறேன்", "கடையில் இருக்கிறேன்", "செடிகளுக்கு தண்ணீர் ஊற்றுகிறேன்")

@Composable
fun GuessPage(chat: String) {
    val a = LocalActs.current; val nav = LocalNav.current; val c = LocalContext.current
    val k = rememberKept("guess/$chat", GuessDraft.serializer()) { GuessDraft() }; val d = k.value
    var camera by rememberSaveable { mutableStateOf(false) }; var busy by remember { mutableStateOf(false) }
    val gallery = rememberGallery(1, onCamera = { camera = true }) { u -> k.value = k.value.copy(photo = u.first().also { hold(c, it, true) }.toString()) }
    val good = d.choices.map { it.trim() }.let { t -> t.all { it.isNotEmpty() } && t.map { it.lowercase() }.distinct().size == t.size }
    fun send() { if (busy) return; busy = true; a.run {
        try {
            val f = d.photo?.let { Attach.file(c, engine, Attach.look(c, Uri.parse(it))) }
            if (f != null && f.kind != FileKind.IMAGE) { say("This picture cannot be sent. Choose another one."); return@run }
            engine.plays.ask(chat, d.choices, d.right, f); d.photo?.let { hold(c, Uri.parse(it), false) }; k.done(); nav.back()
        } finally { busy = false }
    } }
    Dyed(chat) { Hall("Guess what I am doing", R.drawable.ic_help, dyeOf(chat), { nav.back() }) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).oneColumn().padding(top = HEM_ROOM, bottom = 24.dp), Arrangement.spacedBy(14.dp)) {
            Say("Write three things. One of them is true: touch its knot. The other phone learns which one only after the guess, and nobody can change it afterwards, not even you.", Type.body, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
            d.choices.forEachIndexed { i, t -> ChoiceField(i, t, d.right == i, { v -> k.value = k.value.copy(choices = k.value.choices.toMutableList().also { it[i] = v.take(Plays.CHOICE) }) }) { k.value = k.value.copy(right = i) } }
            Ideas(d) { k.value = it }
            PhotoPart(d.photo, { gallery.open() }) { k.value = k.value.copy(photo = null) }
        }
        Column(Modifier.oneColumn().imePadding().padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 12.dp).safeBottom(), Arrangement.spacedBy(6.dp)) {
            if (!good || d.right < 0) Say(if (!good) "Three different things are needed" else "Now touch the knot of the true one", Type.bodySmall, color = Ui.c.text2)
            Button("Send", Modifier.fillMaxWidth(), enabled = good && d.right >= 0, busy = busy) { send() }
        }
    } }
    if (camera) Shutter({ camera = false }) { u -> camera = false; k.value = k.value.copy(photo = u.toString()) }
}

@Composable
private fun ChoiceField(i: Int, text: String, right: Boolean, onText: (String) -> Unit, onRight: () -> Unit) = Row(Modifier.fillMaxWidth().padding(end = 16.dp, start = 8.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
    Box(Modifier.size(48.dp).clip(Shape.full).selectable(right, role = Role.RadioButton, onClick = onRight).semantics { contentDescription = "Choice ${i + 1} is true" }, Alignment.Center) { Tied(right, true) }
    Field(text, onText, "", Modifier.weight(1f).semantics { }, hint = "Choice ${i + 1}", single = false, lines = 3, keyboard = KeyboardOptions(KeyboardCapitalization.Sentences))
}

/** Words for whoever has none at the moment. A touch puts one into the first empty place. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Ideas(d: GuessDraft, onChange: (GuessDraft) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val all = if (d.tamil) IDEAS_TAMIL else IDEAS; val a = LocalActs.current
    Section("Ideas")
    Segment(listOf("English", "தமிழ்"), if (d.tamil) 1 else 0, Modifier.padding(horizontal = 16.dp)) { onChange(d.copy(tamil = it == 1)) }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
        all.filter { it !in d.choices }.forEach { w -> Chip(w) { val i = d.choices.indexOfFirst { it.isBlank() }; if (i < 0) a.say("All three places are taken. Empty one first.") else onChange(d.copy(choices = d.choices.toMutableList().also { it[i] = w })) } }
    }
    Button("Three at random", Modifier.padding(horizontal = 16.dp), Btn.TONAL, small = true, icon = R.drawable.ic_casino) { onChange(d.copy(choices = all.shuffled().take(Plays.CHOICES), right = -1)) }
}

@Composable
private fun PhotoPart(photo: String?, onPick: () -> Unit, onDrop: () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val c = LocalContext.current; val a = LocalActs.current
    val seen by produceState<ImageBitmap?>(null, photo) { value = photo?.let { u -> try { Attach.bitmap(c, Uri.parse(u), 720).asImageBitmap() } catch (x: kotlinx.coroutines.CancellationException) { throw x } catch (_: Exception) { a.say("This picture cannot be opened."); onDrop(); null } } }
    Section("A photo with the answer")
    seen?.let { Image(it, "The photo", Modifier.padding(horizontal = 16.dp).fillMaxWidth().aspectRatio(1.6f).clip(Shape.m), contentScale = ContentScale.Crop) }
    Row(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Button(if (photo == null) "Choose a photo" else "Another photo", kind = Btn.TONAL, small = true, icon = R.drawable.ic_image, onClick = onPick)
        if (photo != null) Button("Take it out", kind = Btn.TEXT, small = true, onClick = onDrop)
    }
    Say("If you like. It goes along locked, and its key comes with the answer: nobody sees it before the guess.", Type.caption, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
}
