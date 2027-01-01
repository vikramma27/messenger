package app.relay.ui

import android.view.HapticFeedbackConstants
import android.view.View
import androidx.annotation.DrawableRes
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.material3.ripple
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.paging.InvalidatingPagingSourceFactory
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingSource
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.zIndex
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.selection.selectableGroup
import app.relay.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import java.io.InputStream

/** Text that gives Tamil its taller line. Used for everything a person wrote or could write. */
@Composable
fun Say(text: String, style: TextStyle = Type.body, modifier: Modifier = Modifier, color: Color = Color.Unspecified, lines: Int = Int.MAX_VALUE, align: TextAlign? = null) {
    val here = LocalDensity.current; val letters = LocalLetters.current ?: here.fontScale
    Text(text, modifier, color = color, style = style.forText(text).let { if (kotlin.math.abs(letters / here.fontScale - 1f) < 0.01f) it else it.larger(it.fontSize.grown(here, letters)) }, maxLines = lines, overflow = TextOverflow.Ellipsis, textAlign = align)
}

/** Words with addresses in them: each address is a link of its own, and a touch opens it. Everything beside it is touched as before. */
@Composable
internal fun SayLinked(text: String, style: TextStyle = Type.body, modifier: Modifier = Modifier, color: Color = Color.Unspecified, lines: Int = Int.MAX_VALUE, /** Of the addresses; unspecified: as the words, only underlined. */ mark: Color = Ui.dye.solid) {
    val web = remember(text) { webIn(text) }
    if (web.isEmpty()) return Say(text, style, modifier, color, lines)
    val under = remember(style) { TextDecoration.combine(listOfNotNull(TextDecoration.Underline, style.textDecoration)) }
    val shown = remember(text, mark, under) { buildAnnotatedString { append(text); web.forEach { (at, url) -> addLink(LinkAnnotation.Url(url, TextLinkStyles(SpanStyle(mark, textDecoration = under))), at.first, at.last + 1) } } }
    val here = LocalDensity.current; val letters = LocalLetters.current ?: here.fontScale
    Text(shown, modifier, color = color, style = style.forText(text).let { if (kotlin.math.abs(letters / here.fontScale - 1f) < 0.01f) it else it.larger(it.fontSize.grown(here, letters)) }, maxLines = lines, overflow = TextOverflow.Ellipsis)
}

/** How much larger these letters must be in a window that forgot the chosen size, to be as large as on the pages: Android lets large letters grow less than small ones. */
private fun TextUnit.grown(here: Density, letters: Float): Float =
    if (!isSp || value <= 0f) letters / here.fontScale else with(here) { with(Density(here.density, letters)) { this@grown.toPx() }.toSp() }.value / value

private fun TextUnit.by(k: Float): TextUnit = if (isSp) this * k else this
private fun TextStyle.larger(k: Float): TextStyle = copy(fontSize = fontSize.by(k), lineHeight = lineHeight.by(k), letterSpacing = letterSpacing.by(k))

@Composable
fun Glyph(@DrawableRes icon: Int, modifier: Modifier = Modifier, size: Dp = 24.dp, tint: Color = LocalContentColor.current, label: String? = null) =
    Icon(painterResource(icon), label, modifier.size(size), tint)

/** A round 48 dp target with a picture. [label] is what a screen reader says and is never optional. */
@Composable
fun IconBtn(@DrawableRes icon: Int, label: String, modifier: Modifier = Modifier, tint: Color = Ui.c.text, enabled: Boolean = true, size: Dp = 24.dp, onClick: () -> Unit) =
    Box(modifier.size(48.dp).clip(Shape.full).clickable(enabled, onClickLabel = label, role = Role.Button, onClick = onClick).alpha(if (enabled) 1f else 0.38f), Alignment.Center) { Glyph(icon, size = size, tint = tint, label = label) }

/** PRIMARY is the one thing to do here; OUTLINE the other way; TONAL a small quiet one; TEXT a side path. */
enum class Btn { PRIMARY, OUTLINE, TONAL, TEXT, DANGER }

@Composable
fun Button(text: String, modifier: Modifier = Modifier, kind: Btn = Btn.PRIMARY, small: Boolean = false, enabled: Boolean = true, @DrawableRes icon: Int? = null, busy: Boolean = false, /** In a place that cannot grow: one line, smaller rather than cut. */ tight: Boolean = false, onClick: () -> Unit) {
    val c = Ui.c
    val (bg, fg) = when (kind) { Btn.PRIMARY -> c.ink to c.onInk; Btn.OUTLINE -> Color.Transparent to c.text; Btn.TONAL -> (if (small) c.surface else c.surface2) to c.text; Btn.TEXT -> Color.Transparent to c.text; Btn.DANGER -> c.danger to c.onDanger }
    val shape = if (small) Shape.s else Shape.button
    // Not possible yet: a filled button becomes an empty place on the paper with readable words, not a grey block that looks broken.
    val filled = kind == Btn.PRIMARY || kind == Btn.DANGER
    val ground = if (!enabled && filled) c.surface2 else bg
    val words = if (enabled) fg else c.text3
    val touch = remember { MutableInteractionSource() }
    val down by touch.collectIsPressedAsState()
    val press by animateFloatAsState(if (down && !Ui.still) 0.97f else 1f, Motion.soft(), label = "press")
    val big = !small && kind != Btn.TEXT // it fills a phone; on a tablet it keeps the width of a hand and stands in the middle of its place
    Box(modifier.then(if (big) Modifier.fillMaxWidth() else Modifier).defaultMinSize(minHeight = 48.dp), Alignment.Center, propagateMinConstraints = false) {
        Row(
            Modifier.graphicsLayer { scaleX = press; scaleY = press }.then(if (big) Modifier.widthIn(max = 480.dp).fillMaxWidth() else Modifier).heightIn(min = if (small) 40.dp else if (kind == Btn.TEXT) 44.dp else 56.dp).clip(shape).background(ground)
                .then(if (kind == Btn.OUTLINE || !enabled && filled && LocalPaper.current != null) Modifier.border(1.5.dp, if (enabled) c.lineStrong else c.line, shape) /* on cloth the empty place would hardly be seen */ else if (kind == Btn.TONAL && small) Modifier.border(1.2.dp, c.line, shape) else Modifier)
                .clickable(touch, ripple(), enabled && !busy, role = Role.Button, onClick = onClick).padding(horizontal = if (small) 14.dp else 20.dp, vertical = 6.dp),
            Arrangement.Center, Alignment.CenterVertically,
        ) {
            if (busy) { Spinner(18.dp, words); Spacer(Modifier.size(10.dp)) } else if (icon != null) { Glyph(icon, size = if (small) 18.dp else 22.dp, tint = words); Spacer(Modifier.size(8.dp)) }
            if (tight) Whole(text, if (small) Type.label else Type.button, color = words, least = 0.55f)
            else Say(text, (if (small) Type.label else Type.button).let { if (kind == Btn.TEXT) it.copy(textDecoration = TextDecoration.Underline) else it }, color = words, align = TextAlign.Center)
        }
    }
}

/** Counts from 0 to [to] again and again, to be read while drawing. Without movement nothing runs at all, and it stays at 0. */
@Composable
internal fun endless(to: Float, millis: Int, label: String, on: Boolean = true): () -> Float {
    if (!on || Ui.still) return { 0f }
    val x = rememberInfiniteTransition(label = label).animateFloat(0f, to, infiniteRepeatable(tween(millis, easing = LinearEasing)), label = label)
    return { x.value }
}

/** The app's own waiting sign: a loop of thread that runs around itself. */
@Composable
fun Spinner(size: Dp = 24.dp, color: Color = Ui.dye.solid) {
    val turn = endless(1f, 1300, "wait")
    Canvas(Modifier.size(size).semantics { contentDescription = "Please wait" }) {
        val w = this.size.minDimension / 9; val r = this.size.minDimension / 2 - w; val m = center
        // A lying eight, drawn as one line of a third of its length.
        fun at(u: Float): Offset { val a = u * 2 * Math.PI; val d = 1 + kotlin.math.sin(a) * kotlin.math.sin(a); return Offset((m.x + r * kotlin.math.cos(a) / d).toFloat(), (m.y + 1.5 * r * kotlin.math.sin(a) * kotlin.math.cos(a) / d).toFloat()) }
        fun line(from: Float, share: Float) = androidx.compose.ui.graphics.Path().apply { for (i in 0..40) { val o = at(from + share * i / 40); if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) } }
        drawPath(line(0f, 1f), color.copy(alpha = 0.22f), style = Stroke(w))
        drawPath(line(turn(), 0.36f), color, style = Stroke(w, cap = androidx.compose.ui.graphics.StrokeCap.Round))
    }
}

/** Asking around: a thread goes from the knot in the middle to one phone after another. */
@Composable
fun Asking(size: Dp, color: Color) {
    val still = Ui.still
    val run = endless(5f, 6000, "ask")
    Canvas(Modifier.size(size).semantics { contentDescription = FILE_ASKED }) {
        val r = this.size.minDimension / 2; val dot = r / 6; val m = center
        val turn = run()
        val now = if (still) 0 else turn.toInt().coerceAtMost(4)
        val out = if (still) 1f else kotlin.math.sin((turn - now) * Math.PI).toFloat()
        for (i in 0..4) {
            val a = -Math.PI / 2 + i * 2 * Math.PI / 5
            val way = Offset(kotlin.math.cos(a).toFloat(), kotlin.math.sin(a).toFloat()) * (r - dot)
            if (i == now) drawLine(color, m, m + way * out, dot * 0.7f, androidx.compose.ui.graphics.StrokeCap.Round)
            drawCircle(color.copy(alpha = if (i == now && out > 0.9f) 1f else 0.45f), dot, m + way)
        }
        drawCircle(color, dot * 1.4f, m)
    }
}
/**
 * A paged list that follows every change. Room's own list (2.8.5) forgets a change that comes while its first page is
 * being read, and would show the old state until the next one: "sent" for a message that was delivered at once.
 */
@Composable
fun <T : Any> pages(key: Any?, config: PagingConfig, /** Read anew when this changes, in place. */ again: Any? = null, source: () -> PagingSource<Int, T>): LazyPagingItems<T> {
    val shown = LocalActs.current.engine.shown
    val all = remember(key) { InvalidatingPagingSourceFactory(source) }
    val from = remember(key) { shown.value }
    LaunchedEffect(all) { shown.collect { if (it != from) all.invalidate() } }
    val first = remember(key) { again }
    LaunchedEffect(all, again) { if (again != first) all.invalidate() }
    return remember(key) { Pager(config, pagingSourceFactory = all).flow }.collectAsLazyPagingItems()
}

const val FILE_ASKED = "Asking the other phones"
const val FILE_GONE = "No phone has it any more"

/** How much of something is done: the same ring, filled. */
@Composable
fun ProgressRing(share: Float, size: Dp, color: Color = Ui.dye.solid, track: Color = color.copy(alpha = 0.25f)) = Canvas(Modifier.size(size)) {
    val w = this.size.minDimension / 12
    val s = androidx.compose.ui.geometry.Size(this.size.width - 2 * w, this.size.height - 2 * w)
    drawArc(track, 0f, 360f, false, Offset(w, w), s, style = Stroke(w))
    drawArc(color, -90f, 360f * share.coerceIn(0f, 1f), false, Offset(w, w), s, style = Stroke(w, cap = androidx.compose.ui.graphics.StrokeCap.Round))
}

// ---- pictures

/** Opens stored pictures ("path:key"). Set once by the activity. */
val LocalPictures = staticCompositionLocalOf<(String) -> InputStream> { { throw IllegalStateException() } }

private val shelf = object : android.util.LruCache<String, ImageBitmap>(24 shl 20) { override fun sizeOf(k: String, v: ImageBitmap) = v.width * v.height * 4 }
internal fun forgetPictures() = shelf.evictAll()

@Composable
fun picture(ref: String?, side: Int = 256): ImageBitmap? {
    val open = LocalPictures.current
    val key = "$ref/$side"
    return produceState(ref?.let { shelf.get(key) }, key) {
        value = if (ref == null) null else shelf.get(key) ?: withContext(Dispatchers.IO) { runCatching { decode({ open(ref) }, side)?.asImageBitmap() }.getOrNull() }?.also { shelf.put(key, it) }
    }.value
}

/** The person's picture, or the sign they drew, in their colour. A group is a few threads that hang side by side. */
@Composable
fun Avatar(id: String, name: String, ref: String?, size: Dp, modifier: Modifier = Modifier, group: Boolean = false) {
    val image = picture(ref)
    val dye = dyeOf(id)
    val looks = LocalLooks.current
    Box(modifier.size(size).clip(Shape.full).background(dye.tint).clearAndSetSemantics { }, Alignment.Center) {
        if (image != null) Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else { val dyes = Ui.c.dyes; val lines = remember(looks, id) { looks.lines(id) }; Canvas(Modifier.fillMaxSize()) { face(id, lines, dye, dyes, group) } }
    }
}

/** What stands for somebody without a photo: their mark, or the threads of a group. Notifications draw it with the same hand. */
internal fun DrawScope.face(id: String, lines: List<List<Pair<Int, Int>>>, dye: Dye, dyes: List<Dye>, group: Boolean) {
    if (group) hangings(id, dye, dyes) else inset(size.minDimension * 0.09f) { sign(lines, dye.solid, size.minDimension * 0.105f) }
}

private fun DrawScope.hangings(id: String, own: Dye, dyes: List<Dye>) {
    val h = id.hashCode(); val w = size.width; val top = w * 0.3f
    drawLine(own.solid, Offset(w * 0.2f, top), Offset(w * 0.8f, top), w * 0.045f, androidx.compose.ui.graphics.StrokeCap.Round)
    for (i in 0..2) {
        val x = w * (0.3f + 0.2f * i); val y = top + w * (0.16f + Math.floorMod(h ushr (i * 5), 5) * 0.055f + if (i == 1) 0.1f else 0f)
        val color = dyes[Math.floorMod((h ushr (i * 3 + 4)) + i * 3, dyes.size)].solid
        drawLine(color, Offset(x, top), Offset(x, y), w * 0.05f, androidx.compose.ui.graphics.StrokeCap.Round); drawCircle(color, w * 0.068f, Offset(x, y))
    }
}

@Composable fun senderColor(id: String): Color = dyeOf(id).solid

// ---- rings: something arrived

/** Plays one or two rings around its content whenever [pulse] changes. */
@Composable
fun Arrival(pulse: Any?, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val a = remember { Animatable(1f) }
    val b = remember { Animatable(1f) }
    val still = Ui.still
    val c = Ui.dye.solid
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(pulse) { if (first) first = false else if (!still) { a.snapTo(0f); a.animateTo(1f, tween(900, easing = LinearOutSlowInEasing)) } }
    LaunchedEffect(pulse) { if (!first && !still) { b.snapTo(0f); b.animateTo(1f, tween(900, 180, LinearOutSlowInEasing)) } }
    Box(modifier.drawBehind {
        for (x in listOf(a.value, b.value)) if (x < 1f) drawCircle(c, size.minDimension / 2 + 18.dp.toPx() * x, alpha = 0.5f * (1 - x), style = Stroke(1.5.dp.toPx()))
    }, Alignment.Center, content = content)
}

/** Rings on still water. [level] (0..1) makes them answer to a voice; frozen when the person wants no movement. */
@Composable
fun Rings(modifier: Modifier = Modifier, inner: Dp = 60.dp, count: Int = 4, period: Int = 1600, moving: Boolean = true, level: Float = 0f, color: Color = Ui.dye.solid) {
    val go = moving && !Ui.still
    val phase = endless(1f, period * count, "rings", go)
    Canvas(modifier) {
        val p = phase()
        val r0 = inner.toPx()
        val reach = (size.minDimension / 2 - r0).coerceAtLeast(r0)
        for (i in 0 until count) {
            val x = if (go) (p + i.toFloat() / count) % 1f else (i + 1f) / (count + 1)
            drawCircle(color, r0 + reach * x * (1 + level * 0.15f), alpha = (if (go) 0.55f else 0.4f) * (1 - x) * (0.7f + 0.3f * level), style = Stroke((1.5f + level * 2).dp.toPx()))
        }
    }
}

// ---- layout pieces

/** One line, or a few ([lines]), that is read to its end: the letters get smaller before a word is cut. Only what is far too long ends in dots. */
@Composable
fun Whole(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = LocalContentColor.current, least: Float = 0.6f, lines: Int = 1, dots: TextOverflow = TextOverflow.Ellipsis, onCut: (() -> Unit)? = null) {
    val here = LocalDensity.current; val letters = LocalLetters.current ?: here.fontScale // as in [Say]: a new window forgets the chosen size
    val large = if (kotlin.math.abs(letters / here.fontScale - 1f) < 0.01f) style else style.larger(style.fontSize.grown(here, letters))
    // Lines come closer with the letters. Android sets small letters larger than their share when somebody wants large ones: at a fixed height of a line, smaller letters needed more room, never fitted, and the second line was gone.
    androidx.compose.foundation.text.BasicText(text, modifier, large.forText(text).let { if (lines > 1 && it.lineHeight.isSp) it.copy(color = color, lineHeight = (it.lineHeight.value / it.fontSize.value).em) else it.copy(color = color) }, overflow = dots, onTextLayout = onCut?.let { cut -> { l: androidx.compose.ui.text.TextLayoutResult -> if (l.hasVisualOverflow || l.isLineEllipsized(l.lineCount - 1)) cut() } }, maxLines = lines,
        autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(large.fontSize * least, large.fontSize, 0.5.sp))
}

/** The largest letters that fit, but rather smaller ones than a word in two pieces. Only a word that is too long even for the smallest letters is broken. */
internal data class Unbroken(val least: TextUnit, val most: TextUnit) : androidx.compose.foundation.text.TextAutoSize {
    override fun androidx.compose.foundation.text.modifiers.TextAutoSizeLayoutScope.getFontSize(constraints: Constraints, text: androidx.compose.ui.text.AnnotatedString): TextUnit {
        val top = with(androidx.compose.foundation.text.TextAutoSize.StepBased(least, most, 0.5.sp)) { this@getFontSize.getFontSize(constraints, text) }
        fun joined(at: Int) = text[at].let { it.isLetterOrDigit() && it.code < 0x2E80 && it.code !in 0x0E00..0x0EFF } // Chinese, Japanese, Korean and Thai go on in the next line anywhere
        fun whole(size: Float): Boolean { val l = performLayout(constraints, text, size.sp); return (0 until l.lineCount - 1).none { val at = l.getLineEnd(it); at in 1 until text.length && joined(at - 1) && joined(at) } }
        if (whole(top.value) || !whole(least.value)) return top
        var low = least.value; var high = top.value
        while (high - low > 0.5f) { val mid = (low + high) / 2; if (whole(mid)) low = mid else high = mid }
        return low.sp
    }
}

/** Top bar: 64 dp, no fill of its own; a hairline shows when content is under it. */
/** The arrow of a page that is already leaving is still under the finger: a second quick touch must not close the next page too. */
@Composable
fun rememberOnce(go: () -> Unit): () -> Unit {
    val last = remember { longArrayOf(0) }
    val now = androidx.compose.runtime.rememberUpdatedState(go)
    return remember { { val t = android.os.SystemClock.uptimeMillis(); if (t - last[0] > 500 || last[0] == 0L) { last[0] = t; now.value() } } }
}

/** So far below a paper bar what scrolls up fades out. */
private val SOFT = 10.dp

/** What scrolls between two rows of the bare page fades out where its place ends, as long as there is more of it there. */
@Composable
internal fun Modifier.fades(at: androidx.compose.foundation.gestures.ScrollableState, c: Color = Ui.c.bg): Modifier {
    return drawWithContent {
        drawContent(); val h = SOFT.toPx(); val none = c.copy(alpha = 0f)
        if (at.canScrollBackward) drawRect(Brush.verticalGradient(listOf(c, none), 0f, h), size = Size(size.width, h))
        if (at.canScrollForward) drawRect(Brush.verticalGradient(listOf(none, c), size.height - h, size.height), Offset(0f, size.height - h), Size(size.width, h))
    }
}

@Composable
fun TopBar(title: String, onBack: (() -> Unit)? = null, modifier: Modifier = Modifier, line: Boolean = false, note: String? = null, /** What scrolls up fades out below the bar and is not cut through; not over a map, a camera or a game. */ soft: Boolean = !line && title.isNotEmpty(), /** What may stand in the place of the name for a while; it gets the name to draw. */ news: (@Composable (name: @Composable () -> Unit) -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    val c = Ui.c
    val fades = soft && LocalPaper.current == null
    Row(
        modifier.zIndex(if (fades) 1f else 0f).fillMaxWidth().background(c.bg).drawBehind { if (fades) drawRect(Brush.verticalGradient(listOf(c.bg, c.bg.copy(alpha = 0f)), size.height, size.height + SOFT.toPx()), Offset(0f, size.height), Size(size.width, SOFT.toPx())) }.drawBehind { if (line) drawLine(c.line, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx()) }
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).heightIn(min = 64.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) IconBtn(R.drawable.ic_arrow_back, "Back", onClick = rememberOnce(onBack)) else Spacer(Modifier.size(14.dp))
        val name: @Composable () -> Unit = { Column { Whole(title, if (onBack == null) Type.tab else if (!note.isNullOrEmpty()) Type.title else Type.headline, Modifier.semantics { heading() }); if (!note.isNullOrEmpty()) Say(note, Type.caption, color = c.text3, lines = 1) } }
        Box(Modifier.weight(1f).padding(horizontal = 4.dp)) { if (news == null) name() else news(name) }
        actions()
    }
}

@Composable
fun Section(text: String, modifier: Modifier = Modifier, side: Dp = 20.dp) = Text(
    if (text.none { it in '\u0B80'..'\u0BFF' }) text.uppercase() else text,
    modifier.padding(start = side, end = side, top = 20.dp, bottom = 8.dp).semantics { heading() }, color = Ui.c.text2, style = Type.labelSmall.copy(letterSpacing = Wide).forText(text),
)

/** Two things side by side, equally high; with large letters one below the other, so that no word is broken. */
@Composable
internal fun Pair2(one: @Composable (Modifier) -> Unit, two: @Composable (Modifier) -> Unit, modifier: Modifier = Modifier) {
    if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.25f) Column(modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) { one(Modifier.fillMaxWidth()); two(Modifier.fillMaxWidth()) }
    else Row(modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Max), Arrangement.spacedBy(10.dp)) { one(Modifier.weight(1f).fillMaxHeight()); two(Modifier.weight(1f).fillMaxHeight()) }
}

/** A group of rows on one quiet card. */
@Composable
fun Card(modifier: Modifier = Modifier, out: Dp = 16.dp, /** It stands 16 dp from the edge of the page, by itself or by the room of its column. */ tie: Boolean = out == 16.dp, content: @Composable ColumnScope.() -> Unit) {
    val board = if (tie) rememberBoard() else null // on a page with a thread it is tied to it
    Column(modifier.fillMaxWidth().padding(horizontal = out).tied(board).clip(Shape.l).background(Ui.c.surface).border(1.dp, Ui.c.line, Shape.l).plucks(board)) {
        CompositionLocalProvider(LocalInCard provides true, LocalBoard provides board) { content() }
    }
}

/** A page that explains something and asks for one big button: on a tablet it is one column as wide as the button, with one left edge under its name, and no line of text runs over the whole pane. */
internal fun Modifier.oneColumn() = wrapContentWidth(Alignment.Start).widthIn(max = 512.dp).fillMaxWidth()

/** Inside a card a row keeps to the edge of the card; on the bare page or a sheet a row without a sign begins where the headings begin. */
private val LocalInCard = androidx.compose.runtime.staticCompositionLocalOf { false }

@Composable fun Line(modifier: Modifier = Modifier) { val b = LocalBoard.current; if (b == null || b.chain.still) Box(modifier.fillMaxWidth().height(1.dp).background(Ui.c.line)) else Strung(b, modifier) }

@Composable
fun Item(
    title: String, note: String? = null, @DrawableRes icon: Int? = null, modifier: Modifier = Modifier, danger: Boolean = false, enabled: Boolean = true,
    onLong: (() -> Unit)? = null, front: @Composable (RowScope.() -> Unit)? = null, end: @Composable (RowScope.() -> Unit)? = null, onClick: (() -> Unit)? = null,
) {
    val c = Ui.c
    // A longer explanation goes below, from edge to edge, and not beside the switch in a column of three words.
    val below = end != null && (note?.length ?: 0) > if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.25f) 44 else 110
    Column(
        modifier.fillMaxWidth().then(if (onClick != null) Modifier.combinedClickable(enabled = enabled, role = Role.Button, onLongClick = onLong, onClick = onClick) else Modifier.semantics(mergeDescendants = true) { })
            .heightIn(min = 56.dp).padding(horizontal = if (icon == null && !LocalInCard.current) 20.dp else 16.dp, vertical = 10.dp),
        Arrangement.Center,
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            // What cannot be used now steps back, but its words can still be read.
            front?.invoke(this)
            if (icon != null) Glyph(icon, tint = if (!enabled) c.text3 else if (danger) c.danger else c.text2)
            Column(Modifier.weight(1f)) {
                Say(title, Type.titleSmall, color = if (!enabled) c.text3 else if (danger) c.danger else c.text)
                if (!note.isNullOrEmpty() && !below) Say(note, Type.bodySmall, color = if (enabled) c.text2 else c.text3)
            }
            end?.invoke(this)
        }
        if (below) Say(note.orEmpty(), Type.bodySmall, Modifier.padding(top = 2.dp, start = if (icon != null) 40.dp else 0.dp), if (enabled) c.text2 else c.text3)
    }
}

@Composable
fun Toggle(title: String, note: String? = null, on: Boolean, enabled: Boolean = true, @DrawableRes icon: Int? = null, onChange: (Boolean) -> Unit) = Item(
    title, note, icon, Modifier.toggleable(on, enabled = enabled, role = Role.Switch, onValueChange = onChange), enabled = enabled,
    end = {
        KnotSwitch(on, enabled)
    },
)

/** Two to four choices side by side; the chosen one is a piece of ink. */
@Composable
fun Segment(names: List<String>, at: Int, modifier: Modifier = Modifier, onPick: (Int) -> Unit) = Row(modifier.fillMaxWidth().clip(Shape.full).background(Ui.c.surface2).padding(4.dp).selectableGroup()) {
    names.forEachIndexed { i, n ->
        val on = i == at
        Box(Modifier.weight(1f).heightIn(min = 44.dp).clip(Shape.full).background(if (on) Ui.c.ink else Color.Transparent).selectable(on, role = Role.RadioButton) { onPick(i) }.padding(horizontal = 6.dp, vertical = 8.dp), Alignment.Center) { Say(n, Type.label, color = if (on) Ui.c.onInk else Ui.c.text, lines = 1) }
    }
}

@Composable
fun Choice(title: String, note: String? = null, on: Boolean, enabled: Boolean = true, onClick: () -> Unit) =
    Item(title, note, modifier = Modifier.selectable(on, enabled = enabled, role = Role.RadioButton, onClick = onClick), enabled = enabled, end = { Tied(on, enabled) })

@Composable
fun Chip(text: String, on: Boolean = false, @DrawableRes icon: Int? = null, count: Int = 0, modifier: Modifier = Modifier, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    val c = Ui.c
    Box(modifier.defaultMinSize(minHeight = 48.dp), Alignment.Center) {
        Row(
            Modifier.heightIn(min = 38.dp).clip(Shape.s).background(if (on) c.ink else c.surface).then(if (on) Modifier else Modifier.border(1.2.dp, c.line, Shape.s))
                .combinedClickable(role = Role.Tab, onLongClick = onLong, onClick = onClick).semantics { selected = on }.padding(horizontal = 13.dp, vertical = 6.dp),
            Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
        ) {
            if (icon != null) Glyph(icon, size = 17.dp, tint = if (on) c.onInk else c.text)
            Say(text, Type.label, color = if (on) c.onInk else c.text, lines = 1)
            if (count > 0) Text("$count", color = (if (on) c.onInk else c.text).copy(alpha = 0.75f), style = Type.label.copy(fontFeatureSettings = "tnum"))
        }
    }
}

@Composable
fun Badge(n: Int, modifier: Modifier = Modifier) = Box(modifier.defaultMinSize(24.dp, 24.dp).clip(Shape.full).background(Ui.c.ink).padding(horizontal = 6.dp), Alignment.Center) {
    Text(if (n > 999) "999+" else "$n", color = Ui.c.onInk, style = Type.meta.copy(fontWeight = androidx.compose.ui.text.font.FontWeight(650)))
}

/** One field for all typing: name, search, notes. */
@Composable
fun Field(
    value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, hint: String = "", note: String? = null, bad: Boolean = false, single: Boolean = true, lines: Int = 6,
    keyboard: KeyboardOptions = KeyboardOptions.Default, actions: KeyboardActions = KeyboardActions.Default, start: @Composable (() -> Unit)? = null, end: @Composable (() -> Unit)? = null,
    /** A password: true hides it, false shows it. */ secret: Boolean? = null,
    /** What a password manager may put in here. */ fill: androidx.compose.ui.autofill.ContentType? = null,
    /** Asks for the keyboard. */ focus: androidx.compose.ui.focus.FocusRequester? = null,
) = Column(modifier.fillMaxWidth()) {
    val c = Ui.c
    var focused by remember { mutableStateOf(false) }
    if (label.isNotEmpty()) Say(label, Type.label, Modifier.padding(bottom = 6.dp), c.text2)
    // In a long page the system moves the field up until its frame stands on the keyboard; this asks for a little air below it.
    val near = remember { BringIntoViewRequester() }
    var room by remember { mutableStateOf(IntSize.Zero) }
    val ime = WindowInsets.ime; val density = LocalDensity.current
    if (focused) LaunchedEffect(density) {
        snapshotFlow { ime.getBottom(density) }.collectLatest { high ->
            repeat(3) { withFrameNanos { } } // the keyboard has come to rest: each step of its way begins this anew
            if (high > 0 && room.height < with(density) { 140.dp.toPx() }) near.bringIntoView(Rect(0f, 0f, room.width.toFloat(), room.height + with(density) { 12.dp.toPx() }))
        }
    }
    TypedText(
        value, onChange, Modifier.fillMaxWidth().then(if (focus != null) Modifier.focusRequester(focus) else Modifier).bringIntoViewRequester(near).onSizeChanged { room = it }.semantics { contentDescription = label.ifEmpty { hint }; if (fill != null) contentType = fill }.onFocusChanged { focused = it.isFocused }, Type.body.forText(value).written().copy(color = c.text),
        SolidColor(if (LocalPaper.current != null) c.text else Ui.dye.solid) /* on cloth of the same dye it was hardly seen */, if (single) TextFieldLineLimits.SingleLine else TextFieldLineLimits.MultiLine(maxHeightInLines = lines), keyboard, actions, secret,
    ) { inner ->
        Row(Modifier.heightIn(min = 58.dp).clip(Shape.m).background(c.surface).border(if (focused || bad) 2.dp else 1.2.dp, if (bad) c.danger else if (focused) c.ink else c.lineStrong, Shape.m).padding(horizontal = 16.dp, vertical = 4.dp),
            Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { // with a button inside a field is as high as without one
            start?.invoke()
            Box(Modifier.weight(1f).padding(vertical = 8.dp), Alignment.CenterStart) { if (value.isEmpty() && hint.isNotEmpty()) Say(hint, Type.body, color = c.text3, lines = 1); inner() }
            end?.invoke()
        }
    }
    if (note != null) Say(note, Type.caption, Modifier.padding(top = 6.dp, start = 4.dp), if (bad) c.danger else c.text2)
}


/** What does not fit scrolls, so that the last button can be reached on a small phone and with large text. [own]: the content brings a list or a scroller of its own.
 * [flush]: a whole page stands in it, down to the edge or the keyboard, on the colour of a page. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(onClose: () -> Unit, full: Boolean = true, own: Boolean = false, flush: Boolean = false, content: @Composable ColumnScope.() -> Unit) = Waits { waits -> val drop = rememberDrop(); val state = rememberModalBottomSheetState(skipPartiallyExpanded = full); val cloth = if (flush) Ui.c.bg else Ui.c.surface; val falls by remember { androidx.compose.runtime.derivedStateOf { drop.run.value < 1f } }; Suddenly(falls) { ModalBottomSheet(
    onClose, Modifier.letDown(drop, LocalDye.current?.solid ?: Ui.c.lineStrong, cloth) { runCatching { state.requireOffset() }.getOrNull() }, sheetState = state, shape = Shape.sheet, containerColor = if (flush) Ui.c.bg else Ui.c.surface, contentColor = Ui.c.text, scrimColor = Ui.c.scrim.copy(alpha = 0.42f),
    dragHandle = {
        // The sheet hangs from its handle: as it comes to rest the thread takes its weight, sags and swings once.
        val c = Ui.c.lineStrong; val pluck = rememberPluck(); val still = Ui.still
        LaunchedEffect(Unit) { if (!still) { kotlinx.coroutines.delay(Film.PAGE.toLong() - 60); pluck.go() } }
        Canvas(Modifier.padding(top = 10.dp).size(80.dp, 24.dp).semantics { contentDescription = "Pull down to put this away" }) { val w = size.width; val y = 5.dp.toPx(); val low = 11.dp.toPx() + 4.dp.toPx() * pluck.at(0.5f, 1f); drawPath(androidx.compose.ui.graphics.Path().apply { moveTo(w * 0.1f, y); cubicTo(w * 0.35f, y, w * 0.36f, low, w * 0.5f, low); cubicTo(w * 0.64f, low, w * 0.65f, y, w * 0.9f, y) }, c, style = Stroke(1.6.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)); drawCircle(c, 3.dp.toPx(), Offset(w / 2, low)) }
    },
) { waits { Column(Modifier.navigationBarsPadding().padding(bottom = if (flush) 0.dp else 12.dp)) {
    Column(Modifier.weight(1f, false).then(if (own) Modifier else Modifier.verticalScroll(rememberScrollState())), content = content)
    Said()
} } } } }

/** As wide as what it stands in, although everything there is set in by [side]: for a row that sets its words in by itself. */
internal fun Modifier.outBy(side: Dp) = layout { m, c -> val p = side.roundToPx(); val x = m.measure(c.copy(minWidth = 0, maxWidth = c.maxWidth + 2 * p)); layout(c.maxWidth, x.height) { x.place(-p, 0) } }

/** What the app says while the sheet is open: the page's own place for it lies behind the sheet. */
@Composable
private fun Said() {
    val acts = LocalSaid.current ?: return
    val before = remember { acts.note }
    val n = acts.note?.takeIf { it !== before } ?: return
    Told(n, Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp)) { acts.clear(); n.onAction() }
}

/** A short notice: a strip of cloth with a stitched edge, and at most one thing to do about it. */
@Composable
internal fun Told(n: Acts.Note, modifier: Modifier = Modifier, onAction: () -> Unit) {
    val c = Ui.c
    Row(modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }.background(c.text, Shape.s).drawBehind {
        val e = 4.dp.toPx()
        drawRoundRect(c.bg, Offset(e, e), androidx.compose.ui.geometry.Size(size.width - 2 * e, size.height - 2 * e), androidx.compose.ui.geometry.CornerRadius(8.dp.toPx()), androidx.compose.ui.graphics.drawscope.Stroke(1.2.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round, pathEffect = seam()), 0.34f)
    }.padding(start = 18.dp, end = if (n.action == null) 18.dp else 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Say(n.text, Type.body, Modifier.weight(1f).padding(vertical = 14.dp), c.bg)
        if (n.action != null) Say(n.action, Type.label, Modifier.heightIn(min = 48.dp).clip(Shape.s).clickable(role = Role.Button, onClick = onAction).padding(horizontal = 12.dp, vertical = 14.dp), if (c.dark) c.ink else c.bubbleOutMeta)
    }
}

/**
 * A sheet is a window of its own, and Android gives each window its own memory for what is typed in it. That one is gone when the lock
 * closes. What a window puts inside `waits` uses the memory of the page instead: its words wait with those of the page.
 */
@Composable
internal fun Waits(window: @Composable (waits: @Composable (@Composable () -> Unit) -> Unit) -> Unit) {
    val page = LocalSaveableStateRegistry.current
    window { inside ->
        val here = LocalDensity.current; val letters = LocalLetters.current ?: here.fontScale // a new window forgets the size of text chosen in the app
        CompositionLocalProvider(LocalSaveableStateRegistry provides page, LocalInCard provides false, LocalChain provides null, LocalBoard provides null, LocalDensity provides if (kotlin.math.abs(here.fontScale - letters) < 0.01f) here else Density(here.density, letters), content = inside) // nor does it stand in the card it was opened from
    }
}

/** Only for things that cannot be undone, and for short questions. */
@Composable
fun Ask(title: String, body: String, yes: String, danger: Boolean = true, no: String = "Cancel", onNo: () -> Unit, extra: @Composable (() -> Unit)? = null, onYes: () -> Unit) = Waits { waits ->
    Hanging(title, danger, onNo, onYes, { if (body.isNotEmpty()) Say(body, Type.body, color = Ui.c.text2); if (extra != null) waits(extra) }) { go ->
        Button(no, kind = Btn.TEXT, small = true, onClick = onNo)
        Button(yes, kind = if (danger) Btn.DANGER else Btn.PRIMARY, small = true, onClick = go)
    }
}

/** [part]: a heading above this row, where a long list is in parts. [note]: what it is, where the name does not say it. */
class MenuItem(val text: String, @DrawableRes val icon: Int, val danger: Boolean = false, val part: String? = null, val note: String? = null, val onClick: () -> Unit)

@Composable
fun Menu(items: List<MenuItem>, label: String = "More", @DrawableRes icon: Int = R.drawable.ic_more_vert, tint: Color = Ui.c.text) = Box {
    var open by remember { mutableStateOf(false) }
    IconBtn(icon, label, tint = tint) { open = true }
    MenuCloth(open, { open = false }) {
        items.forEach { x ->
            val color = if (x.danger) Ui.c.danger else Ui.c.text
            x.part?.let { Say(it, Type.caption, Modifier.padding(start = 16.dp, top = 10.dp, bottom = 2.dp).semantics { heading() }, Ui.c.text3) }
            MenuRow(x.text, color, { Glyph(x.icon, tint = if (x.danger) color else Ui.c.text2) }, x.note) { open = false; x.onClick() }
        }
    }
}

/**
 * How high an empty page may be that stands in the list of chats, at most [most]: on a low phone its buttons must be seen above the bar of places, not only
 * after scrolling. The end of the start lays out the same page, so both ask here.
 */
@Composable
internal fun emptyHigh(most: Dp): Dp {
    val here = LocalDensity.current; val bars = WindowInsets.systemBars; val page = LocalWindowInfo.current.containerSize.height
    return minOf(most, maxOf(with(here) { (page - bars.getTop(here) - bars.getBottom(here)).toDp() } - 208.dp, 240.dp)) // without the title, the chips and the bar
}

/** What an empty page says: what belongs here and how to begin. A loose thread runs in and becomes the thing that belongs here ([scene]). On a low page the drawing gives way to the words and the buttons. */
@Composable
fun Empty(
    title: String, body: String, modifier: Modifier = Modifier, action: String? = null, second: String? = null, onSecond: () -> Unit = {},
    /** Off where somebody else draws the thread (the end of the start); [onCord] then tells where it must lie: its top and its height. */
    cord: Boolean = true, onCord: ((Float, Int) -> Unit)? = null, scene: Bare = Bare.LOOP, onClick: () -> Unit = {},
) = Layout({
    val place = if (onCord != null) Modifier.onGloballyPositioned { onCord(it.positionInRoot().y, it.size.height) } else Modifier
    if (cord) BareSign(scene, place) else Spacer(place)
    // On a wide screen the words hang below the loop, on a phone they begin at the edge.
    BoxWithConstraints { Column(Modifier.padding(start = if (maxWidth > 520.dp) maxWidth * 0.42f else 24.dp, end = 24.dp), Arrangement.spacedBy(10.dp)) {
        Say(title, Type.headline, Modifier.semantics { heading() })
        Say(body, Type.body, Modifier.widthIn(max = 420.dp), Ui.c.text2)
        if (action != null) Button(action, Modifier.padding(top = 10.dp).widthIn(max = 420.dp), onClick = onClick)
        if (second != null) Button(second, Modifier.widthIn(max = 420.dp), Btn.OUTLINE, onClick = onSecond)
    } }
}, modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) { (sign, words), room ->
    val w = words.measure(Constraints(maxWidth = room.maxWidth)); val most = (if (second != null) 128.dp else 190.dp).roundToPx() // two buttons need the room
    val free = room.minHeight - w.height; val least = 40.dp.roundToPx()
    // Where not even a low sign has room beside the words and the buttons, it stays away: the last button is not cut off for it.
    val drawn = free >= least || !cord || free < -least
    val s = sign.measure(Constraints.fixed(room.maxWidth, free.coerceIn(least, most))); val above = if (drawn) s.height else 0
    val high = maxOf(room.minHeight, above + w.height)
    layout(room.maxWidth, high) { val top = (high - above - w.height) / 2; if (drawn) s.place(0, top); w.place(0, top + above) }
}

/** Grey rows in the shape of what is coming. */
@Composable
fun Skeleton(rows: Int = 8) = Column(Modifier.fillMaxWidth()) {
    val time = endless(2f, 2400, "load")
    repeat(rows) { i ->
        // The light runs down the rows, one after another, as a hand strokes over cloth.
        Row(Modifier.fillMaxWidth().height(72.dp).padding(horizontal = 16.dp).graphicsLayer { alpha = 0.8f - 0.2f * kotlin.math.cos((time() - i * 0.16f) * Math.PI).toFloat() * (if (time() == 0f) 0f else 1f) }, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Box(Modifier.size(52.dp).clip(Shape.full).background(Ui.c.surface2))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(140.dp, 14.dp).clip(Shape.xs).background(Ui.c.surface2))
                Box(Modifier.size(220.dp, 12.dp).clip(Shape.xs).background(Ui.c.surface2))
            }
        }
    }
}

@Composable
fun Fab(@DrawableRes icon: Int, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = Ui.c
    // While a notice lies where it stands, it stands above the notice.
    val acts = LocalSaid.current; var foot by remember { mutableFloatStateOf(0f) }; val still = Ui.still
    val over = with(LocalDensity.current) { if (acts?.note == null || foot <= acts.noteTop) 0f else foot - acts.noteTop + 2.dp.toPx() }
    val lift by animateFloatAsState(over, if (still) androidx.compose.animation.core.snap() else tween(220, easing = LinearOutSlowInEasing), label = "above the notice")
    Box(modifier.onGloballyPositioned { foot = it.positionInRoot().y + it.size.height }.graphicsLayer { translationY = -lift }.size(60.dp).drawBehind { shade(androidx.compose.ui.graphics.Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, size.width, size.height, androidx.compose.ui.geometry.CornerRadius(20.dp.toPx()))) }, 8.dp.toPx()) }.clip(Shape.fab).background(c.ink).clickable(onClickLabel = label, role = Role.Button, onClick = onClick), Alignment.Center) { Glyph(icon, size = 26.dp, tint = c.onInk, label = label) }
}

@Composable
fun Tint(color: Color, content: @Composable () -> Unit) = CompositionLocalProvider(LocalContentColor provides color, content = content)

// ---- touch

enum class Tap { SEND, LONG, THRESHOLD, PICK, START, LOCK, ERROR }

class Haptics(private val view: View, private val on: () -> Boolean) {
    fun play(t: Tap) {
        if (!on()) return
        val api = android.os.Build.VERSION.SDK_INT
        view.performHapticFeedback(when (t) {
            Tap.SEND, Tap.LOCK -> if (api >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.KEYBOARD_TAP
            Tap.LONG -> HapticFeedbackConstants.LONG_PRESS
            Tap.THRESHOLD -> if (api >= 34) HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE else HapticFeedbackConstants.CONTEXT_CLICK
            Tap.PICK -> HapticFeedbackConstants.VIRTUAL_KEY
            Tap.START -> HapticFeedbackConstants.CONTEXT_CLICK
            Tap.ERROR -> if (api >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS
        })
    }
}

@Composable
fun haptics(): Haptics { val v = LocalView.current; val on = LocalHaptics.current; return remember(v) { Haptics(v) { on } } }
val LocalHaptics = staticCompositionLocalOf { true }

internal val NoPadding = PaddingValues(0.dp)
@Composable internal fun quiet() = remember { MutableInteractionSource() }
internal fun border(c: Color) = BorderStroke(1.dp, c)

/** Keeps clear of the gesture bar. What scrolls away under Android's own three buttons is covered there: see [ButtonGround]. */
@Composable internal fun Modifier.safeBottom(): Modifier {
    val signs = LocalSigns.current ?: LocalHost.current?.signs; val ground = Ui.c.bg
    if (signs != null) androidx.compose.runtime.DisposableEffect(signs, ground) { val mine = Signs.Foot(ground); signs.feet += mine; onDispose { signs.feet -= mine } }
    return windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
}
