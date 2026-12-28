package app.relay.games

import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.relay.R
import app.relay.core.mono
import app.relay.ui.Day
import app.relay.ui.Avatar
import app.relay.ui.Tap
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.Whole
import app.relay.ui.cloth
import app.relay.ui.gameName
import app.relay.ui.haptics
import app.relay.work.Volume
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

// The common opening of a game: everybody who sits at the table is there, and all see it at the same moment, because it is counted back
// from the one moment at which the service lets the first turn begin. Two halves of the game's cloth close over the board. The players come
// in from both sides, each on a thread in their colour, and meet in the middle: a flash of light, and what the game is played with flies out
// and forms a ring. In the ring a needle sews three, two and one, each a little higher; stitch by stitch the seam of the cloth is closed
// from the foot to the top, and at the end the halves part and the board is there.
//
// It looks nothing like the time that runs out (Burn): there patches of cloth are thrown on the board and fall, embers eat a thread and the
// room beats like a heart. Here thread grows, light rises, and every sound is higher than the one before.

/** Somebody who sits at the table when it begins; [account] null: a computer player. */
class Starter(val seat: Int, val name: String, val account: String?, val picture: String?)

/** An opening: it ends at [starts] (by [now]) and is [total] ms long. [first]: who begins, in words. [quiet]: people are talking in a call. */
class Begin(val key: String, val starts: Long, val total: Long, val people: List<Starter>, val first: String, val quiet: Boolean, val now: () -> Long = ::mono) {
    /** How far it is, in ms from its beginning. */
    fun at() = total - (starts - now())
}

/** The common opening that runs at this table, or has just run. Null: none. */
val LocalBeginning = compositionLocalOf<Begin?> { null }
/** This person has seen this game run before and comes back to it: the board stands there as it is. */
val LocalCameBack = compositionLocalOf { false }

/** Three, two, one. */
internal const val COUNT = 3000L
/** The halves of the cloth part; the board can be touched meanwhile. */
internal const val PARTS = 450L

/** The opening of the game that [t] is at, kept until the next one: a first move must not cut off the cloth while it parts. */
@Composable
internal fun rememberBegin(t: app.relay.core.Room?, people: () -> List<Starter>, first: () -> String, quiet: Boolean): Begin? {
    val kept = remember(t?.id) { arrayOfNulls<Begin>(1) }
    val starts = t?.starts ?: 0L
    if (t == null || t.status == "lobby") kept[0] = null
    else if (t.status == "playing" && starts > mono() && kept[0].let { it == null || abs(it.starts - starts) > 250 })
        kept[0] = Begin("${t.id}/${t.beginsAt}/$starts", starts, if (t.opens > 0) t.opens else minOf(COUNT, maxOf(t.startsIn, 1L)), people(), first(), quiet)
    return kept[0]
}

/** Runs [b] from where it is now, and is gone when the cloth has parted. */
@Composable
internal fun Beginning(b: Begin, kind: String) {
    val still = Ui.still
    var gone by remember(b.key) { mutableStateOf(b.at() >= b.total) }
    if (gone) return
    val at = remember(b.key) { mutableLongStateOf(b.at()) }
    LaunchedEffect(b.key, still) {
        while (true) {
            val x = b.at(); at.longValue = x
            if (x >= b.total + if (still) 0L else PARTS) break
            if (still) delay(((b.total - x - 1) % 1000 + 1).coerceAtLeast(1)) else withFrameMillis { } // without movement it changes once a second
        }
        gone = true
    }
    BeginningScene(b, kind) { at.longValue }
}

/** The whole opening at [ms] from its beginning, drawn by nothing else: the pictures of the tests stop it anywhere. */
@Composable
internal fun BeginningScene(b: Begin, kind: String, ms: () -> Long) {
    val still = Ui.still; val context = LocalContext.current
    val dye = gameDye(kind); val on = dye.onCloth; val light = CHALK
    val lead = (b.total - COUNT).coerceAtLeast(0L)
    /** A part of the scene before the count, from [a] to [z] of it; without movement, or without time for the scene, all of it stands there. */
    fun scene(a: Float, z: Float) = if (still || lead == 0L) 1f else span(ms(), (lead * a).toLong(), (lead * z).toLong())
    fun away() = if (still) 0f else inOut(span(ms(), b.total, b.total + PARTS))
    val count by remember(b.key) { derivedStateOf { val r = b.total - ms(); if (r in 1..COUNT) ((r + 999) / 1000).toInt() else 0 } }
    val held by remember(b.key) { derivedStateOf { ms() < b.total } }
    val names = b.people.map { it.name }
    val said = "${gameName(kind)}. " + (if (names.size < 2) names.joinToString() else names.dropLast(1).joinToString(", ") + " and " + names.last()) + ". ${b.first}." + if (count > 0) " The game begins in $count" else ""
    BoxWithConstraints(
        Modifier.fillMaxSize().clipToBounds().testTag("beginning").clearAndSetSemantics { contentDescription = said }
            // Whatever is touched meanwhile does nothing: the board under the cloth is not there yet.
            .then(if (held) Modifier.pointerInput(b.key) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } } else Modifier),
    ) {
        val w = maxWidth; val h = maxHeight
        val low = h < 340.dp
        val rows = (b.people.size + 1) / 2
        val letters = with(LocalDensity.current) { 20.sp.toDp() }
        val face = min(min(if (w >= 600.dp) 92.dp else 64.dp, w * 0.17f), (h * 0.66f) / rows.coerceAtLeast(1) - letters - 6.dp).coerceIn(26.dp, 92.dp)
        // The ring stands free between the faces: nothing of it lies under them.
        val high = min(min(w * 0.34f, h * 0.34f), (w / 2 - face - 14.dp) / (ROUND * 0.74f)).coerceIn(48.dp, 170.dp) // the numbers
        val ring = high * 0.74f; val round = ring * ROUND
        val title = if (low) 30.dp else 40.dp
        // On a low stage the ring gives the name of the game its room above it, and who begins the line below.
        val middle = h / 2 + if (low) 2.dp else 10.dp
        val stands = min(w / 2 - face / 2 - 8.dp, round + face / 2 + 26.dp) // how far a face stands from the middle
        val broad = min(maxOf(face + 14.dp, (w / 2 - stands) * 2 - 4.dp), 132.dp) // its name

        // The two halves, each with its hem along the seam.
        for (left in listOf(true, false)) Box(
            Modifier.width(w / 2 + 1.dp).fillMaxHeight().offset(x = if (left) 0.dp else w / 2 - 1.dp).graphicsLayer {
                val open = maxOf(1f - out3(scene(0f, 0.2f)), away())
                translationX = (if (left) -1 else 1) * open * (size.width + 24.dp.toPx())
            },
        ) {
            Box(Modifier.fillMaxSize().cloth(dye.cloth))
            Canvas(Modifier.fillMaxSize()) {
                val edge = if (left) size.width else 0f; val s = if (left) 1f else -1f
                val shade = 20.dp.toPx()
                drawRect(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.26f), Color.Transparent), edge, edge - s * shade), Offset(if (left) edge - shade else edge, 0f), Size(shade, size.height))
                val hem = edge - s * 9.dp.toPx()
                drawLine(on.copy(alpha = 0.5f), Offset(hem, 0f), Offset(hem, size.height), 1.4f.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 5.dp.toPx())))
            }
        }

        // Threads, light, the ring of pieces, the seam and the numbers: one drawing.
        Box(Modifier.fillMaxSize().drawWithCache {
            val c = Offset(size.width / 2, middle.toPx()); val r = ring.toPx(); val n = high.toPx()
            val pieces = piecesOf(kind, r * 0.17f, dye.solid, on)
            val glow = Brush.radialGradient(listOf(light.copy(alpha = 0.95f), light.copy(alpha = 0.35f), light.copy(alpha = 0f)), c, r * 1.7f)
            val warm = Brush.radialGradient(listOf(light.copy(alpha = 0.26f), light.copy(alpha = 0f)), c, r * 1.35f)
            val digits = listOf("1", "2", "3").map { glyphs(context, it, n * 0.92f) }
            val lines = digits.map { p -> PathMeasure().apply { setPath(p, true) } }
            val part = Path()
            val seamStroke = PathEffect.dashPathEffect(floatArrayOf(10.dp.toPx(), 7.dp.toPx()))
            onDrawBehind {
                val x = ms(); val gone = away(); if (gone >= 1f) return@onDrawBehind
                val here = 1f - gone
                val left = b.total - x
                // the seam closes from the foot to the top while it is counted
                val sewn = if (left >= COUNT) 0f else 1f - left.coerceAtLeast(0L) / COUNT.toFloat()
                if (sewn > 0f && gone == 0f) drawLine(on, Offset(c.x, size.height), Offset(c.x, size.height * (1f - sewn)), 2.6f.dp.toPx(), StrokeCap.Round, seamStroke)
                // they have met: light, and a hoop that opens
                val met = scene(0.70f, 1f)
                if (met > 0f && met < 1f) {
                    val u = out3(met)
                    drawCircle(glow, r * (0.5f + 1.2f * u), c, alpha = (1f - met) * 0.9f)
                    drawCircle(light.copy(alpha = (1f - met) * 0.8f), r * (0.3f + 2.2f * u), c, style = Stroke(5.dp.toPx() * (1f - met) + 0.5f))
                }
                // Each player's thread: at first behind them to the edge they came from, then to the thread on which the pieces are strung.
                b.people.forEachIndexed { i, p ->
                    val s = if (i % 2 == 0) -1f else 1f
                    val y = c.y + rowAt(i, b.people.size, face.toPx() + letters.toPx() + 6.dp.toPx()) - letters.toPx() / 2
                    val from = Offset(c.x + s * placeOf({ a, b -> scene(a, b) }, size.width, face.toPx(), stands.toPx()) + s * gone * size.width * 0.6f, y)
                    val far = Offset(s * stands.toPx(), y - c.y); val to = from + (c + far * (r * STRUNG / far.getDistance()) - from) * met
                    for ((colour, wide) in listOf(on to 4.2f, threads[p.seat % threads.size] to 2.2f)) {
                        drawLine(colour, Offset(if (s < 0) 0f else size.width, y), from, wide.dp.toPx(), StrokeCap.Round, alpha = here)
                        if (met > 0f) drawLine(colour, from, to, wide.dp.toPx(), StrokeCap.Round, alpha = here * met)
                    }
                }
                if (met > 0f) {
                    drawCircle(warm, r * 1.35f, c, alpha = met * here)
                    drawCircle(on, r * STRUNG * out3(met), c, alpha = 0.45f * met * here, style = Stroke(1.6f.dp.toPx()))
                    // what the game is played with: thrown out of the knot, then a ring that turns slowly
                    val out = if (met >= 1f) 1f else settle(met)
                    val beat = if (still || left >= COUNT || left <= 0) 0f else 1f - span(1000 - ((left - 1) % 1000 + 1), 0, 380)
                    val lit = if (left >= COUNT) 0 else if (left <= 0) RING else RING * (4 - ((left + 999) / 1000).toInt()) / 3
                    val turn = if (still) 0f else (x - lead) * 0.012f
                    for (i in 0 until RING) {
                        val a = (i * 360f / RING - 90f + turn) * PI.toFloat() / 180f
                        val far = r * (STRUNG * out + 0.10f * beat) + gone * size.width * 0.7f
                        translate(c.x + cos(a) * far, c.y + sin(a) * far) {
                            val k = (0.4f + 0.6f * met) * (1f + if (i < lit) 0.22f * beat else 0f)
                            rotate((1f - out) * 260f + (i % 3 - 1) * 9f, Offset.Zero) { scale(k, k, Offset.Zero) { lay(pieces[i % pieces.size], (if (i < lit) 1f else 0.5f) * minOf(1f, met * 4f) * here) } }
                        }
                    }
                }
                // three, two, one: sewn by a needle, filled with light, and lifted away
                if (left in 1..COUNT) {
                    val d = ((left + 999) / 1000).toInt(); val u = 1000 - (left - (d - 1) * 1000L)
                    val sew = if (still) 1f else inOut(span(u, 0, 400)); val full = if (still) 1f else span(u, 300, 470)
                    val go = if (still) 0f else span(u, 840, 1000)
                    val alpha = 1f - go; val line = lines[d - 1]
                    translate(c.x, c.y + (if (still) 0f else (1f - out3(span(u, 0, 400))) * n * 0.10f) - go * go * n * 0.35f) {
                        val k = if (still) 1f else 0.9f + 0.1f * out3(span(u, 0, 400)) + 0.12f * go
                        scale(k, k, Offset.Zero) {
                            if (full > 0f) { drawPath(digits[d - 1], light, full * alpha * 0.28f, Stroke(n * 0.13f, join = StrokeJoin.Round)); drawPath(digits[d - 1], light, full * alpha) }
                            if (full < 1f) {
                                part.rewind(); line.getSegment(0f, line.length * sew, part, true)
                                drawPath(part, light, 0.3f, Stroke(n * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                                drawPath(part, light, 1f, Stroke(n * 0.035f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                                if (sew < 1f) {
                                    val at = line.getPosition(line.length * sew); val t = line.getTangent(line.length * sew)
                                    val tip = at + t * (n * 0.30f)
                                    drawLine(light, at, tip, n * 0.045f, StrokeCap.Round); drawLine(dye.cloth, at + t * (n * 0.03f), at + t * (n * 0.08f), n * 0.016f, StrokeCap.Round)
                                }
                            }
                        }
                    }
                }
            }
        })

        // The players, who come together.
        b.people.forEachIndexed { i, p ->
            val s = if (i % 2 == 0) -1f else 1f
            val step = face + letters + 6.dp
            Column(
                Modifier.width(broad).height(step).graphicsLayer {
                    translationX = w.toPx() / 2 - size.width / 2 + s * (placeOf({ a, b -> scene(a, b) }, w.toPx(), face.toPx(), stands.toPx()) + away() * w.toPx() * 0.6f)
                    translationY = middle.toPx() + rowAt(i, b.people.size, step.toPx()) - size.height / 2
                    rotationZ = -s * 9f * (1f - scene(0.55f, 0.95f)); alpha = 1f - away()
                },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.size(face).clip(CircleShape).background(Ui.c.surface).border(3.dp, seatColor(p.seat), CircleShape), Alignment.Center) {
                    if (p.account == null) Mark(p.seat, face * 0.56f) else Avatar(p.account, p.name, p.picture, face - 8.dp)
                }
                Whole(p.name, Type.label.copy(textAlign = TextAlign.Center), Modifier.fillMaxWidth().padding(top = 3.dp), on, 0.55f)
            }
        }

        // The name of the game above, who begins below, each on a patch that is sewn over the seam.
        val over = (middle - maxOf(round, (face + letters + 6.dp) * rows / 2f) - 6.dp).coerceAtLeast(title + 8.dp)
        Box(Modifier.fillMaxWidth().height(over).padding(horizontal = 16.dp).graphicsLayer { val k = out3(scene(0.12f, 0.34f)); alpha = k * (1f - away()); translationY = (1f - k) * 16.dp.toPx() - away() * 60.dp.toPx() }, Alignment.Center) {
            val sign = over - title - 52.dp
            Column(Modifier.sewnOn(dye.cloth, on, if (low) 10.dp else 18.dp).padding(horizontal = if (low) 16.dp else 26.dp, vertical = if (sign >= 44.dp) 14.dp else if (low) 1.dp else 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (sign >= 44.dp) { Emblem(kind, min(sign, 104.dp), on, dye.cloth) { scene(0.16f, 0.72f) }; Spacer(Modifier.height(8.dp)) }
                Whole(gameName(kind), (if (low) Type.title else Type.display).within(over - 8.dp), Modifier, on, 0.5f)
            }
        }
        val under = (h - middle - round - 4.dp).coerceAtLeast(18.dp)
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(under).padding(horizontal = 16.dp).graphicsLayer { val k = scene(0.78f, 1f); alpha = k * (1f - away()) }, Alignment.Center) {
            Whole(b.first, (if (low) Type.label else Type.titleSmall).within(under - 8.dp), Modifier.sewnOn(dye.cloth, on, 10.dp).padding(horizontal = 14.dp, vertical = if (under < 40.dp) 1.dp else 8.dp), on, 0.5f)
        }
    }
}

/** In the middle, and never larger than a place so high can hold: with large letters and little height even one line would be cut off below. */
@Composable
private fun TextStyle.within(high: Dp): TextStyle {
    val most = with(LocalDensity.current) { (high / 1.3f).toSp() }
    return copy(textAlign = TextAlign.Center, lineHeight = 1.2.em, fontSize = if (fontSize.value > most.value) most else fontSize)
}

/** A patch of the same cloth with its hem, sewn over the seam so that the words on it are not cut in two. */
@Composable
private fun Modifier.sewnOn(cloth: Color, on: Color, round: Dp) = clip(RoundedCornerShape(round)).cloth(cloth).drawBehind {
    val e = 3.dp.toPx()
    drawRoundRect(on.copy(alpha = 0.55f), Offset(e, e), Size(size.width - 2 * e, size.height - 2 * e), CornerRadius(round.toPx() - e), Stroke(1.4f.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 5.dp.toPx()))))
}

/** So many pieces are in the ring. */
private const val RING = 12
/** The thread they are strung on, and with them the whole ring, in parts of the ring's own measure: as far as the pieces reach. */
private const val STRUNG = 1.18f
private const val ROUND = 1.42f

/** The threads of the seats on the cloth, light enough for every dye. */
private val threads = listOf(Color(0xFFFFD98E), Color(0xFFFFB3A1), Color(0xFFBFE8B5), Color(0xFFBBD9FF), Color(0xFFE9C6F2), Color(0xFFF1EEE7))

/** How far the row of the person [i] of [n] is from the middle: two beside each other, the next two below them. */
private fun rowAt(i: Int, n: Int, step: Float): Float { val side = if (i % 2 == 0) (n + 1) / 2 else n / 2; return (i / 2 - (side - 1) / 2f) * step }

/** How far a face is from the middle: it comes in faster and faster, both touch, and each is drawn back to its place beside the ring. */
private inline fun placeOf(scene: (Float, Float) -> Float, w: Float, face: Float, stands: Float): Float {
    val back = scene(0.72f, 0.96f)
    if (back > 0f) return mix(face * 0.52f, stands, if (back >= 1f) 1f else settle(back))
    return mix(w / 2 + face, face * 0.52f, scene(0.16f, 0.70f).pow(1.9f))
}

/** What each game is played with, small, about [r] from its middle to its edge; sewn once and then only moved. */
private fun piecesOf(kind: String, r: Float, dye: Color, on: Color): List<Swatch> {
    val room = Rect(-r * 1.6f, -r * 1.6f, r * 1.6f, r * 1.6f); val cream = CHALK; val dark = Color.Black.copy(alpha = 0.55f)
    fun one(sew: DrawScope.() -> Unit) = Swatch(room, sew = sew)
    val rim = r * 0.16f
    return when (kind) {
        // Homeward: the four signs that walk home
        "ludo" -> (0..3).map { s -> one { drawCircle(cream, r * 1.15f, Offset.Zero); seatShape(s, Offset.Zero, r * 0.72f, dye) } }
        // Beadfall: beads with the hole for their thread
        "beads" -> listOf(threads[0], threads[1], cream).map { x -> one { drawCircle(dark, r, Offset(0f, r * 0.12f)); drawCircle(x, r, Offset.Zero); drawCircle(dark, r * 0.30f, Offset.Zero); drawCircle(Color.White.copy(alpha = 0.6f), r * 0.18f, Offset(-r * 0.42f, -r * 0.42f)) } }
        // Rosewood: pale and dark coins, and the queen
        "carrom" -> listOf(Color(0xFFF0D9A8), Color(0xFF3A231A), Color(0xFFF0D9A8), Color(0xFFC8344B)).map { x -> one { drawCircle(dark, r, Offset(0f, r * 0.12f)); drawCircle(x, r, Offset.Zero); drawCircle(on.copy(alpha = 0.5f), r * 0.66f, Offset.Zero, style = Stroke(rim * 0.6f)); drawCircle(on.copy(alpha = 0.5f), r * 0.28f, Offset.Zero, style = Stroke(rim * 0.6f)) } }
        // Twofold: folded cloths, two and two alike
        "pairs" -> listOf(threads[0], threads[3], threads[2]).map { x -> one {
            drawRoundRect(x, Offset(-r, -r), Size(2 * r, 2 * r), CornerRadius(r * 0.22f))
            drawPath(Path().apply { moveTo(-r, -r); lineTo(r, -r); lineTo(-r, r); close() }, Color.Black.copy(alpha = 0.14f))
            drawLine(dark, Offset(-r * 0.8f, r * 0.8f), Offset(r * 0.8f, -r * 0.8f), rim * 0.5f)
        } }
        // Hemline: patches with their hem, and pins
        "boxes" -> listOf(threads[2], threads[0]).map { x -> one {
            drawRoundRect(x, Offset(-r, -r), Size(2 * r, 2 * r), CornerRadius(r * 0.12f))
            drawRoundRect(dark, Offset(-r * 0.76f, -r * 0.76f), Size(1.52f * r, 1.52f * r), CornerRadius(r * 0.1f), style = Stroke(rim * 0.7f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(r * 0.32f, r * 0.22f))))
        } } + one { drawLine(cream, Offset(0f, -r * 0.7f), Offset(0f, r * 1.2f), rim * 0.7f, StrokeCap.Round); drawCircle(threads[1], r * 0.42f, Offset(0f, -r * 0.8f)) }
        // Shades: cards, each with a sign
        "vannam" -> (0..3).map { s -> one {
            val card = Size(r * 1.5f, r * 2.1f)
            val face = listOf(Day.cards.red, Day.cards.blue, Day.cards.green, Day.cards.yellow)[s]
            drawRoundRect(face, Offset(-card.width / 2, -card.height / 2), card, CornerRadius(r * 0.24f))
            drawRoundRect(cream, Offset(-card.width / 2, -card.height / 2), card, CornerRadius(r * 0.24f), style = Stroke(rim * 0.7f))
            seatShape(listOf(3, 0, 2, 1)[s], Offset.Zero, r * 0.46f, if (s == 3) Day.cards.onYellow else cream)
        } }
        // Hushword: the three things a letter can be: in its place, in the word, not in it
        else -> listOf(cream, threads[0], Color.Transparent).map { x -> one {
            drawRoundRect(x, Offset(-r, -r), Size(2 * r, 2 * r), CornerRadius(r * 0.3f)); drawRoundRect(cream, Offset(-r, -r), Size(2 * r, 2 * r), CornerRadius(r * 0.3f), style = Stroke(rim))
            if (x == cream) { drawLine(dark, Offset(-r * 0.4f, 0f), Offset(r * 0.4f, 0f), rim, StrokeCap.Round); drawLine(dark, Offset(0f, -r * 0.4f), Offset(0f, r * 0.4f), rim, StrokeCap.Round) } else if (x != Color.Transparent) drawCircle(dark, r * 0.4f, Offset.Zero, style = Stroke(rim))
        } }
    }
}

/** A sound of the opening, [at] ms from its beginning. */
internal class Cue(val at: Long, val sound: Int, val rate: Float, val loud: Float, val tap: Tap?)

/** What is heard of an opening [total] ms long: the threads are drawn in and meet, three rising notes, and the chord on which the board is free. */
internal fun cuesOf(total: Long): List<Cue> {
    val lead = (total - COUNT).coerceAtLeast(0L)
    val met = (lead * 0.70f).toLong()
    return listOfNotNull(
        if (met >= 900) Cue(met - 900, R.raw.gather, 1f, 0.7f, null) else null,
        if (lead > 0) Cue(met, R.raw.meet, 1f, 0.85f, Tap.LOCK) else null,
        Cue(total - 3000, R.raw.count, 1f, 0.6f, Tap.PICK), Cue(total - 2000, R.raw.count, 1.122f, 0.7f, Tap.PICK), Cue(total - 1000, R.raw.count, 1.26f, 0.8f, Tap.PICK),
        Cue(total, R.raw.begin, 1f, 0.9f, Tap.START),
    ).filter { it.at >= 0 }
}

/** Under voices in a call everything is so much softer. */
internal const val IN_CALL = 0.4f

/** The sounds of the opening, loaded while the table still waits. Silent when the phone is; under the voices of a call they are soft. */
@Composable
internal fun BeginningSounds(b: Begin?) {
    val context = LocalContext.current; val life = LocalLifecycleOwner.current.lifecycle; val tap = haptics()
    val pool = remember { SoundPool.Builder().setMaxStreams(3).setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build() }
    val sound = remember { listOf(R.raw.gather, R.raw.meet, R.raw.count, R.raw.begin).associateWith { pool.load(context, it, 1) } }
    DisposableEffect(pool) { onDispose { pool.release() } }
    LaunchedEffect(b?.key) {
        for (x in cuesOf((b ?: return@LaunchedEffect).total)) {
            val wait = x.at - b.at()
            if (wait > 0) delay(wait) else if (wait < -120) continue // the page was opened in the middle: what is over is not heard any more
            if (!life.currentState.isAtLeast(Lifecycle.State.RESUMED)) continue
            val loud = x.loud * (if (b.quiet) IN_CALL else 1f) * Volume.effects(context)
            if (loud > 0 && context.getSystemService(AudioManager::class.java).ringerMode == AudioManager.RINGER_MODE_NORMAL) pool.play(sound.getValue(x.sound), loud, loud, 1, 0, x.rate)
            x.tap?.let { tap.play(it) }
        }
    }
}
