package app.relay.games

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.relay.core.Room as Table
import app.relay.ui.Avatar
import app.relay.ui.Dye
import app.relay.ui.Motion
import app.relay.ui.Say
import app.relay.ui.Shape
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.Whole
import app.relay.ui.cord
import app.relay.ui.knot

// The seats of a table before it starts: every seat is a tag that hangs from the hem of the cloth above. On a taken one stand a face, a name and one word;
// a free one is only sketched, with the outline of the sign that whoever comes will have. Whoever sits down swings in on their tag.

/** What a cloth throws on the page along its own hem: by day its shadow, at night the light of its dye. */
@Composable
internal fun Modifier.casts(shape: androidx.compose.ui.graphics.Shape, dye: Dye, strength: () -> Float = { 1f }): Modifier {
    val night = Ui.c.dark
    return drawWithCache {
        val edge = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
        val far = (if (night) 28.dp else 16.dp).toPx(); val ink = if (night) dye.solid else Color.Black; val most = if (night) 0.24f else 0.20f; val steps = 18
        val under = 32.dp.toPx(); val soft = 14.dp.toPx() // what lies further up is behind the cloth; it gets narrower on its way down, so that it ends softly to both sides
        fun left(k: Int) = (1f - k / steps.toFloat()).let { it * it }
        onDrawBehind {
            val s = strength(); if (s <= 0f || size.width <= 2 * soft) return@onDrawBehind
            clipRect(0f, size.height - under, size.width, size.height + 2 * far) {
                for (k in 1..steps) withTransform({ translate(0f, far * k / steps); scale(1f - 2 * soft * k / steps / size.width, 1f, Offset(size.width / 2, 0f)) }) { drawPath(edge, ink, most * s * (left(k - 1) - left(k))) }
            }
        }
    }
}

/** A tag: its two upper corners are cut off, and the hole for the thread is between them. */
private object TagShape : androidx.compose.ui.graphics.Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val cut = 13f * density.density; val r = 12f * density.density; val w = size.width; val h = size.height
        return Outline.Generic(Path().apply {
            moveTo(cut, 0f); lineTo(w - cut, 0f); lineTo(w, cut); lineTo(w, h - r); quadraticTo(w, h, w - r, h); lineTo(r, h); quadraticTo(0f, h, 0f, h - r); lineTo(0f, cut); close()
        })
    }
}

private val EYELET = 9.dp // from the upper edge of a tag to the middle of its hole
private val FACE = 40.dp
private val LEAD = 14.dp // so much of the thread is seen between its row and the tag

/**
 * All seats, up to four in a row on the smallest phone. [hem]: how far above this place the cloth ends from which the first row hangs; a second row hangs from a cord of its own.
 * [pictures]: the photo of whoever sits there, if they have one.
 */
@Composable
internal fun Tags(t: Table, names: List<String>, pictures: List<String?>, hem: Dp, busy: Boolean, onRemove: (Int) -> Unit) {
    val seats = t.seats.orEmpty(); val host = t.you >= 0 && t.you == t.host; val c = Ui.c; val yarn = gameDye(t.kind).solid
    // Who sat here before this page was opened does not come in again; who takes a seat that became free does.
    val here = remember { intArrayOf(seats.size) }
    SideEffect { here[0] = minOf(here[0], seats.size) }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Alignment.TopCenter) {
        val many = t.maxSeats.coerceAtLeast(1)
        val row = if (many <= 4 || maxWidth >= 72.dp * many) many else 3
        val wide = (maxWidth / row).coerceAtMost(104.dp)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            (0 until many).chunked(row).forEachIndexed { r, places ->
                val own = r > 0
                Row(Modifier.then(if (own) Modifier.padding(top = 10.dp).drawBehind {
                    val out = 10.dp.toPx(); val y = 2.dp.toPx(); cord(Path().apply { moveTo(-out, y); quadraticTo(size.width / 2, y + 5.dp.toPx(), size.width + out, y) }, yarn, 3.dp.toPx())
                } else Modifier)) {
                    for (i in places) Column(Modifier.width(wide), horizontalAlignment = Alignment.CenterHorizontally) {
                        val from = if (own) 3.dp else -hem
                        if (i >= seats.size) Free(i, from, yarn)
                        else {
                            Taken(i, nameAt(names, i), t.presence(i).ifEmpty { if (t.gathers && !seats[i].bot && i != t.you && i !in t.here) "Not here yet" else if (i == t.host) "Host" else if (seats[i].bot) "Computer" else "Here" }, if (seats[i].bot) null else seats[i].account, pictures.getOrNull(i), from, yarn, i < here[0])
                            if (host && seats[i].bot) Box(
                                Modifier.fillMaxWidth().height(48.dp).clip(Shape.s).clickable(enabled = !busy, role = Role.Button, onClickLabel = "Remove ${nameAt(names, i)}") { onRemove(i) }.padding(horizontal = 4.dp), Alignment.Center,
                            ) { Whole("Remove", Type.label.copy(textAlign = TextAlign.Center, textDecoration = TextDecoration.Underline), Modifier.fillMaxWidth(), if (busy) c.text3 else c.text) }
                        }
                    }
                }
            }
            val open = many - seats.size
            if (open > 0) Column(Modifier.fillMaxWidth().padding(top = 12.dp).semantics(mergeDescendants = true) { }, horizontalAlignment = Alignment.CenterHorizontally) {
                Say(if (open == 1) "1 open seat" else "$open open seats", Type.label, color = c.text)
                Say("Waiting for someone to join", Type.bodySmall, color = c.text2, align = TextAlign.Center)
            }
        }
    }
}

/** How high a tag is: a face, a name and a word below each other. */
@Composable
private fun tagHigh() = with(LocalDensity.current) { 18.dp + FACE + 6.dp + 20.sp.toDp() + 18.sp.toDp() + 8.dp }

/** The thread from the hem, or from the cord, to the hole. */
private fun DrawScope.hangs(from: Dp, color: Color, tied: Boolean, ground: Color) {
    val x = size.width / 2; val top = Offset(x, from.toPx()); val hole = Offset(x, (LEAD + EYELET).toPx())
    drawLine(color, top, hole, 2.2f.dp.toPx(), StrokeCap.Round, if (tied) null else PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 5.dp.toPx())))
    if (tied) knot(hole, color, ground, 3.2f.dp.toPx(), ring = 1.6f.dp.toPx()) else drawCircle(color, 3.2f.dp.toPx(), hole, style = Stroke(1.6f.dp.toPx()))
}

@Composable
private fun Taken(seat: Int, name: String, word: String, account: String?, picture: String?, from: Dp, yarn: Color, seated: Boolean) {
    val c = Ui.c; val still = Ui.still; val ink = seatColor(seat); val high = tagHigh()
    val sat = remember { Animatable(if (still || seated) 1f else 0f) }
    LaunchedEffect(Unit) { if (sat.value < 1f) sat.animateTo(1f, Motion.tie()) }
    Box(Modifier.fillMaxWidth().height(LEAD + high).graphicsLayer {
        val k = sat.value; transformOrigin = TransformOrigin(0.5f, 0f); rotationZ = (1f - k) * if (seat % 2 == 0) 22f else -22f; translationY = -(1f - k).coerceAtLeast(0f) * 18.dp.toPx(); alpha = (k * 1.6f).coerceIn(0f, 1f)
        compositingStrategy = CompositingStrategy.ModulateAlpha // the thread reaches out of its place, and an own layer would cut it off
    }.drawWithCache { onDrawWithContent { drawContent(); hangs(from, yarn, true, c.surface) } }) {
        Column(
            Modifier.padding(start = 3.dp, end = 3.dp, top = LEAD).fillMaxWidth().height(high).clip(TagShape).background(c.surface).border(1.6f.dp, ink, TagShape).padding(start = 5.dp, end = 5.dp, top = 18.dp).semantics(mergeDescendants = true) { },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (account == null) Box(Modifier.size(FACE).clip(Shape.full).background(c.surface2), Alignment.Center) { Mark(seat, 26.dp) }
            else Box(Modifier.size(FACE)) {
                Avatar(account, name, picture, FACE)
                Box(Modifier.align(Alignment.BottomEnd).size(18.dp).clip(Shape.full).background(c.surface), Alignment.Center) { Mark(seat, 15.dp) }
            }
            Whole(name, Type.label.copy(textAlign = TextAlign.Center), Modifier.padding(top = 5.dp).fillMaxWidth(), c.text, 0.55f)
            Whole(word, Type.caption.copy(textAlign = TextAlign.Center), Modifier.fillMaxWidth(), c.text2, 0.6f)
        }
    }
}

/** A free seat: the tag is only sketched, and its sign waits. The line below all tags says it in words. */
@Composable
private fun Free(seat: Int, from: Dp, yarn: Color) {
    val c = Ui.c; val high = tagHigh()
    Box(Modifier.fillMaxWidth().height(LEAD + high).drawWithCache {
        val side = 3.8f.dp.toPx(); val edge = Path().apply { addOutline(TagShape.createOutline(Size(size.width - 2 * side, high.toPx() - 1.6f.dp.toPx()), layoutDirection, this@drawWithCache)) }
        val seam = Stroke(1.6f.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx())))
        onDrawBehind {
            translate(side, LEAD.toPx()) { drawPath(edge, c.lineStrong, style = seam) }
            hangs(from, yarn.copy(alpha = 0.75f), false, c.bg)
            seatShape(seat, Offset(size.width / 2, (LEAD + 18.dp + FACE / 2).toPx()), 13.dp.toPx(), c.lineStrong, Stroke(1.8f.dp.toPx()))
        }
    }.clearAndSetSemantics { }, Alignment.BottomCenter) { Whole("Free", Type.label.copy(textAlign = TextAlign.Center), Modifier.padding(start = 8.dp, end = 8.dp, bottom = 16.dp).fillMaxWidth(), c.text2) }
}
