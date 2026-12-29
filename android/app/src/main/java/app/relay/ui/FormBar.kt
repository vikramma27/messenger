package app.relay.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

// ---- words that wear something: in a message, in the field, and the cord of beads that puts it on

/** Beside quoted lines their thread, beside the lines of a list a knot each, at [x] from the edge of the text. */
internal fun DrawScope.sideThread(r: TextLayoutResult, rows: List<Lined>, x: Float, color: Color) {
    val seen = r.getLineEnd(r.lineCount - 1)
    var i = 0
    while (i < rows.size && rows[i].from < seen) {
        val first = rows[i]; val top = r.getLineForOffset(first.from)
        if (first.dress == Dress.LIST) {
            drawCircle(color, 3.dp.toPx(), Offset(x, (r.getLineTop(top) + r.getLineBottom(top)) / 2)); i++; continue
        }
        while (i + 1 < rows.size && rows[i + 1].dress == Dress.QUOTE && rows[i + 1].from == rows[i].to + 1 && rows[i + 1].from < seen) i++ // lines quoted together hang on one thread
        val a = r.getLineTop(top) + 2.dp.toPx(); val z = r.getLineBottom(r.getLineForOffset(minOf(rows[i].to, seen).coerceAtLeast(1) - 1)) - 2.dp.toPx()
        val n = maxOf(1, ((z - a) / 11.dp.toPx()).toInt()); val step = (z - a) / n; val sway = 1.3.dp.toPx()
        drawPath(Path().apply { moveTo(x, a); for (k in 0 until n) quadraticTo(x + if (k % 2 == 0) sway * 2 else -sway * 2, a + step * (k + 0.5f), x, a + step * (k + 1)) }, color, style = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round))
        i++
    }
}

/** The field shows the words as they will look. The signs stay to be seen, but pale: what is typed is what is there. */
@Composable
internal fun rememberDressing(): OutputTransformation {
    val c = Ui.c; val dye = Ui.dye.solid
    return remember(c, dye) { Dressing(c.text3, dye, c.text2) }
}

private class Dressing(private val pale: Color, private val dye: Color, private val quiet: Color) : OutputTransformation {
    override fun TextFieldBuffer.transformOutput() {
        val t = toString()
        if (t.none { it in "*_~`>-" }) return
        for (w in worn(t, links(t).map { it.range }.toList())) {
            addStyle(w.dress.look!!, w.at.first + 1, w.at.last)
            addStyle(SpanStyle(pale), w.at.first, w.at.first + 1); addStyle(SpanStyle(pale), w.at.last, w.at.last + 1)
        }
        for (l in lined(t)) { addStyle(SpanStyle(dye, fontWeight = FontWeight.Bold), l.from, l.from + 1); if (l.dress == Dress.QUOTE) addStyle(SpanStyle(quiet), l.from + 2, l.to) }
    }
}

/** Puts [d] on the chosen words or takes it off. Says no when it cannot be. Only what really changes is written, so that the keyboard keeps its place. */
internal fun TextFieldState.dress(d: Dress): Boolean {
    val was = text.toString(); val sel = selection
    if (sel.collapsed) return false
    val x = dress(was, sel.min, sel.max, d) ?: return false
    var a = 0; while (a < was.length && a < x.text.length && was[a] == x.text[a]) a++
    var z = 0; while (z < was.length - a && z < x.text.length - a && was[was.length - 1 - z] == x.text[x.text.length - 1 - z]) z++
    edit { replace(a, was.length - z, x.text.substring(a, x.text.length - z)); selection = TextRange(x.from, x.to) }
    return true
}

/** On a keyboard with real keys: Ctrl and B, I. */
internal fun Modifier.dressKeys(state: TextFieldState): Modifier = onPreviewKeyEvent { e ->
    val d = if (!e.isCtrlPressed) null else when (e.key) { Key.B -> Dress.BOLD; Key.I -> Dress.ITALIC; else -> null }
    if (d == null || state.selection.collapsed) false else { if (e.type == KeyEventType.KeyDown) state.dress(d); true }
}

/**
 * Six beads on a cord over the keyboard, while words are chosen: what is worn already is a bead of ink. It comes when the choice has
 * come to rest, so that the field does not move under a finger that is still choosing.
 */
@Composable
internal fun FormBar(state: TextFieldState) {
    val a = LocalActs.current; val tap = haptics(); val still = Ui.still
    var on by remember { mutableStateOf(false) }
    LaunchedEffect(state) { snapshotFlow { state.selection }.collectLatest { s -> if (s.collapsed != on) return@collectLatest; delay(if (on) 120 else 220); on = !s.collapsed } } // a letter moves the cursor, and nothing here has to know
    AnimatedVisibility(on, enter = if (still) EnterTransition.None else expandVertically(Motion.soft()) + fadeIn(), exit = if (still) ExitTransition.None else shrinkVertically(Motion.soft()) + fadeOut()) {
        val text = state.text.toString(); val sel = state.selection
        val worn = remember(text, sel) { if (sel.collapsed) emptySet() else wears(text, sel.min, sel.max) }
        val pluck = rememberPluck(); val scope = rememberCoroutineScope(); val dye = Ui.dye.solid
        Box(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 6.dp), Alignment.Center) {
            Row(Modifier.widthIn(max = 420.dp).fillMaxWidth().drawBehind {
                val y = size.height / 2; val far = 10.dp.toPx()
                val line = Path().apply { moveTo(-far, y); if (pluck.still) lineTo(size.width + far, y) else for (i in 0..32) { val u = i / 32f; lineTo(-far + (size.width + 2 * far) * u, y + 7.dp.toPx() * pluck.at(u)) } }
                cord(line, dye, 5.dp.toPx(), false)
            }, Arrangement.SpaceBetween, Alignment.CenterVertically) {
                for (d in Dress.entries) Bead(d, d in worn) {
                    if (state.dress(d)) { tap.play(Tap.PICK); if (!still) scope.launch { pluck.go() } }
                    else { tap.play(Tap.ERROR); a.say(if (state.text.contains(d.sign)) "“${d.sign.trim()}” stands in these words already, so they cannot be shown like this." else "These words cannot be shown like this.") }
                }
            }
        }
    }
}

@Composable
private fun Bead(d: Dress, on: Boolean, onChange: () -> Unit) {
    val c = Ui.c; val ink = if (on) c.onInk else c.text
    val u by animateFloatAsState(if (on) 1f else 0.9f, if (Ui.still) snap() else Motion.snappy(), label = "bead")
    Box(Modifier.size(48.dp).clip(Shape.full).toggleable(on, role = Role.Checkbox) { onChange() }.semantics { contentDescription = d.label }, Alignment.Center) {
        Box(Modifier.size(40.dp).graphicsLayer { scaleX = u; scaleY = u }.clip(Shape.full).background(if (on) c.ink else c.surface).border(1.2.dp, if (on) c.ink else c.lineStrong, Shape.full).clearAndSetSemantics { }, Alignment.Center) {
            val high = with(LocalDensity.current) { (if (d == Dress.CODE) 13 else 18).dp.toSp() } // a sign, not a word: it stays as large as its bead
            when (d) {
                Dress.QUOTE -> Canvas(Modifier.size(18.dp)) {
                    val w = 2.dp.toPx(); val x = 2.dp.toPx()
                    drawPath(Path().apply { moveTo(x, size.height * 0.08f); quadraticTo(x + 2 * w, size.height * 0.3f, x, size.height * 0.5f); quadraticTo(x - 2 * w, size.height * 0.7f, x, size.height * 0.92f) }, ink, style = Stroke(w, cap = StrokeCap.Round))
                    for ((y, l) in listOf(0.2f to 1f, 0.5f to 0.86f, 0.8f to 0.6f)) drawLine(ink, Offset(size.width * 0.4f, size.height * y), Offset(size.width * (0.4f + 0.6f * l), size.height * y), w, StrokeCap.Round)
                }
                Dress.LIST -> Canvas(Modifier.size(18.dp)) {
                    val w = 2.dp.toPx()
                    for ((y, l) in listOf(0.2f to 1f, 0.5f to 0.7f, 0.8f to 0.9f)) { drawCircle(ink, 2.1.dp.toPx(), Offset(2.2.dp.toPx(), size.height * y)); drawLine(ink, Offset(size.width * 0.4f, size.height * y), Offset(size.width * (0.4f + 0.6f * l), size.height * y), w, StrokeCap.Round) }
                }
                else -> Text(when (d) { Dress.BOLD -> "B"; Dress.ITALIC -> "I"; Dress.STRUCK -> "S"; else -> "</>" }, color = ink, style = Type.titleSmall.copy(fontSize = high, lineHeight = high, fontWeight = if (d == Dress.BOLD) FontWeight.Black else FontWeight.Medium).merge(d.look!!.let { if (d == Dress.BOLD) SpanStyle() else it }), maxLines = 1, softWrap = false)
            }
        }
    }
}
