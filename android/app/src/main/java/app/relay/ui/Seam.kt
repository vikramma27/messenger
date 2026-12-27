package app.relay.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Words in which something was found: a seam in the colour [thread] runs below each of the places [at], stitch by stitch, and goes on in the next
 * line where a word breaks. What marks the letters themselves is in [text] already.
 */
@Composable
internal fun Seamed(text: AnnotatedString, at: List<IntRange>, thread: Color, style: TextStyle, color: Color, modifier: Modifier = Modifier, lines: Int = Int.MAX_VALUE) {
    var laid by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(text, modifier.drawWithCache {
        val stitch = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))
        val runs = laid?.takeIf { it.layoutInput.text.text == text.text }?.let { l -> at.flatMap { l.under(it) } }.orEmpty()
        onDrawWithContent {
            drawContent()
            for ((from, to) in runs) drawLine(thread, from, to, 2.dp.toPx(), StrokeCap.Round, stitch)
        }
    }, color = color, style = style, maxLines = lines, overflow = TextOverflow.Ellipsis, onTextLayout = { laid = it })
}

/** Where a line below the letters [r] runs: one piece in each line of the text they stand in, as far as they are seen. */
private fun TextLayoutResult.under(r: IntRange): List<Pair<Offset, Offset>> {
    val last = lineCount - 1; if (last < 0 || r.isEmpty()) return emptyList()
    val seen = getLineEnd(last, visibleEnd = true)
    return (r.first..minOf(r.last, seen - 1)).groupBy { getLineForOffset(it) }.mapNotNull { (line, some) ->
        val boxes = some.map { getBoundingBox(it) }.filter { it.width > 0f }; if (boxes.isEmpty()) return@mapNotNull null
        val y = minOf(getLineBaseline(line) + (getLineBottom(line) - getLineBaseline(line)) * 0.62f, size.height - 1f)
        Offset(boxes.minOf { it.left } + 1f, y) to Offset(boxes.maxOf { it.right } - 1f, y)
    }
}
