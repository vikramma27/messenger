package app.relay.games

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import app.relay.core.Room as Table
import app.relay.ui.Shape
import app.relay.ui.Tap
import app.relay.ui.Ui
import app.relay.ui.haptics
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// Live at the table: the other person is really sitting there. Their marker lives while they have the table open and dims
// when they leave; their hand shows before their move does (a bead swinging over a thread, a die shaking, a card rising in
// their fan, blank tiles in their row), and a cheer can fly over the table. Everything here is a decoration on a table that
// is complete without it: no signal, no change. Signals older than two seconds are ignored.

// GamePage gives these from Room.here and graph.tables.live, and tells through graph.tables.tell.
// [Sign.at] is the time the sign arrived here, by [app.relay.core.mono].

/** What a person's hand is doing now: "aim", "shake", "hold", "typing" or "cheer", with its number and when it came. */
class Sign(val what: String, val value: Int, val at: Long)

/** The latest sign of each seat at this table. The page gives it from the service; nothing given, nothing shown. */
val LocalSigns = compositionLocalOf<Map<Int, Sign>> { emptyMap() }

/** The seats whose person has this table open right now; null when the service does not say, and then nobody dims. */
val LocalHere = compositionLocalOf<List<Int>?> { null }

/** What the others at a table of four words are typing now, by seat (see [Draft]); empty when nobody types or the connection is away. */
val LocalDrafts = compositionLocalOf<Map<Int, Int>> { emptyMap() }

/**
 * Letters on their way at a table of four words: which of the words ([cloth]), and what is typed so far. They travel as one number: the
 * cloth, then digits of base 27, 0 for a place without a letter. There are five digits where every word has five letters, else six ([placesOf]).
 */
data class Draft(val cloth: Int, val word: String) {
    val number: Int get() = digits(5)
    fun digits(places: Int): Int = word.padEnd(places, '`').take(places).fold(cloth) { n, ch -> n * 27 + (ch - '`') }

    companion object {
        fun of(number: Int, places: Int = 5): Draft? {
            var n = number
            val word = CharArray(places)
            for (i in places - 1 downTo 0) { word[i] = '`' + n.mod(27); n = n.floorDiv(27) }
            return if (number < 0 || n > 3) null else Draft(n, String(word).takeWhile { it != '`' })
        }
        /** So many digits a word has in the signal of a game whose words have [sizes] letters. */
        fun placesOf(sizes: List<Int>) = if (sizes.all { it == 5 }) 5 else 6
    }
}

/** Who is at the table: the people who have it open, as the service says, and the computer players, which never leave it. */
internal fun atTable(t: Table): List<Int> = t.here + t.seats.orEmpty().indices.filter { t.seats.orEmpty()[it].bot }

/** Tells the others what my hand is doing. */
val LocalTell = compositionLocalOf<(String, Int) -> Unit> { { _, _ -> } }

/** My own cheer, shown at once before the service has carried it; given by the stage. */
internal val LocalMyCheer = compositionLocalOf<MutableState<Sign?>?> { null }

const val SIGN_LIFE = 2000L

/** This phone's time for signs: [Sign.at] is measured on it. */
fun signNow(): Long = app.relay.core.mono()

/** The sign of [seat] if it is of kind [what] and younger than two seconds; it goes by itself when it grows old. */
@Composable
fun signOf(seat: Int, what: String): Sign? {
    val s = LocalSigns.current[seat]?.takeIf { it.what == what } ?: return null
    var alive by remember(s) { mutableStateOf(signNow() - s.at < SIGN_LIFE) }
    LaunchedEffect(s) {
        val left = SIGN_LIFE - (signNow() - s.at)
        if (left > 0) { delay(left); alive = false }
    }
    return if (alive) s else null
}

/** Whether the person at [seat] has left the table's screen (known only when the service says who is here). */
@Composable
fun isAway(seat: Int): Boolean = LocalHere.current?.let { seat >= 0 && seat !in it } ?: false

/** Sends [value] as [what] each time it changes while [on]; never the first value, which nobody did. */
@Composable
fun TellOnChange(what: String, value: Int, on: Boolean) {
    val tell = LocalTell.current
    val last = remember { intArrayOf(value) }
    LaunchedEffect(value, on) {
        if (on && value != last[0]) tell(what, value)
        last[0] = value
    }
}

// ---- cheers: a few drawings of our own, thrown over the table

/** The cheers, in order of their number: a knot (well played), a spark (nice), a wave (hello), a loose end (oh no). */
val cheerWords = listOf("Well played", "Nice", "Hello", "Oh no")

/** Draws cheer [k] in a square of side [s] at [o] (top left), in [ink] with [dye]. */
fun DrawScope.cheer(k: Int, o: Offset, s: Float, ink: Color, dye: Color) {
    val w = s * 0.09f
    val c = o + Offset(s / 2, s / 2)
    when (k) {
        0 -> { // a knot: two loops crossing
            val p = Path().apply {
                moveTo(o.x + s * 0.12f, c.y + s * 0.18f)
                cubicTo(o.x + s * 0.35f, o.y + s * 0.05f, o.x + s * 0.75f, o.y + s * 0.2f, c.x, c.y)
                cubicTo(o.x + s * 0.25f, o.y + s * 0.8f, o.x + s * 0.65f, o.y + s * 0.95f, o.x + s * 0.88f, c.y - s * 0.18f)
            }
            drawPath(p, dye, style = Stroke(w * 1.4f, cap = StrokeCap.Round))
            drawCircle(ink, w * 1.1f, c)
        }
        1 -> { // a spark: four rays and a dot
            for (i in 0 until 8) {
                val a = i * PI.toFloat() / 4; val r0 = s * 0.12f; val r1 = if (i % 2 == 0) s * 0.42f else s * 0.26f
                drawLine(if (i % 2 == 0) dye else ink, c + Offset(cos(a) * r0, sin(a) * r0), c + Offset(cos(a) * r1, sin(a) * r1), w, StrokeCap.Round)
            }
            drawCircle(dye, w, c)
        }
        2 -> { // a wave of thread
            val p = Path().apply {
                moveTo(o.x + s * 0.1f, c.y)
                for (i in 1..3) { val x = o.x + s * (0.1f + 0.267f * i); quadraticTo(x - s * 0.133f, c.y + (if (i % 2 == 1) -s * 0.3f else s * 0.3f), x, c.y) }
            }
            drawPath(p, dye, style = Stroke(w * 1.3f, cap = StrokeCap.Round))
        }
        else -> { // a loose end, frayed
            drawLine(dye, Offset(o.x + s * 0.12f, c.y + s * 0.2f), c, w * 1.3f, StrokeCap.Round)
            for (i in -1..1) drawLine(ink, c, c + Offset(s * 0.32f, s * (0.12f * i - 0.1f)), w * 0.7f, StrokeCap.Round)
        }
    }
}

/** The cheer button at the start of the status room: a small knot; a tap opens the four drawings above it. */
@Composable
internal fun CheerKey(modifier: Modifier) {
    if (LocalHere.current == null) return // nobody to cheer to: the service does not carry signs
    val c = Ui.c
    val tell = LocalTell.current
    val mine = LocalMyCheer.current
    val tap = haptics()
    var open by remember { mutableStateOf(false) }
    Box(modifier.clickable(role = Role.Button, onClickLabel = "Cheer") { open = !open }.semantics { contentDescription = "Cheer" }, Alignment.Center) {
        Canvas(Modifier.size(22.dp)) { cheer(0, Offset.Zero, size.width, c.text2, c.text2) }
        if (open) Popup(Alignment.BottomStart, offset = androidx.compose.ui.unit.IntOffset(0, -120), onDismissRequest = { open = false }) {
            Row(Modifier.clip(Shape.l).background(c.surface).border(1.dp, c.line, Shape.l).padding(6.dp), Arrangement.spacedBy(4.dp)) {
                for (k in cheerWords.indices) Canvas(
                    Modifier.size(44.dp).clip(Shape.m).clickable { open = false; tap.play(Tap.PICK); tell("cheer", k); mine?.value = Sign("cheer", k, signNow()) }
                        .clearAndSetSemantics { contentDescription = cheerWords[k]; role = Role.Button; onClick { open = false; tell("cheer", k); mine?.value = Sign("cheer", k, signNow()); true } },
                ) { cheer(k, Offset(size.width * 0.15f, size.height * 0.15f), size.width * 0.7f, c.text, c.ink) }
            }
        }
    }
}

/**
 * Cheers in flight: each one rises from its side of the top of the stage, arcs over the seats and fades, never over the
 * board's middle. Mine from the left, the others' from the right. Drawn only while one flies.
 */
@Composable
internal fun Cheers(seats: List<Int>, me: Int, names: (Int) -> String) {
    val c = Ui.c
    val still = Ui.still
    val mine = LocalMyCheer.current
    val flying = buildList {
        mine?.value?.let { add(me to it) }
        for (s in seats) if (s != me) signOf(s, "cheer")?.let { add(s to it) }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = maxWidth
        for ((seat, sign) in flying) key(seat, sign) {
            val k = remember { Animatable(0f) }
            LaunchedEffect(Unit) { if (still) { k.snapTo(0.5f); delay(1600); k.snapTo(1f) } else k.animateTo(1f, tween(1600, easing = LinearEasing)) }
            val left = seat == me
            val dye = seatColor(seat)
            Box(
                Modifier.offset(if (left) 12.dp else width - 64.dp, 4.dp).size(52.dp)
                    .graphicsLayer {
                        val t = k.value
                        val arc = sin(PI.toFloat() * t)
                        translationX = (if (left) 1f else -1f) * 40.dp.toPx() * t
                        translationY = 30.dp.toPx() * (1f - arc) - 10.dp.toPx()
                        rotationZ = (if (left) 1f else -1f) * 12f * (t - 0.5f)
                        alpha = if (t >= 1f) 0f else (minOf(1f, t * 6f) * minOf(1f, (1f - t) * 4f))
                        scaleX = 0.7f + 0.3f * arc; scaleY = scaleX
                    }
                    .clip(Shape.full).background(c.surface.copy(alpha = 0.94f)).border(1.5.dp, dye, Shape.full)
                    .semantics { contentDescription = "${names(seat)}: ${cheerWords.getOrElse(sign.value) { "Cheer" }}" },
            ) {
                Canvas(Modifier.fillMaxSize().padding(10.dp)) { cheer(sign.value, Offset.Zero, size.width, c.text, dye) }
            }
        }
    }
}
