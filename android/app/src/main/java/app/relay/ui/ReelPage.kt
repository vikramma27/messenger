package app.relay.ui

import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.Recording
import app.relay.core.RecordingState
import app.relay.games.Swatch
import app.relay.games.lay
import app.relay.record.Listen
import app.relay.record.Loud
import app.relay.record.Tape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer

/** One recorded call: the thread runs off its reel, the faces light up while they speak. */
@Composable
fun ReelPage(id: String) {
    val a = LocalActs.current; val nav = LocalNav.current; val c = LocalContext.current
    val row by remember(id) { a.dao.recordingFlow(id) }.collectAsStateWithLifecycle(null)
    val listen = a.graph.tape.listen
    val open by listen.now.collectAsStateWithLifecycle()
    var trouble by remember { mutableStateOf<String?>(null) }
    var large by rememberSaveable { mutableStateOf(false) }
    var edit by remember { mutableStateOf(false) }; var kill by remember { mutableStateOf(false) }; var out by remember { mutableStateOf<(() -> Unit)?>(null) }
    val save = rememberReelSaver()
    val r = row ?: return Box(Modifier.fillMaxSize().background(Ui.c.bg))
    val o = open?.takeIf { it.r.id == id }
    LaunchedEffect(id, r.state) { if (r.state != RecordingState.RUNNING) trouble = listen.open(r) }
    val lying = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp && it.screenHeightDp < 480 }
    val pip = if (o != null && r.video) rememberPip(o.play, true) else false
    if (o != null && r.video && o.play.playing) KeepScreenOn()
    if (o != null && r.video && (large || lying || pip)) { LargeFilm(o, r, pip, large, { large = false; if (lying) nav.back() }); return }
    PlaceStage(r.shown, dyeOf(r.chat), Figure.Mark(r.chat), onBack = { nav.back() }, note = "${dayAndTime(c, r.startedAt)} \u00b7 ${length(r.millis)}", woven = true, actions = {
        IconBtn(if (r.star) R.drawable.ic_star_fill else R.drawable.ic_star, if (r.star) "Take the star away" else "Star", tint = Ui.c.text) { a.run { graph.tape.change(id) { it.copy(star = !it.star) } } }
        Menu(listOf(MenuItem("Name and note", R.drawable.ic_edit) { edit = true }) + (if (trouble != null) emptyList() else listOf(MenuItem("Share", R.drawable.ic_share) { out = { a.share(c, listOf(r)) } }, MenuItem("Save as ordinary file", R.drawable.ic_save) { out = { save(listOf(r)) } })) + listOf(MenuItem("Delete", R.drawable.ic_delete, true) { kill = true }), tint = Ui.c.text)
    }) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val half = maxWidth > 700.dp || lying
            val low = !half && r.video && maxHeight < 740.dp // a phone: picture, thread and all keys stand on one page
            val sewn = low && o != null && trouble == null && o.loud.people.size in 1..4 // there the thread is the lower seam of the picture, and the faces sit on it
            val big = LocalDensity.current.fontScale > 1.3f // so much stands below the picture that it gives way: with large letters more
            @Composable fun top(m: Modifier) = Box(m, Alignment.Center) { when {
                trouble != null -> Column(Modifier.padding(24.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) { Glyph(R.drawable.ic_error, size = 40.dp, tint = Ui.c.warn); Say(trouble!!, align = TextAlign.Center); if (r.state == RecordingState.GONE) Button("Take it off the list", Modifier.widthIn(max = 420.dp), Btn.OUTLINE) { nav.back(); a.run { graph.tape.delete(r) } } }
                o == null -> Spinner(40.dp)
                sewn -> Seamed(o, this@BoxWithConstraints.maxHeight.let { if (big) (it - 400.dp).coerceIn(120.dp, 240.dp) else minOf(it - 340.dp, it * 0.4f).coerceAtLeast(150.dp) }) { large = true }
                r.video -> Box(Modifier.padding(horizontal = 16.dp).heightIn(max = if (half) this@BoxWithConstraints.maxHeight * 0.8f else if (low) (this@BoxWithConstraints.maxHeight * 0.26f).coerceAtLeast(120.dp) else (this@BoxWithConstraints.maxHeight * 0.38f).coerceAtLeast(150.dp)).clip(Shape.xs).background(Color.Black), Alignment.Center) { // a rounder corner cuts the names in the film
                    Film(o.play, Modifier.aspectRatio(o.play.aspect.coerceIn(0.4f, 3f)))
                    Box(Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(Shape.full).background(Color.Black.copy(alpha = 0.45f))) { PlayGlyph(Drawn.FULL, "Large picture", false) { large = true } }
                }
                else -> Faces(o)
            } }
            @Composable fun below(m: Modifier) = Column(m, Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
                if (o != null) {
                    if (r.video && !sewn) Faces(o, true)
                    if (!sewn) RunningThread(o, Modifier.fillMaxWidth().height(if (low) 68.dp else 96.dp))
                    WholeThread(o, Modifier.padding(horizontal = 20.dp).fillMaxWidth())
                    Keys(o, listen)
                    if (o.play.failed) Say("This phone cannot play the recording.", Type.bodySmall, Modifier.padding(horizontal = 20.dp), Ui.c.danger, align = TextAlign.Center)
                    val harm by produceState(false, o) { while (true) { value = o.damaged(); kotlinx.coroutines.delay(1_000) } }
                    if (harm) Say("A part of this file was changed or is damaged. It stays silent there.", Type.bodySmall, Modifier.padding(horizontal = 20.dp), Ui.c.warn, align = TextAlign.Center)
                }
                if (r.torn) Say("The app ended during this call. Everything up to then is here.", Type.bodySmall, Modifier.padding(horizontal = 20.dp, vertical = 4.dp), Ui.c.text2, align = TextAlign.Center)
                if (r.name.isNotEmpty() || r.note.isNotEmpty()) Card(Modifier.padding(top = 10.dp)) { Item(r.name.ifEmpty { "Note" }, listOfNotNull(if (r.name.isNotEmpty()) "With ${r.title}" else null, r.note.ifEmpty { null }).joinToString("\n"), R.drawable.ic_sticky_note_2) { edit = true } }
            }
            if (half) Row(Modifier.fillMaxSize().padding(top = HEM_ROOM)) { top(Modifier.weight(1f).fillMaxHeight()); below(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).safeBottom()) }
            else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = HEM_ROOM, bottom = 24.dp).safeBottom(), Arrangement.spacedBy(if (low) 8.dp else 16.dp)) { top(Modifier.fillMaxWidth().heightIn(min = if (low) 120.dp else 150.dp)); below(Modifier.fillMaxWidth()) }
        }
    }
    if (edit) EditReel(r) { edit = false }
    if (kill) Ask("Delete this recording?", "The file is deleted from this phone. There is no other copy.", "Delete", onNo = { kill = false }) { kill = false; nav.back(); a.run { graph.tape.delete(r) } }
    out?.let { go -> Ask("Leave the encryption?", PLAIN, "Go on", danger = false, onNo = { out = null }) { out = null; go() } }
}

@Composable
private fun EditReel(r: Recording, onClose: () -> Unit) = Sheet(onClose) {
    val a = LocalActs.current
    var name by rememberSaveable { mutableStateOf(r.name) }; var note by rememberSaveable { mutableStateOf(r.note) }
    Column(Modifier.padding(horizontal = 20.dp).imePadding(), Arrangement.spacedBy(14.dp)) {
        Say("Name and note", Type.title, Modifier.semantics { heading() })
        Field(name, { name = it.take(80) }, "Name", hint = r.title, keyboard = KeyboardOptions(KeyboardCapitalization.Sentences))
        Field(note, { note = it.take(2_000) }, "Note", hint = "What it was about", single = false, lines = 5, keyboard = KeyboardOptions(KeyboardCapitalization.Sentences))
        Button("Save") { onClose(); a.run { graph.tape.change(r.id) { it.copy(name = name.trim(), note = note.trim()) } } }
    }
}

/** The picture of the recording. The page and the large view each have their own surface; whoever came last keeps it. */
@Composable
private fun Film(p: Playback, modifier: Modifier) = AndroidView({ x -> TextureView(x).apply { contentDescription = PICTURE; surfaceTextureListener = object : TextureView.SurfaceTextureListener {
    override fun onSurfaceTextureAvailable(s: SurfaceTexture, w: Int, h: Int) { owner = this; p.surface(Surface(s)); if (!p.playing) p.seek(p.at) }
    override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, w: Int, h: Int) = Unit
    override fun onSurfaceTextureDestroyed(s: SurfaceTexture): Boolean { if (owner === this) { owner = null; p.surface(null) }; return true }
    override fun onSurfaceTextureUpdated(s: SurfaceTexture) = Unit
} } }, modifier.semantics { contentDescription = PICTURE })
private const val PICTURE = "The picture of the call" // on the view itself, too: a screen reader gets the view and not the words around it
private var owner: Any? = null

/** Nothing but the picture, with the thread and the keys over its foot until they step aside. */
@Composable
private fun LargeFilm(o: Listen.Open, r: Recording, pip: Boolean, turned: Boolean, onClose: () -> Unit) {
    var keys by remember { mutableStateOf(true) }; val reader = rememberReader()
    FullScreen(turned && !pip, o.play.aspect)
    BackHandler { onClose() }
    LaunchedEffect(keys, o.play.playing) { if (keys && o.play.playing && !reader) { kotlinx.coroutines.delay(3_000); keys = false } }
    OnBlack { Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures { keys = !keys } }, Alignment.Center) {
        Film(o.play, Modifier.aspectRatio(o.play.aspect.coerceIn(0.4f, 3f), matchHeightConstraintsFirst = LocalConfiguration.current.let { it.screenWidthDp.toFloat() / it.screenHeightDp } > o.play.aspect))
        if (!pip && (keys || !o.play.playing)) {
            Row(Modifier.align(Alignment.TopStart).fillMaxWidth().background(Color.Black.copy(alpha = 0.45f)).safeDrawingPadding().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBtn(R.drawable.ic_arrow_back, "Back", tint = Color.White, onClick = onClose); Say(r.shown, Type.titleSmall, Modifier.weight(1f), Color.White, 1)
            }
            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.45f)).safeDrawingPadding().padding(horizontal = 12.dp, vertical = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                IconBtn(if (o.play.playing) R.drawable.ic_pause else R.drawable.ic_play_arrow, if (o.play.playing) "Pause" else "Play", tint = Color.White, size = 32.dp) { o.play.toggle() }
                WholeThread(o, Modifier.weight(1f), film = true)
            }
        }
    } }
}

/** The time the thread shows, between two words of the player, which speaks only ten times a second. Read while drawing. */
@Composable
private fun rememberTime(p: Playback): () -> Long {
    val still = Ui.still; var ahead by remember(p) { mutableFloatStateOf(0f) }
    LaunchedEffect(p.playing, still) {
        ahead = 0f; if (!p.playing || still) return@LaunchedEffect
        var told = p.at; var since = withFrameNanos { it }
        while (true) withFrameNanos { t -> if (p.at != told) { told = p.at; since = t }; ahead = ((t - since) / 1e6f * p.speed).coerceIn(0f, 250f) }
    }
    return { p.at + ahead.toLong() }
}

@Composable
private fun dyesOf(l: Loud, light: Float = 0f): List<Color> { val own = ownThread(); val all = l.people.map { val d = if (it.id == Tape.ME) own else dyeOf(it.id).solid; if (light > 0f) androidx.compose.ui.graphics.lerp(d, Color.White, light) else d }; return remember(all) { all } }

/** Who was in the call. The ring round a face is their thread: it opens as wide as they are loud at this moment. */
@Composable
private fun Faces(o: Listen.Open, small: Boolean = false) {
    val a = LocalActs.current; val people = o.loud.people; val time = rememberTime(o.play); val dyes = dyesOf(o.loud); val me by a.engine.me.collectAsStateWithLifecycle()
    val size = if (small) 40.dp else if (people.size <= 2) 96.dp else 72.dp
    FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.spacedBy(if (small) 14.dp else 24.dp, Alignment.CenterHorizontally), Arrangement.spacedBy(12.dp)) {
        people.forEachIndexed { i, p ->
            val own = p.id == Tape.ME
            val face by produceState<String?>(null, p.id, me) { value = if (own) me?.picture else a.engine.tx { contact(p.id)?.avatar } }
            Column(Modifier.widthIn(max = size + 48.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
                Box(Modifier.size(size + if (small) 10.dp else 24.dp), Alignment.Center) {
                    val room = if (small) 5.dp else 12.dp
                    Canvas(Modifier.fillMaxSize()) {
                        val loud = o.loudness(i, time())
                        if (loud > 0.02f) drawCircle(dyes[i].copy(alpha = 0.35f + 0.65f * loud), (this.size.minDimension - room.toPx()) / 2, style = Stroke(room.toPx() * (0.25f + 0.75f * loud)))
                    }
                    Avatar(if (own) me?.id ?: "me" else p.id, p.name, face, size)
                }
                if (!small) Whole(if (own) "You" else p.name, Type.label, color = Ui.c.text)
            }
        }
    }
}

/** How loud the person with number [i] is at [t], 0 to 1; nobody is before the call has begun to play. */
private fun Listen.Open.loudness(i: Int, t: Long): Float {
    if (!play.playing && t <= 0) return 0f
    val s = (t / Loud.SLOT).toInt(); val u = (t % Loud.SLOT) / Loud.SLOT.toFloat()
    fun v(k: Int) = ((loud.at(i, k) - Loud.SPOKEN + 24) / 80f).coerceIn(0f, 1f).takeIf { loud.at(i, k) >= Loud.SPOKEN } ?: 0f
    return v(s) + (v(s + 1) - v(s)) * u
}

/**
 * On a phone the picture of the call is sewn to its thread: the thread runs along its lower edge, short stitches hold the two together, and the faces sit on
 * the thread, to the left and the right of the needle. Whoever speaks is larger, with a ring. Nothing lies over the picture: in its lowest line stand the names.
 */
@Composable
private fun Seamed(o: Listen.Open, most: Dp, onLarge: () -> Unit) {
    val a = LocalActs.current; val people = o.loud.people; val time = rememberTime(o.play); val dyes = dyesOf(o.loud); val me by a.engine.me.collectAsStateWithLifecycle(); val ground = Ui.c.bg; val dye = dyeOf(o.r.chat).solid
    Box(Modifier.fillMaxWidth(), Alignment.TopCenter) {
        Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = SEAM / 2 + BELOW).drawBehind {
            for (i in 0 until TIES) { val x = size.width * (i + 0.5f) / TIES; drawLine(dye, Offset(x, size.height - 1.dp.toPx()), Offset(x, size.height + BELOW.toPx()), 2.2.dp.toPx(), StrokeCap.Round) }
        }.heightIn(max = most).background(Ui.c.line, CORNER).padding(1.dp).clip(CORNER).background(Color.Black), Alignment.Center) { // its edge lies outside
            Film(o.play, Modifier.aspectRatio(o.play.aspect.coerceIn(0.4f, 3f)))
            Box(Modifier.align(Alignment.TopEnd).padding(6.dp).clip(Shape.full).background(Color.Black.copy(alpha = 0.45f))) { PlayGlyph(Drawn.FULL, "Large picture", false, onClick = onLarge) }
        }
        RunningThread(o, Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(SEAM))
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(SEAM).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            people.forEachIndexed { i, p ->
                if (i == (people.size + 1) / 2) Spacer(Modifier.weight(1f)) // the needle stands in the middle
                val own = p.id == Tape.ME
                val face by produceState<String?>(null, p.id, me) { value = if (own) me?.picture else a.engine.tx { contact(p.id)?.avatar } }
                Box(Modifier.size(52.dp).graphicsLayer { val k = 0.72f + 0.28f * (o.loudness(i, time()) * 2.5f).coerceAtMost(1f); scaleX = k; scaleY = k }.drawBehind {
                    val loud = o.loudness(i, time()); val r = size.minDimension / 2
                    drawCircle(ground, r - 1.dp.toPx()); drawCircle(dyes[i].copy(alpha = 0.45f + 0.55f * loud), r - 3.dp.toPx(), style = Stroke((2f + 3f * loud).dp.toPx()))
                }, Alignment.Center) { Avatar(if (own) me?.id ?: "me" else p.id, p.name, face, 40.dp) }
            }
            if (people.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}
private val SEAM = 68.dp
/** From the edge of the picture to the middle of the thread: as far as the needle and the faces reach up. */
private val BELOW = 28.dp
/** In hundredths of the picture: as round as it can be without cutting the names, which begin a 66th from the edges. */
private val CORNER = androidx.compose.foundation.shape.RoundedCornerShape(4)
/** So many stitches hold the picture to it; an even number, for the needle stands in the middle. */
private const val TIES = 6

/** How much of the call one second of thread is wide. */
private val SECOND = 52.dp
/** So many quarters of a second are sewn as one picture. */
private const val TILE = 24

/** The thread runs through the middle of the page as the call runs; drag it and it runs back and forth under the finger. */
@Composable
private fun RunningThread(o: Listen.Open, modifier: Modifier) {
    val time = rememberTime(o.play); val dyes = dyesOf(o.loud); val quiet = Ui.c.lineStrong; val ink = Ui.c.text; val ground = Ui.c.bg; val wood = Ui.c.surface2
    var held by remember { mutableFloatStateOf(-1f) }
    Spacer(modifier.clipToBounds().clearAndSetSemantics { }.pointerInput(o) {
        awaitEachGesture {
            val d = awaitFirstDown(); var at = time().toFloat(); val per = SECOND.toPx() / 1000f
            horizontalDrag(d.id) { x -> at = (at - (x.position.x - x.previousPosition.x) / per).coerceIn(0f, o.play.length.toFloat()); held = at; x.consume() }
            if (held >= 0f) { o.play.seek(held.toLong()); held = -1f }
        }
    }.drawWithCache {
        val step = SECOND.toPx() / 4; val y = size.height / 2; val most = size.height * 0.52f; val tiles = HashMap<Int, Swatch>(); val long = o.loud.slots
        onDrawBehind {
            val t = if (held >= 0f) held else time().toFloat(); val x0 = size.width / 2 - t / Loud.SLOT * step
            val first = ((-x0 / step).toInt() / TILE).coerceAtLeast(0); val last = ((size.width - x0) / step).toInt() / TILE
            tiles.keys.retainAll { it in first - 1..last + 1 }
            for (k in first..last) {
                val from = k * TILE; if (from >= long) break; val to = minOf(from + TILE, long)
                val s = tiles.getOrPut(k) { Swatch(Rect(-most / 2, 0f, (to - from) * step + most / 2, size.height)) { yarn(o.loud, dyes, from until to, 1, step, y, most, quiet) } }
                translate(x0 + from * step) { lay(s) }
            }
            // the eye of the needle, through which the present runs
            val x = size.width / 2; val r = most * 0.62f
            drawLine(ground, Offset(x, y - r), Offset(x, y + r), 7.dp.toPx(), StrokeCap.Round); drawLine(ink, Offset(x, y - r), Offset(x, y + r), 3.dp.toPx(), StrokeCap.Round)
            drawCircle(ground, 6.dp.toPx(), Offset(x, y - r)); drawCircle(ink, 5.dp.toPx(), Offset(x, y - r)); drawCircle(wood, 2.dp.toPx(), Offset(x, y - r))
        }
    })
}

/** The whole call at once: heard is dyed, to come is pale. A touch jumps there. When the page opens the reel rolls across and leaves the thread behind it. */
@Composable
private fun WholeThread(o: Listen.Open, modifier: Modifier, film: Boolean = false) {
    val p = o.play; val time = rememberTime(p); val still = Ui.still; val dyes = dyesOf(o.loud, if (film) 0.25f else 0f)
    val quiet = if (film) Color.White.copy(alpha = 0.6f) else Ui.c.lineStrong; val ink = if (film) Color.White else Ui.c.text; val ground = if (film) Color.Black else Ui.c.bg; val wood = Ui.c.lineStrong; val dye = dyeOf(o.r.chat).solid
    val roll = remember { Animatable(if (still || film) 1f else 0f) }
    LaunchedEffect(Unit) { if (roll.value < 1f) roll.animateTo(1f, tween(900, easing = LinearEasing)) }
    var held by remember { mutableFloatStateOf(-1f) }
    val long = p.length.takeIf { it > 0 } ?: o.r.millis
    Column(modifier) {
        Spacer(Modifier.fillMaxWidth().height(if (film) 48.dp else 64.dp).pointerInput(o) {
            awaitEachGesture {
                val d = awaitFirstDown(); fun share(x: Float) = (x / size.width).coerceIn(0f, 1f)
                held = share(d.position.x); d.consume()
                horizontalDrag(d.id) { held = share(it.position.x); it.consume() }
                p.seek((held * (p.length.takeIf { it > 0 } ?: o.r.millis)).toLong()); held = -1f
            }
        }.semantics {
            contentDescription = "Place in the recording"; stateDescription = "${length(p.at)} of ${length(long)}"
            progressBarRangeInfo = ProgressBarRangeInfo(if (long > 0) p.at.toFloat() / long else 0f, 0f..1f, 20)
            setProgress { p.seek((it * long).toLong()); true }
        }.drawWithCache {
            val y = size.height / 2; val most = size.height * 0.5f; val slots = o.loud.slots.coerceAtLeast(1)
            val per = maxOf(1, Math.ceil(slots / (size.width / 4.dp.toPx()).toDouble()).toInt()); val step = size.width * per / slots
            val s = Swatch(Rect(0f, 0f, size.width, size.height)) { yarn(o.loud, dyes, 0 until slots, per, step, y, most, quiet) }
            onDrawBehind {
                val came = Film.glide.transform(roll.value); val out = came * size.width
                val x = (if (held >= 0f) held else (time().toFloat() / long.coerceAtLeast(1)).coerceIn(0f, 1f)) * size.width
                lay(s, part = Rect(0f, 0f, minOf(x, out), size.height)); if (out > x) lay(s, 0.38f, part = Rect(x, 0f, out, size.height))
                if (roll.value < 1f) { val r = size.height * 0.46f * (1f - 0.35f * came); wheel(Offset(out, y), r, out / r * 57.3f, dye, wood) }
                if (roll.value > 0.3f) { drawLine(ground, Offset(x, y - most * 0.8f), Offset(x, y + most * 0.8f), 7.dp.toPx(), StrokeCap.Round); drawLine(ink, Offset(x, y - most * 0.8f), Offset(x, y + most * 0.8f), 3.dp.toPx(), StrokeCap.Round); drawCircle(ink, (if (held >= 0f) 8 else 6).dp.toPx(), Offset(x, y)) }
            }
        })
        Times(p, { held }, long, if (film) Color.White else Ui.c.text2)
    }
}

/** By itself, so that the clock running on does not have the thread above it sewn anew. */
@Composable
private fun Times(p: Playback, held: () -> Float, long: Long, ink: Color) = Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { val h = held(); Say(length(if (h >= 0f) (h * long).toLong() else p.at), Type.meta, color = ink); Say(length(long), Type.meta, color = ink) }

@Composable
private fun Keys(o: Listen.Open, listen: Listen) {
    val p = o.play; val tick = haptics()
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        Jump("10", "Back 10 seconds", false) { p.skip(-10_000) }
        Box(Modifier.size(72.dp).clip(Shape.full).background(Ui.c.ink).clickable(onClickLabel = if (p.playing) "Pause" else "Play", role = Role.Button) { tick.play(Tap.PICK); p.toggle() }, Alignment.Center) {
            if (!p.ready && !p.failed) Spinner(28.dp, Ui.c.onInk) else Glyph(if (p.playing) R.drawable.ic_pause else if (p.ended) R.drawable.ic_replay else R.drawable.ic_play_arrow, size = 36.dp, tint = Ui.c.onInk, label = if (p.playing) "Pause" else "Play")
        }
        Jump("10", "Forward 10 seconds", true) { p.skip(10_000) }
    }
    FlowRow(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Arrangement.spacedBy(8.dp)) {
        listOf(1f, 1.5f, 2f).forEach { x -> Chip(speedWord(x), p.speed == x) { p.speed(x) } }
        Chip("Skip silence", listen.brisk) { listen.brisk = !listen.brisk }
    }
}

@Composable
private fun Jump(words: String, says: String, on: Boolean, act: () -> Unit) = Box(Modifier.size(56.dp).clip(Shape.full).clickable(onClickLabel = says, role = Role.Button, onClick = act).semantics { contentDescription = says }, Alignment.Center) {
    val ink = Ui.c.text
    Canvas(Modifier.size(40.dp)) { // a loop of thread that turns the way it goes
        val r = size.minDimension * 0.42f; val w = 2.2.dp.toPx(); val way = if (on) 1f else -1f
        drawArc(ink, if (on) -60f else 240f, 300f * way, false, Offset(center.x - r, center.y - r), androidx.compose.ui.geometry.Size(2 * r, 2 * r), style = Stroke(w, cap = StrokeCap.Round))
        val tip = Offset(center.x + way * r * 0.5f, center.y - r * 0.866f); drawLine(ink, tip, tip + Offset(way * -1f * 5.dp.toPx(), -4.dp.toPx()), w, StrokeCap.Round); drawLine(ink, tip, tip + Offset(way * -3f.dp.toPx(), 5.dp.toPx()), w, StrokeCap.Round)
    }
    // part of the drawing: it stays inside its loop, however large the letters of this phone are
    val fit = Type.captionBold.run { copy(fontSize = fontSize / LocalDensity.current.fontScale, lineHeight = lineHeight / LocalDensity.current.fontScale) }
    Say(words, fit, Modifier.clearAndSetSemantics { }, ink)
}
