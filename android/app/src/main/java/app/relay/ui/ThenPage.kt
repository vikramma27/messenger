package app.relay.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.Bond
import app.relay.core.FaceBook
import app.relay.core.FaceRule
import app.relay.core.OldFace
import kotlin.math.roundToInt

// Then and now: an old profile picture, and thread by thread the new one woven into it.

internal const val FACES_HONEST = "When you turn this off, they are deleted on phones that follow it. A changed app, or a photo of the screen, cannot be prevented."

private const val THREADS = 22

private fun untilWords(at: Long) = "until ${day(at).let { if (it == "Today" || it == "Yesterday") it.lowercase() else it }}"

/**
 * How far each thread of the new picture has come at [share]. First every thread goes over one and under one, so that half way the two pictures
 * lie in each other like the threads of a cloth; then a second round fills what was left.
 */
internal fun pull(row: Int, round: Int, share: Float, rows: Int = THREADS): Float = (share.coerceIn(0f, 1f) * rows * 2 - (round * rows + row)).coerceIn(0f, 1f)

private fun DrawScope.whole(b: ImageBitmap) {
    val n = minOf(b.width, b.height)
    drawImage(b, IntOffset((b.width - n) / 2, (b.height - n) / 2), IntSize(n, n), IntOffset.Zero, IntSize(size.width.roundToInt(), size.height.roundToInt()))
}

/** [new] woven into [old]; [ink]: the thread that is being pulled just now. */
internal fun DrawScope.woveTogether(old: ImageBitmap, new: ImageBitmap, share: Float, ink: Color) {
    if (share >= 1f) return whole(new)
    whole(old)
    if (share <= 0f) return
    val n = THREADS; fun at(i: Int) = (size.width * i / n).roundToInt().toFloat()
    val over = Path(); val edges = Path(); var tip: Offset? = null
    for (row in 0 until n) for (round in 0..1) {
        val got = pull(row, round, share); if (got <= 0f) continue
        val left = row % 2 == 0 // back and forth, as a shuttle goes
        val end = size.width * if (left) got else 1f - got
        for (col in 0 until n) if ((row + col) % 2 == round) {
            val a = at(col).let { if (left) it else maxOf(it, end) }; val b = at(col + 1).let { if (left) minOf(it, end) else it }
            if (b <= a) continue
            over.addRect(Rect(a, at(row), b, at(row + 1)))
            if (pull(row, 1, share) <= 0f) { edges.moveTo(a, at(row)); edges.lineTo(b, at(row)); edges.moveTo(a, at(row + 1)); edges.lineTo(b, at(row + 1)) } // where it lies over the other one, it throws a small shadow
        }
        if (got < 1f) tip = Offset(end, (at(row) + at(row + 1)) / 2)
    }
    clipPath(over) { whole(new) }
    drawPath(edges, Color.Black.copy(alpha = 0.22f), style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
    tip?.let { drawLine(ink, Offset(if (it.y / (size.height / n) % 2 < 1) 0f else size.width, it.y), it, 2.dp.toPx(), StrokeCap.Round); drawCircle(ink, 5.dp.toPx(), it) }
}

/** The share in words, for whoever does not see the cloth. */
internal fun wovenWords(share: Float, then: String, now: String) = when (val p = (share * 100).roundToInt()) { 0 -> "Only the picture $then"; 100 -> "Only the picture $now"; else -> "$p percent of the picture $now" }

@Composable
fun ThenPage(who: String?) {
    val a = LocalActs.current; val nav = LocalNav.current
    val me by a.engine.me.collectAsStateWithLifecycle(); val id = who ?: me?.id ?: return
    val p by remember(id) { a.dao.contactFlow(id) }.collectAsStateWithLifecycle(null)
    val name = if (who == null) "You" else p?.shown.orEmpty()
    val book by remember(who) { a.engine.faces.flow(who) }.collectAsStateWithLifecycle(null)
    val rule by remember { a.engine.faces.ruleFlow() }.collectAsStateWithLifecycle(null)
    Hall("Then and now", R.drawable.ic_history, dyeOf(id), { nav.back() }, note = name) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).oneColumn().padding(top = HEM_ROOM, bottom = 32.dp).navigationBarsPadding(), Arrangement.spacedBy(12.dp)) {
            val b = book; val r = rule
            if (b != null) Pictures(who, name, if (who == null) me?.picture else p?.avatar, b)
            if (r != null && (who == null || p?.bond == Bond.FRIEND)) MayKeep(who, name, r)
        }
    }
}

/** Whether others may keep this person's old pictures: one contact, or all. */
@Composable
private fun MayKeep(who: String?, name: String, r: FaceRule) {
    val a = LocalActs.current
    Section(if (who == null) "What others keep" else "What $name keeps")
    Card {
        if (who == null) FacesForAll(r)
        else Toggle("$name may keep my old pictures", "From now on, when you change yours. $FACES_HONEST", r.allows(who), icon = R.drawable.ic_history) { on -> a.run { engine.faces.allow(who, on) } }
    }
}

@Composable
internal fun FacesForAll(r: FaceRule) {
    val a = LocalActs.current; val n = r.each.count { it.value != r.all }
    val but = if (n == 0) "" else if (r.all) " Not for ${plural(n, "contact")}." else " Allowed for ${plural(n, "contact")} now."
    Toggle("Contacts may keep my old pictures", "From now on, when you change yours.$but Turning this on or off counts for everybody. $FACES_HONEST", r.all, icon = R.drawable.ic_history) { on -> a.run { engine.faces.allow(null, on) } }
}

@Composable
private fun Pictures(who: String?, name: String, now: String?, b: FaceBook) {
    val a = LocalActs.current
    var picked by rememberSaveable { mutableStateOf("") }
    var drop by remember { mutableStateOf(false) }
    val old = b.old.asReversed() // the newest first, next to the one of today
    if (old.isEmpty()) return Say(
        when { who == null -> "When you change your picture, the old one stays here on this phone. It begins with this version: earlier ones are not known."
            b.may -> "$name lets you keep old pictures. When they change theirs, the one of today stays here."
            else -> "$name does not let others keep old pictures. They can turn it on in their app." },
        Type.body, Modifier.padding(horizontal = 20.dp, vertical = 12.dp), Ui.c.text2)
    val then = old.find { it.hash == picked } ?: old.last()
    val other = now ?: old.firstOrNull { it.hash != then.hash }?.ref
    val until = untilWords(then.until); val newer = if (now != null) "of today" else old.firstOrNull { it.hash != then.hash }?.let { untilWords(it.until) }.orEmpty()
    if (other == null) Alone(then, until) else Both(then.ref, other, until, newer)
    if (old.size > 1) Strip(old, then) { picked = it.hash }
    Button("Delete the picture $until", Modifier.padding(horizontal = 16.dp).fillMaxWidth(), Btn.TONAL, icon = R.drawable.ic_delete) { drop = true }
    if (drop) Ask("Delete this picture?", if (who == null) "It goes from your phones, and from those of contacts who keep it and follow this." else "It goes from your phones. $name is not told.", "Delete", onNo = { drop = false }) { drop = false; picked = ""; a.run { engine.faces.drop(who, then.hash) } }
}

private val WIDE = Modifier.padding(horizontal = 16.dp).widthIn(max = 420.dp).fillMaxWidth().aspectRatio(1f).clip(Shape.l)

@Composable
private fun Alone(x: OldFace, until: String) {
    val image = picture(x.ref, 512)
    Box(WIDE.background(Ui.c.surface2).semantics { contentDescription = "The picture $until" }) { if (image != null) Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
}

@Composable
private fun Both(old: String, new: String, then: String, now: String) {
    val a = picture(old, 512); val b = picture(new, 512); val still = Ui.still; val ink = Ui.dye.solid
    var share by rememberSaveable { mutableFloatStateOf(if (still) 0.5f else 0f) }
    var begun by rememberSaveable { mutableStateOf(still) } // the first threads go in by themselves, once, until somebody takes the bead
    LaunchedEffect(a != null && b != null) {
        if (begun || a == null || b == null) return@LaunchedEffect
        Animatable(0f).animateTo(0.5f, tween(1_400)) { if (!begun) share = value }
        begun = true
    }
    Canvas(WIDE.background(Ui.c.surface2).semantics { contentDescription = "Two pictures woven into each other. ${wovenWords(share, then, now)}" }) {
        if (a != null && b != null) woveTogether(a, b, share, ink) else (a ?: b)?.let { whole(it) }
    }
    Strung(share, { begun = true; share = it }, "From then to now", Modifier.padding(horizontal = 16.dp), said = { wovenWords(it, then, now) })
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), Arrangement.SpaceBetween) {
        Say(then.replaceFirstChar { it.uppercase() }, Type.caption, Modifier.weight(1f), Ui.c.text2); Say(if (now == "of today") "Today" else now.replaceFirstChar { it.uppercase() }, Type.caption, Modifier.weight(1f), Ui.c.text2, align = androidx.compose.ui.text.style.TextAlign.End)
    }
}

/** All old pictures; the one touched is woven with the one of today. */
@Composable
private fun Strip(old: List<OldFace>, at: OldFace, onPick: (OldFace) -> Unit) = Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp).selectableGroup(), Arrangement.spacedBy(10.dp)) {
    old.forEachIndexed { i, x -> androidx.compose.runtime.key(x.hash) {
        val on = x.hash == at.hash; val image = picture(x.ref, 256)
        Box(Modifier.size(68.dp).clip(Shape.s).background(Ui.c.surface2).then(if (on) Modifier.border(3.dp, Ui.dye.solid, Shape.s) else Modifier).selectable(on, role = Role.RadioButton) { onPick(x) }
            .semantics { contentDescription = "Old picture ${i + 1} of ${old.size}, ${untilWords(x.until)}" }, Alignment.Center) { if (image != null) Image(image, null, Modifier.fillMaxSize().padding(if (on) 5.dp else 0.dp).clip(Shape.s), contentScale = ContentScale.Crop) }
    } }
}
