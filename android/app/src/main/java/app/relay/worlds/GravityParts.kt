package app.relay.worlds

import android.content.Context
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.SoundPool
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.ReadySkies
import app.relay.core.Skies
import app.relay.core.Sky
import app.relay.core.SkyKept
import app.relay.core.SkyKind
import app.relay.core.SkyTask
import app.relay.core.SkyTasks
import app.relay.core.SkyText
import app.relay.core.SkyTry
import app.relay.ui.Btn
import app.relay.ui.Button
import app.relay.ui.Field
import app.relay.ui.Glyph
import app.relay.ui.IconBtn
import app.relay.ui.Item
import app.relay.ui.LocalActs
import app.relay.ui.Say
import app.relay.ui.Segment
import app.relay.ui.Shape
import app.relay.ui.Sheet
import app.relay.ui.Strung
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.work.Volume
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// ---- what is heard

/** The small sounds of a sky, from those the app has. As loud as the person set the effects, and silent while the phone is. */
internal class SkySound(private val c: Context) {
    private val pool = SoundPool.Builder().setMaxStreams(4).setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
    private val ids = intArrayOf(R.raw.pluck, R.raw.gather, R.raw.snap, R.raw.sigh, R.raw.tie, R.raw.woven, R.raw.ended).map { pool.load(c, it, 1) }.toIntArray()
    private var last = 0L
    fun play(b: SkyBeat, big: Float) {
        val now = System.nanoTime(); if (now - last < 70_000_000L && b != SkyBeat.DONE) return // thirty moons that fall at once are one sound
        last = now; val part = Volume.effects(c); if (part <= 0f) return
        val deep = 1.55f - 0.85f * big // what is heavy sounds deep
        fun go(i: Int, loud: Float, rate: Float) { val v = loud * part; pool.play(ids[i], v, v, 1, 0, rate.coerceIn(0.5f, 2f)) }
        when (b) { SkyBeat.THROW -> go(0, 0.6f, deep); SkyBeat.MERGE -> go(1, 0.35f + 0.3f * big, deep); SkyBeat.BREAK -> go(2, 0.6f, deep); SkyBeat.FALL -> go(3, 0.5f, 0.7f); SkyBeat.KNOT, SkyBeat.TIE -> go(4, 0.7f, 1f); SkyBeat.DONE -> go(5, 0.8f, 1f); SkyBeat.LOST -> go(6, 0.5f, 1f); SkyBeat.GONE -> go(3, 0.18f, 1.5f) }
    }
    fun close() = pool.release()
}

// ---- a still picture of a sky

/** Prints a sky as it is some seconds later, so that every body has drawn its thread. */
internal object SkyPrint {
    private val shelf = object : LruCache<String, ImageBitmap>(10 shl 20) { override fun sizeOf(k: String, v: ImageBitmap) = v.width * v.height * 4 }
    private var art: SkyArt? = null
    fun has(key: String, w: Int, h: Int): ImageBitmap? = shelf["$key/$w/$h"]
    /** Never on the thread that draws the pages. Its brushes are its own. */
    @Synchronized fun of(key: String, w: Int, h: Int, dp: Float, set: (SkyStage) -> Unit): ImageBitmap {
        has(key, w, h)?.let { return it }
        val a = art?.takeIf { it.dp == dp } ?: SkyArt(dp).also { art = it }
        val s = SkyStage(a, true); s.fit(w.toFloat(), h.toFloat(), 0f, 0f, 0f); set(s)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); s.draw(android.graphics.Canvas(b)); return b.asImageBitmap().also { shelf.put("$key/$w/$h", it) }
    }
}

@Composable
internal fun SkyPicture(key: String, modifier: Modifier, set: (SkyStage) -> Unit) = BoxWithConstraints(modifier.background(SkyArt.GROUND)) {
    val dp = LocalDensity.current.density; val w = constraints.maxWidth.coerceIn(1, 2_000); val h = constraints.maxHeight.coerceIn(1, 1_000)
    val print by produceState(SkyPrint.has(key, w, h), key, w, h) { if (value == null) value = withContext(Dispatchers.Default) { SkyPrint.of(key, w, h, dp, set) } }
    print?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
}

private fun SkyStage.shown(seed: String) { open(SkyText.read(seed) ?: Sky(), 430.0); run(700); look() }

/** A sky that came in a message. It stands still there. */
@Composable
internal fun GravityLook(seed: String, modifier: Modifier) {
    val s = remember(seed) { SkyText.read(seed) }
    Box(modifier.height(172.dp).clip(Shape.m).background(SkyArt.GROUND).semantics { contentDescription = if (s == null) "A sky that cannot be shown" else "A sky with ${skyWords(s)}" }, Alignment.Center) {
        if (s == null) Say(unreadable(seed), Type.bodySmall, Modifier.padding(16.dp), app.relay.ui.Night.text) else SkyPicture(seed, Modifier.fillMaxSize()) { it.shown(seed) }
    }
}
internal fun unreadable(seed: String) = if (SkyText.newer(seed)) "This sky was made by a newer version of the app. After an update you can open it." else "This sky did not arrive whole. Ask for it once more."

// ---- choosing what is thrown

@Composable
internal fun KindBeads(stage: SkyStage, modifier: Modifier = Modifier) = Row(modifier.selectableGroup(), Arrangement.SpaceBetween) {
    for (k in SkyKind.ALL) {
        val on = stage.kind == k; val ring = Ui.c.ink; val dye = stage.dye
        Canvas(Modifier.size(48.dp).padding(2.dp).clip(Shape.full).then(if (on) Modifier.border(2.dp, ring, Shape.full) else Modifier).selectable(on, role = Role.RadioButton) { stage.kind = k }.semantics { contentDescription = kindWord(k) }) {
            stage.sign(drawContext.canvas.nativeCanvas, k, size.width / 2, size.height / 2, when (k) { SkyKind.STAR -> 7.5f; SkyKind.PLANET -> 9f; SkyKind.MOON -> 5f; SkyKind.COMET -> 4f; else -> 7f } * density, dye)
        }
    }
}

@Composable
internal fun DyeRow(at: Int, onPick: (Int) -> Unit) = Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).selectableGroup()) {
    for (row in 0..1) Row(Modifier.fillMaxWidth(), Arrangement.SpaceAround) { for (i in row * 4 until row * 4 + 4) {
        val d = Ui.c.dyes[i]; val on = i == at; val ink = Ui.c.ink
        Canvas(Modifier.size(52.dp).clip(Shape.full).selectable(on, role = Role.RadioButton) { onPick(i) }.semantics { contentDescription = d.name }) { drawCircle(d.solid, 16.dp.toPx()); if (on) drawCircle(ink, 21.dp.toPx(), style = androidx.compose.ui.graphics.drawscope.Stroke(2.4.dp.toPx())) }
    } }
}

/** Kind, mass and colour. */
@Composable
internal fun ThrowSheet(stage: SkyStage, onNumbers: () -> Unit, onClose: () -> Unit) = Sheet(onClose) {
    val side = Modifier.padding(horizontal = 20.dp); val k = stage.kind; val a = ln(SkyKind.LEAST[k]); val b = ln(SkyKind.MOST[k]); var m by remember(k) { mutableFloatStateOf(((ln(stage.masses[k]) - a) / (b - a)).toFloat()) }
    Row(Modifier.padding(start = 20.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) { Say("What you throw", Type.title, Modifier.weight(1f)); IconBtn(R.drawable.ic_gesture, "Aim by numbers", onClick = onNumbers) }
    KindBeads(stage, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp))
    Row(side.fillMaxWidth().padding(top = 8.dp), Arrangement.spacedBy(12.dp)) { Say("Mass", Type.label, color = Ui.c.text2); Say(massWords(k, exp(a + (b - a) * m)), Type.label, Modifier.weight(1f), align = TextAlign.End) }
    Strung(m, { m = it; stage.masses[k] = exp(a + (b - a) * it) }, "Mass", Modifier.padding(horizontal = 8.dp), said = { v -> massWords(k, exp(a + (b - a) * v)) })
    Say("Colour", Type.label, side.padding(top = 12.dp, bottom = 4.dp), Ui.c.text2); DyeRow(stage.dye) { stage.dye = it }; Spacer(Modifier.height(12.dp))
}

/** A throw in numbers, for whoever does not draw it with a finger. */
@Composable
internal fun NumbersSheet(stage: SkyStage, /** The sheet leaves the sky in sight. */ inSight: Boolean, onClose: () -> Unit) {
    val t = stage.tried; val home = t?.task?.home; val sky = stage.sky
    // The middle from which the place is told: the patch, the planet that gets a moon, or what is heaviest.
    val c = if (home != null) -1 else (t?.base?.takeIf { it >= 0 } ?: sky.heaviest()); val cx = home?.x ?: if (c < 0) 0.0 else sky.x[c]; val cy = home?.y ?: if (c < 0) 0.0 else sky.y[c]
    val near = if (home != null) 0f else if (c < 0) 0f else (sky.radius[c] + SkyKind.radius(stage.throwKind, stage.mass)).toFloat() + 6f; val most = home?.r?.toFloat()?.times(0.98f) ?: if (t != null && t.task.with != 0) 90f else 600f
    var far by rememberSaveable { mutableFloatStateOf(if (home != null) 0f else if (t != null && t.task.with != 0) maxOf(near, 28f) else 200f) }; var place by rememberSaveable { mutableFloatStateOf(90f) }
    fun round(): Pair<Float, Float> { // as fast as something that circles there
        if (home != null || c < 0) return 270f to minOf(stage.fastest.toFloat(), 120f)
        return ((place + 270f) % 360f) to ReadySkies.around(sky.mass[c] + stage.mass, far.toDouble()).toFloat().coerceAtMost(stage.fastest.toFloat())
    }
    var way by rememberSaveable { mutableFloatStateOf(round().first) }; var fast by rememberSaveable { mutableFloatStateOf(round().second) }
    fun show() {
        val a = place * PI / 180; val b = way * PI / 180; val x = cx + cos(a) * far; val y = cy + sin(a) * far
        // Speeds are meant as seen from what the camera follows; seen from the middle of a round path here.
        val f = if (t != null) (if (t.base >= 0) t.base else -1) else if (stage.follow == 0) -1 else sky.at(stage.follow); val u = if (c < 0 || c == f) 0.0 else sky.vx[c] - (if (f < 0) 0.0 else sky.vx[f]); val v = if (c < 0 || c == f) 0.0 else sky.vy[c] - (if (f < 0) 0.0 else sky.vy[f])
        stage.aimAt(x, y, cos(b) * fast + u, sin(b) * fast + v); stage.withoutFinger()
    }
    LaunchedEffect(Unit) { show() }
    Sheet({ stage.forget(); onClose() }) {
        val side = Modifier.padding(horizontal = 20.dp)
        Say("Aim by numbers", Type.title, side)
        val met = if (!stage.aiming) "" else if (stage.ends) "It would run into another body." else "It meets nothing as far as can be foretold."
        Say(if (inSight) "The dots in the sky show where it goes. $met" else met, Type.bodySmall, side.semantics { liveRegion = LiveRegionMode.Polite }, if (stage.aiming && stage.ends) Ui.c.warn else Ui.c.text2)
        Measure("Distance", far, near..maxOf(most, near + 1f), { "${it.roundToInt()}" }) { far = it; show() }
        Measure("Place", place, 0f..360f, ::compass) { place = it; show() }
        Measure("Direction", way, 0f..360f, ::compass) { way = it; show() }
        Measure("Speed", fast, 0f..minOf(stage.fastest.toFloat(), 900f), { "${it.roundToInt()}" }) { fast = it; show() }
        if (home == null && c >= 0) Button("A round path", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), Btn.TONAL) { round().let { way = it.first; fast = it.second }; show() }
        Button("Throw", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), enabled = stage.mayThrow(cx, cy)) { show(); stage.letGo(); onClose() }
    }
}
@Composable
private fun Measure(name: String, value: Float, range: ClosedFloatingPointRange<Float>, said: (Float) -> String, onChange: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 10.dp), Arrangement.SpaceBetween) { Say(name, Type.label, color = Ui.c.text2); Say(said(value), Type.label) }
    Strung(value.coerceIn(range), onChange, name, Modifier.padding(horizontal = 8.dp), range, said = said)
}
/** An angle on the screen, 0 to the right and on by the clock. */
internal fun compass(a: Float): String = listOf("right", "below right", "below", "below left", "left", "above left", "above", "above right")[(a / 45f).roundToInt() % 8] + ", ${a.roundToInt() % 360}°"
internal fun massWords(k: Int, m: Double): String { val x = m / SkyKind.USUAL[k]; return (if (x < 0.1) "%.2f" else if (x < 10) "%.1f" else "%.0f").format(x) + " times the usual " + kindWord(k).lowercase() }

/** One body that was touched. */
@Composable
internal fun BodySheet(stage: SkyStage, who: Int, onClose: () -> Unit) {
    stage.news; val i = stage.sky.at(who); if (i < 0) { LaunchedEffect(Unit) { onClose() }; return }
    val k = stage.sky.kind[i]; val m = stage.sky.mass[i]; val speed = hypot(stage.sky.vx[i], stage.sky.vy[i]).roundToInt()
    Sheet(onClose) {
        Say(kindWord(k), Type.title, Modifier.padding(horizontal = 20.dp)); Say("${massWords(k, m).replaceFirstChar { it.uppercase() }}. Speed $speed.", Type.bodySmall, Modifier.padding(horizontal = 20.dp, vertical = 4.dp), Ui.c.text2)
        if (stage.follow == who) Item("Stop following", "The sky stands still again", R.drawable.ic_visibility_off) { stage.leave(); stage.changed(); onClose() }
        else Item("Follow", "It stays in the middle, and all threads are drawn as seen from it", R.drawable.ic_my_location) { stage.go(who); onClose() }
        if (stage.tried == null) {
            Item("Take it away", null, R.drawable.ic_delete, danger = true) { stage.past.mark(stage.sky); if (stage.follow == who) stage.leave(); stage.sky.take(who); stage.changed(); onClose() }
            Say("Colour", Type.label, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), Ui.c.text2); DyeRow(stage.sky.dye[i]) { stage.sky.paint(who, it); stage.changed() }
        }
    }
}

/** Everything there is, as a list: for a screen reader, and for what is too small to touch. */
@Composable
internal fun AllSheet(stage: SkyStage, onPick: (Int) -> Unit, onClose: () -> Unit) = Sheet(onClose, own = true) {
    stage.news; val s = stage.sky; val all = (0 until s.n).sortedByDescending { s.mass[it] }.map { Triple(s.id[it], s.kind[it], s.mass[it]) }
    Say("In this sky", Type.title, Modifier.padding(horizontal = 20.dp)); Say(skyWords(s).replaceFirstChar { it.uppercase() }, Type.bodySmall, Modifier.padding(horizontal = 20.dp, vertical = 4.dp), Ui.c.text2)
    LazyColumn(Modifier.weight(1f, false)) { items(all) { (id, k, m) -> val i = s.at(id); Item(kindWord(k) + if (i < 0) "" else ", ${Ui.c.dyes[s.dye[i]].name}", massWords(k, m), front = { val d = if (i < 0) 0 else s.dye[i]; Canvas(Modifier.size(36.dp).clip(Shape.full)) { stage.sign(drawContext.canvas.nativeCanvas, k, size.width / 2, size.height / 2, 6 * density, d) } }) { onPick(id) } } }
}

// ---- choosing a sky

@Composable
internal fun SkiesSheet(skies: Skies, start: Int, onReady: (String) -> Unit, onTask: (SkyTask) -> Unit, onMine: (SkyKept) -> Unit, onClose: () -> Unit) = Sheet(onClose, own = true) {
    var at by rememberSaveable { mutableIntStateOf(start) }; val a = LocalActs.current
    val stars by remember { skies.stars() }.collectAsStateWithLifecycle(emptyMap()); val mine by remember { skies.mine() }.collectAsStateWithLifecycle(emptyList())
    Segment(listOf("Skies", "Tasks", "Mine"), at, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { at = it }
    val thumb = Modifier.size(64.dp).clip(Shape.m)
    LazyColumn(Modifier.weight(1f, false).fillMaxWidth()) {
        when (at) {
            0 -> items(ReadySkies.ALL, { it.id }) { r -> Item(r.title, r.about, front = { SkyPicture("ready/${r.id}", thumb) { it.open(r.begin(), r.wide); it.run(700) } }) { onReady(r.id) } }
            1 -> {
                item { val n = stars.values.sumOf { Integer.bitCount(it) }; Say("$n of ${SkyTasks.ALL.size * 3} stars. Each task has three.", Type.bodySmall, Modifier.padding(horizontal = 20.dp, vertical = 6.dp), Ui.c.text2) }
                items(SkyTasks.ALL, { it.id }) { t -> val got = Integer.bitCount(stars[t.id] ?: 0); Item(t.title, t.say, front = { SkyPicture("task/${t.id}", thumb) { it.open(SkyTry(t)) } }, end = { Stars(got) }) { onTask(t) } }
            }
            else -> {
                if (mine.isEmpty()) item { Say("Skies that you keep are here. They stay on your phone, and come along in your backup.", Type.body, Modifier.padding(20.dp), Ui.c.text2) }
                items(mine, { it.id }) { m -> Item(m.name, app.relay.ui.day(m.at), front = { SkyPicture(m.seed, thumb) { it.shown(m.seed) } }, end = { IconBtn(R.drawable.ic_delete, "Take away ${m.name}") { a.run { skies.drop(m.id); say("Taken away", "Put it back") { a.run { skies.keep(m.name, m.seed) } } } } }) { onMine(m) } }
            }
        }
    }
}

@Composable
internal fun Stars(got: Int) = Row(Modifier.semantics(mergeDescendants = true) { contentDescription = "$got of 3 stars" }) { for (i in 0..2) Glyph(if (i < got) R.drawable.ic_star_fill else R.drawable.ic_star, size = 18.dp, tint = if (i < got) Ui.c.dyes[1].solid else Ui.c.text3) }

@Composable
internal fun KeepSheet(skies: Skies, seed: String, name: String, onClose: () -> Unit, onKept: (String) -> Unit) = Sheet(onClose) {
    val a = LocalActs.current; var text by rememberSaveable { mutableStateOf(name.take(Skies.NAME)) }; var busy by remember { mutableStateOf(false) }
    val mine by remember { skies.mine() }.collectAsStateWithLifecycle(emptyList()); val old = mine.any { it.name.equals(text.trim(), true) }
    Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) {
        Say("Keep this sky", Type.title)
        Field(text, { text = it.take(Skies.NAME) }, "Name", note = if (old) "You have a sky of this name. This one takes its place." else if (mine.size >= Skies.MANY) "There is room for ${Skies.MANY} skies. Take one away first." else null, bad = !old && mine.size >= Skies.MANY)
        Button("Keep it", enabled = text.isNotBlank() && (old || mine.size < Skies.MANY), busy = busy) { busy = true; a.run { try { skies.keep(text, seed); say("Kept under “Mine”"); onKept(text.trim()) } finally { busy = false } } }
    }
}
