package app.relay.worlds

import android.net.Uri
import androidx.compose.ui.graphics.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.ChatItem
import app.relay.core.FileState
import app.relay.core.KnotInside
import app.relay.core.KnotIs
import app.relay.core.ThreadBook
import app.relay.ui.Btn
import app.relay.ui.Button
import app.relay.ui.ChainPicture
import app.relay.ui.Day
import app.relay.ui.Dye
import app.relay.ui.Dyed
import app.relay.ui.HEM_ROOM
import app.relay.ui.Hall
import app.relay.ui.LocalActs
import app.relay.ui.LocalNav
import app.relay.ui.Outside
import app.relay.ui.Page
import app.relay.ui.Say
import app.relay.ui.Shape
import app.relay.ui.Taken
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.cord
import app.relay.ui.day
import app.relay.ui.decode
import app.relay.ui.forText
import app.relay.ui.oneColumn
import app.relay.ui.safeBottom
import app.relay.ui.shown
import app.relay.ui.wordLabel
import app.relay.work.ShareProvider
import java.io.ByteArrayInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Everything that was opened, one below the other, and a picture of it. */
@Composable
internal fun KeepPage(b: ThreadBook, item: ChatItem?, onBack: () -> Unit) {
    val a = LocalActs.current; val nav = LocalNav.current; val c = LocalContext.current; val e = a.engine; val me = e.me.collectAsStateWithLifecycle().value?.id.orEmpty(); val self = b.chat == me; val m = rememberTextMeasurer(0); val tight = rememberTight(); var busy by remember { mutableStateOf(false) }
    val rows by remember(b.id) { e.threads.rowsFlow(b.chat, b.id) }.collectAsStateWithLifecycle(emptyMap()); val said by remember(b.id) { e.threads.saidFlow(b.chat, b.id) }.collectAsStateWithLifecycle(emptyMap())
    val now = rememberHour(b); val open = b.knots.keys.filter { n -> val k = b.knots.getValue(n); rows[n]?.inside != null && (k.opened > 0 || k.by == me && !self && b.times[n] <= now) }.sorted()
    val names = rememberNames(remember(b.knots, said) { b.knots.values.map { it.by }.toSet() + said.values.flatten().map { it.who } })
    fun go(what: suspend (ByteArray) -> Unit) { if (busy) return; busy = true; a.run { try { what(withContext(Dispatchers.Default) {
        val pieces = open.map { n -> val x = rows.getValue(n).inside!!; val f = e.tx { files(b.knots.getValue(n).part) }.firstOrNull(); KeepPicture.Piece(day(a.wall(b.times[n])), x, if (x.kind == KnotInside.PICTURE && f?.state == FileState.READY) runCatching { decode({ e.media.open(f) }, 900)?.asImageBitmap() }.getOrNull() else null, f?.millis ?: 0) }
        ChainPicture.jpeg(KeepPicture.draw(b.title, pieces, m, Type.headline, Type.body, b.looks().day))
    }) } finally { busy = false } } }
    Dyed(b.looks().color) { Hall("Look back", b.looks().icon, b.looks().color, onBack, note = item?.let { if (self) "For yourself" else "With ${it.shown}" }) {
        if (open.isEmpty()) { Say("No knot is open yet. What you open is kept here.", Type.body, Modifier.padding(20.dp).padding(top = HEM_ROOM), Ui.c.text2); return@Hall }
        val send = @Composable {
            Say("The picture shows what was in the knots, without names and answers.", Type.caption, color = Ui.c.text2)
            Button("Send the picture to a chat", Modifier.fillMaxWidth(), busy = busy, icon = R.drawable.ic_forward) { go { j -> val u = withContext(Dispatchers.IO) { Uri.fromFile(Taken.fresh(c, video = false, vault = false).also { it.writeBytes(j) }) }; nav.go(Page.Share(Outside.keep("", listOf(u)))) } }
            Button("Share it with another app", Modifier.fillMaxWidth(), Btn.TONAL, enabled = !busy, icon = R.drawable.ic_share) { go { j -> ShareProvider.send(c, listOf(Triple("countdown.jpg", "image/jpeg") { ByteArrayInputStream(j) })) } }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().oneColumn(), contentPadding = PaddingValues(top = HEM_ROOM, bottom = 16.dp)) {
            item("head") { Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 18.dp), Arrangement.spacedBy(4.dp)) { Say(b.title, Type.headline, Modifier.semantics { heading() }); Say("${open.size} of ${b.knots.size} knots are open", Type.bodySmall, color = Ui.c.text2) } }
            items(open, { it }) { n -> val k = b.knots.getValue(n)
                Box(Modifier.fillMaxWidth().onCord(n, n == open.last(), KnotIs.OPEN, Ui.dye.solid, Ui.dye.solid, Ui.c.bg, true)) { Column(Modifier.fillMaxWidth().padding(start = KNOT_ROOM, end = 16.dp, bottom = 12.dp).clip(Shape.l).background(Ui.c.surface).border(1.dp, Ui.c.line, Shape.l).padding(14.dp), Arrangement.spacedBy(8.dp)) {
                    Say(day(a.wall(b.times[n])) + (if (self) "" else ", from ${names[k.by].orEmpty()}"), Type.caption, color = Ui.c.text2); InsideView(b, n, k, rows.getValue(n).inside!!, said[n].orEmpty(), me, names, answers = false)
                } }
            }
            if (tight) item("send") { Column(Modifier.padding(horizontal = 16.dp).padding(top = 16.dp).safeBottom(), Arrangement.spacedBy(8.dp)) { send() } }
        }
        if (!tight) Column(Modifier.oneColumn().padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 12.dp).safeBottom(), Arrangement.spacedBy(8.dp)) { send() }
    } }
}

/** The picture of a countdown: its cord from top to bottom, and beside each knot what was in it. */
internal object KeepPicture {
    class Piece(val day: String, val inside: KnotInside, val image: ImageBitmap?, val millis: Long)
    private const val W = 1080f; private const val MOST = 5_400f; private const val EDGE = 64f; private const val LEFT = 168f; private const val PAD = 34f; private const val GAP = 34f
    private class Laid(val day: TextLayoutResult, val text: TextLayoutResult?, val image: ImageBitmap?, val wide: Float, val high: Float) { val all get() = 2 * PAD + day.size.height + (text?.let { it.size.height + 14f } ?: 0f) + (if (image != null) high + 18f else 0f) }

    private fun lay(p: Piece, m: TextMeasurer, style: TextStyle, k: Float): Laid {
        val room = (W - LEFT - EDGE - 2 * PAD).toInt(); fun text(t: String, size: Float, lines: Int) = m.measure(t, style.copy(fontSize = (size * k).sp, lineHeight = (size * 1.35f * k).sp).forText(t), TextOverflow.Ellipsis, maxLines = lines, constraints = Constraints(maxWidth = room), density = Density(1f))
        val x = p.inside; val words = listOfNotNull(x.text.takeIf { it.isNotEmpty() }, x.options.takeIf { it.isNotEmpty() }?.joinToString("\n") { "· $it" }, if (x.kind == KnotInside.VOICE) "A voice, %d:%02d".format(p.millis / 60_000, p.millis / 1000 % 60) else null, if (x.kind == KnotInside.PICTURE && p.image == null) "A picture" else null).joinToString("\n")
        val i = p.image; val s = if (i == null) 0f else minOf(room.toFloat() / i.width, 620f * k / i.height)
        return Laid(text(p.day, 27f, 1), words.takeIf { it.isNotEmpty() }?.let { text(it, if (it.length <= 90) 42f else 34f, 14) }, i, (i?.width ?: 0) * s, (i?.height ?: 0) * s)
    }

    /** Large where there is little, smaller where there is much; what still does not fit is counted at the foot. */
    fun draw(title: String, all: List<Piece>, m: TextMeasurer, head: TextStyle, style: TextStyle, dye: Dye): ImageBitmap {
        val name = m.measure(title, head.copy(fontSize = 60.sp, lineHeight = 72.sp, color = dye.onCloth).forText(title), TextOverflow.Ellipsis, maxLines = 3, constraints = Constraints(maxWidth = (W - 2 * EDGE).toInt()), density = Density(1f)); val top = 72f + name.size.height + 56f
        var k = 1.15f; var l = all.map { lay(it, m, style, k) }; fun high() = top + l.sumOf { (it.all + GAP).toDouble() }.toFloat() + EDGE
        while (high() > MOST && k > 0.62f) { k *= 0.9f; l = all.map { lay(it, m, style, k) } }
        var left = 0; while (high() + 60f > MOST && l.size > 1) { l = l.dropLast(1); left++ }
        val more = if (left == 0) null else m.measure("and $left more", style.copy(fontSize = 32.sp, color = dye.onCloth), density = Density(1f)); val h = (high() + if (more != null) 60f else 0f).coerceAtLeast(1080f)
        return ImageBitmap(W.toInt(), h.toInt()).also { b -> CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(b), Size(W, h)) {
            drawRect(dye.cloth); drawText(name, topLeft = Offset(EDGE, 72f)); val x = LEFT / 2; var y = top
            val at = l.map { p -> (y + PAD + p.day.size.height / 2f).also { y += p.all + GAP } }
            val path = Path().apply { moveTo(x + 12f, top - 40f); at.forEachIndexed { i, t -> val from = if (i == 0) top - 40f else at[i - 1]; val s = if (i % 2 == 0) 26f else -26f; cubicTo(x + s, from + (t - from) * 0.35f, x + s, from + (t - from) * 0.65f, x, t) }; lineTo(x + 8f, at.last() + 70f) }
            cord(path, dye.onCloth, 11f, shadow = false); y = top
            l.forEachIndexed { i, p ->
                tied(Offset(x, at[i]), KnotIs.OPEN, dye.onCloth, dye.onCloth, dye.cloth, 23f); val o = Offset(LEFT, y); wordLabel(Rect(o, Size(W - LEFT - EDGE, p.all)), Day.surface, dye.solid, 2.2f)
                drawText(p.day, Day.text2, o + Offset(PAD, PAD)); var t = y + PAD + p.day.size.height + 14f; p.image?.let { drawImage(it, dstOffset = IntOffset((LEFT + PAD).toInt(), t.toInt()), dstSize = IntSize(p.wide.toInt().coerceAtLeast(1), p.high.toInt().coerceAtLeast(1))); t += p.high + 18f }; p.text?.let { drawText(it, Day.text, Offset(LEFT + PAD, t)) }; y += p.all + GAP
            }
            more?.let { drawText(it, topLeft = Offset(LEFT, y)) }
        } }
    }
}
