package app.relay.ui

import android.graphics.BitmapFactory
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.relay.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream

/** Text that gives Tamil its taller line. Used for everything a person wrote or could write. */
@Composable
fun Say(text: String, style: TextStyle = Type.body, modifier: Modifier = Modifier, color: Color = Color.Unspecified, lines: Int = Int.MAX_VALUE, align: TextAlign? = null) =
    Text(text, modifier, color = color, style = style.forText(text), maxLines = lines, overflow = TextOverflow.Ellipsis, textAlign = align)

@Composable
fun Glyph(@DrawableRes icon: Int, modifier: Modifier = Modifier, size: Dp = 24.dp, tint: Color = LocalContentColor.current, label: String? = null) =
    Icon(painterResource(icon), label, modifier.size(size), tint)

/** A round 48 dp target with a picture. [label] is what a screen reader says and is never optional. */
@Composable
fun IconBtn(@DrawableRes icon: Int, label: String, modifier: Modifier = Modifier, tint: Color = Ui.c.text, enabled: Boolean = true, size: Dp = 24.dp, onClick: () -> Unit) =
    Box(modifier.size(48.dp).clip(Shape.full).clickable(enabled, onClickLabel = label, role = Role.Button, onClick = onClick).alpha(if (enabled) 1f else 0.38f), Alignment.Center) { Glyph(icon, size = size, tint = tint, label = label) }

enum class Btn { PRIMARY, TONAL, TEXT, DANGER }

@Composable
fun Button(text: String, modifier: Modifier = Modifier, kind: Btn = Btn.PRIMARY, small: Boolean = false, enabled: Boolean = true, @DrawableRes icon: Int? = null, busy: Boolean = false, onClick: () -> Unit) {
    val c = Ui.c
    val (bg, fg) = when (kind) { Btn.PRIMARY -> c.fill to c.onFill; Btn.TONAL -> c.container to c.onContainer; Btn.TEXT -> Color.Transparent to c.primary; Btn.DANGER -> c.danger to c.onDanger }
    Box(modifier.defaultMinSize(minHeight = 48.dp), Alignment.Center, propagateMinConstraints = false) {
        Row(
            Modifier.then(if (small || kind == Btn.TEXT) Modifier else Modifier.fillMaxWidth()).heightIn(min = if (small) 36.dp else if (kind == Btn.TEXT) 44.dp else 52.dp).alpha(if (enabled) 1f else 0.38f).clip(Shape.full).background(bg)
                .clickable(enabled && !busy, role = Role.Button, onClick = onClick).padding(horizontal = if (small) 16.dp else 20.dp, vertical = 6.dp),
            Arrangement.Center, Alignment.CenterVertically,
        ) {
            if (busy) { Spinner(18.dp, fg); Spacer(Modifier.size(10.dp)) } else if (icon != null) { Glyph(icon, size = 20.dp, tint = fg); Spacer(Modifier.size(8.dp)) }
            Say(text, Type.label, color = fg, align = TextAlign.Center)
        }
    }
}

/** The app's own waiting sign: a ring that opens and closes, like one drop. */
@Composable
fun Spinner(size: Dp = 24.dp, color: Color = Ui.c.primary) {
    val still = Ui.still
    val t = rememberInfiniteTransition(label = "wait")
    val turn by t.animateFloat(0f, 360f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "turn")
    Canvas(Modifier.size(size).semantics { contentDescription = "Please wait" }) {
        val w = this.size.minDimension / 9
        drawArc(color.copy(alpha = 0.25f), 0f, 360f, false, Offset(w, w), androidx.compose.ui.geometry.Size(this.size.width - 2 * w, this.size.height - 2 * w), style = Stroke(w))
        drawArc(color, if (still) -90f else turn, 100f, false, Offset(w, w), androidx.compose.ui.geometry.Size(this.size.width - 2 * w, this.size.height - 2 * w), style = Stroke(w, cap = androidx.compose.ui.graphics.StrokeCap.Round))
    }
}

/** How much of something is done: the same ring, filled. */
@Composable
fun ProgressRing(share: Float, size: Dp, color: Color = Ui.c.primary, track: Color = color.copy(alpha = 0.25f)) = Canvas(Modifier.size(size)) {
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

internal fun decode(open: () -> InputStream, side: Int): android.graphics.Bitmap? {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    open().use { BitmapFactory.decodeStream(it, null, o) }
    o.inSampleSize = maxOf(1, Integer.highestOneBit(maxOf(1, minOf(o.outWidth, o.outHeight) / side)))
    o.inJustDecodeBounds = false
    return open().use { BitmapFactory.decodeStream(it, null, o) }
}

@Composable
fun picture(ref: String?, side: Int = 256): ImageBitmap? {
    val open = LocalPictures.current
    val key = "$ref/$side"
    return produceState(ref?.let { shelf.get(key) }, key) {
        value = if (ref == null) null else shelf.get(key) ?: withContext(Dispatchers.IO) { runCatching { decode({ open(ref) }, side)?.asImageBitmap() }.getOrNull() }?.also { shelf.put(key, it) }
    }.value
}

/** The person's picture, or their first letter on a quiet colour that belongs to them. */
@Composable
fun Avatar(id: String, name: String, ref: String?, size: Dp, modifier: Modifier = Modifier, group: Boolean = false) {
    val image = picture(ref)
    val (bg, fg) = Ui.c.avatars[Math.floorMod(id.hashCode(), 5)]
    Box(modifier.size(size).clip(Shape.full).background(bg).clearAndSetSemantics { }, Alignment.Center) {
        if (image != null) Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else if (group) Glyph(R.drawable.ic_groups, size = size * 0.5f, tint = fg)
        else {
            val first = remember(name) { name.trim().let { if (it.isEmpty()) "" else android.icu.text.BreakIterator.getCharacterInstance().run { setText(it); it.substring(0, next()) } }.uppercase() }
            val px = with(androidx.compose.ui.platform.LocalDensity.current) { (size * 0.42f).toSp() } // stays inside its circle at any text size
            Text(first, color = fg, style = Type.titleSmall.copy(fontSize = px, lineHeight = px * 1.3f))
        }
    }
}

@Composable fun senderColor(id: String): Color = Ui.c.avatars[Math.floorMod(id.hashCode(), 5)].second

// ---- rings: something arrived

/** Plays one or two rings around its content whenever [pulse] changes. */
@Composable
fun Arrival(pulse: Any?, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val a = remember { Animatable(1f) }
    val b = remember { Animatable(1f) }
    val still = Ui.still
    val c = Ui.c.ring
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(pulse) { if (first) first = false else if (!still) { a.snapTo(0f); a.animateTo(1f, tween(900, easing = LinearOutSlowInEasing)) } }
    LaunchedEffect(pulse) { if (!first && !still) { b.snapTo(0f); b.animateTo(1f, tween(900, 180, LinearOutSlowInEasing)) } }
    Box(modifier.drawBehind {
        for (x in listOf(a.value, b.value)) if (x < 1f) drawCircle(c, size.minDimension / 2 + 18.dp.toPx() * x, alpha = 0.5f * (1 - x), style = Stroke(1.5.dp.toPx()))
    }, Alignment.Center, content = content)
}

/** Rings on still water. [level] (0..1) makes them answer to a voice; frozen when the person wants no movement. */
@Composable
fun Rings(modifier: Modifier = Modifier, inner: Dp = 60.dp, count: Int = 4, period: Int = 1600, moving: Boolean = true, level: Float = 0f, color: Color = Ui.c.ring) {
    val go = moving && !Ui.still
    val t = rememberInfiniteTransition(label = "rings")
    val p by t.animateFloat(0f, 1f, infiniteRepeatable(tween(period * count, easing = LinearEasing), RepeatMode.Restart), label = "phase")
    Canvas(modifier) {
        val r0 = inner.toPx()
        val reach = (size.minDimension / 2 - r0).coerceAtLeast(r0)
        for (i in 0 until count) {
            val x = if (go) (p + i.toFloat() / count) % 1f else (i + 1f) / (count + 1)
            drawCircle(color, r0 + reach * x * (1 + level * 0.15f), alpha = (if (go) 0.55f else 0.4f) * (1 - x) * (0.7f + 0.3f * level), style = Stroke((1.5f + level * 2).dp.toPx()))
        }
    }
}

// ---- layout pieces

/** Top bar: 64 dp, no fill of its own; a hairline shows when content is under it. */
@Composable
fun TopBar(title: String, onBack: (() -> Unit)? = null, modifier: Modifier = Modifier, line: Boolean = false, note: String? = null, actions: @Composable RowScope.() -> Unit = {}) {
    val c = Ui.c
    Row(
        modifier.fillMaxWidth().background(c.bg).drawBehind { if (line) drawLine(c.line, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx()) }
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).heightIn(min = 64.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) IconBtn(R.drawable.ic_arrow_back, "Back", onClick = onBack) else Spacer(Modifier.size(12.dp))
        Column(Modifier.weight(1f).padding(horizontal = 4.dp)) { Say(title, Type.title, Modifier.semantics { heading() }, lines = 1); if (!note.isNullOrEmpty()) Say(note, Type.caption, color = c.text3, lines = 1) }
        actions()
    }
}

@Composable
fun Section(text: String, modifier: Modifier = Modifier) = Text(
    if (text.none { it in '\u0B80'..'\u0BFF' }) text.uppercase() else text,
    modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 8.dp).semantics { heading() }, color = Ui.c.text3, style = Type.labelSmall.copy(letterSpacing = Wide).forText(text),
)

/** A group of rows on one quiet card. */
@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Column(modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(Shape.l).background(Ui.c.surface).border(1.dp, Ui.c.line, Shape.l), content = content)

@Composable fun Line(modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(1.dp).background(Ui.c.line))

@Composable
fun Item(
    title: String, note: String? = null, @DrawableRes icon: Int? = null, modifier: Modifier = Modifier, danger: Boolean = false, enabled: Boolean = true,
    onLong: (() -> Unit)? = null, end: @Composable (RowScope.() -> Unit)? = null, onClick: (() -> Unit)? = null,
) {
    val c = Ui.c
    Row(
        modifier.fillMaxWidth().then(if (onClick != null) Modifier.combinedClickable(enabled = enabled, role = Role.Button, onLongClick = onLong, onClick = onClick) else Modifier.semantics(mergeDescendants = true) { })
            .alpha(if (enabled) 1f else 0.38f).heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
    ) {
        if (icon != null) Glyph(icon, tint = if (danger) c.danger else c.text2)
        Column(Modifier.weight(1f)) {
            Say(title, Type.titleSmall, color = if (danger) c.danger else c.text)
            if (!note.isNullOrEmpty()) Say(note, Type.bodySmall, color = c.text2)
        }
        end?.invoke(this)
    }
}

@Composable
fun Toggle(title: String, note: String? = null, on: Boolean, enabled: Boolean = true, @DrawableRes icon: Int? = null, onChange: (Boolean) -> Unit) = Item(
    title, note, icon, Modifier.toggleable(on, enabled = enabled, role = Role.Switch, onValueChange = onChange), enabled = enabled,
    end = {
        Switch(on, null, enabled = enabled, colors = SwitchDefaults.colors(checkedThumbColor = Ui.c.onFill, checkedTrackColor = Ui.c.fill, checkedBorderColor = Ui.c.fill, uncheckedThumbColor = Ui.c.lineStrong, uncheckedTrackColor = Ui.c.surface2, uncheckedBorderColor = Ui.c.lineStrong))
    },
)

@Composable
fun Choice(title: String, note: String? = null, on: Boolean, enabled: Boolean = true, onClick: () -> Unit) =
    Item(title, note, modifier = Modifier.selectable(on, enabled = enabled, role = Role.RadioButton, onClick = onClick), enabled = enabled, end = { RadioButton(on, null) })

@Composable
fun Chip(text: String, on: Boolean = false, @DrawableRes icon: Int? = null, count: Int = 0, modifier: Modifier = Modifier, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    val c = Ui.c
    Box(modifier.defaultMinSize(minHeight = 48.dp), Alignment.Center) {
        Row(
            Modifier.heightIn(min = 32.dp).clip(Shape.full).background(if (on) c.container else Color.Transparent).then(if (on) Modifier else Modifier.border(1.dp, c.lineStrong, Shape.full))
                .combinedClickable(role = Role.Tab, onLongClick = onLong, onClick = onClick).semantics { selected = on }.padding(horizontal = 12.dp, vertical = 5.dp),
            Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
        ) {
            if (icon != null) Glyph(icon, size = 16.dp, tint = if (on) c.onContainer else c.text2)
            Say(text, Type.label.copy(fontSize = Type.bodySmall.fontSize), color = if (on) c.onContainer else c.text, lines = 1)
            if (count > 0) Text("$count", color = if (on) c.onContainer else c.primary, style = Type.meta)
        }
    }
}

@Composable
fun Badge(n: Int, modifier: Modifier = Modifier) = Box(modifier.defaultMinSize(22.dp, 22.dp).clip(Shape.full).background(Ui.c.fill).padding(horizontal = 6.dp), Alignment.Center) {
    Text(if (n > 999) "999+" else "$n", color = Ui.c.onFill, style = Type.meta.copy(fontWeight = androidx.compose.ui.text.font.FontWeight(650)))
}

/** One field for all typing: name, search, notes. */
@Composable
fun Field(
    value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, hint: String = "", note: String? = null, bad: Boolean = false, single: Boolean = true, lines: Int = 6,
    keyboard: KeyboardOptions = KeyboardOptions.Default, actions: KeyboardActions = KeyboardActions.Default, start: @Composable (() -> Unit)? = null, end: @Composable (() -> Unit)? = null,
    visual: androidx.compose.ui.text.input.VisualTransformation = androidx.compose.ui.text.input.VisualTransformation.None,
) = Column(modifier.fillMaxWidth()) {
    val c = Ui.c
    var focused by remember { mutableStateOf(false) }
    if (label.isNotEmpty()) Say(label, Type.label, Modifier.padding(bottom = 6.dp), c.text2)
    BasicTextField(
        value, onChange, Modifier.fillMaxWidth().semantics { contentDescription = label.ifEmpty { hint } }.onFocusChanged { focused = it.isFocused }, textStyle = Type.body.forText(value).copy(color = c.text), singleLine = single, maxLines = if (single) 1 else lines,
        cursorBrush = SolidColor(c.primary), keyboardOptions = keyboard, keyboardActions = actions, visualTransformation = visual,
        decorationBox = { inner ->
            Row(Modifier.heightIn(min = 52.dp).clip(Shape.m).background(c.surface).border(if (focused || bad) 2.dp else 1.dp, if (bad) c.danger else if (focused) c.primary else c.lineStrong, Shape.m).padding(horizontal = 16.dp, vertical = 12.dp),
                Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                start?.invoke()
                Box(Modifier.weight(1f), Alignment.CenterStart) { if (value.isEmpty() && hint.isNotEmpty()) Say(hint, Type.body, color = c.text3, lines = 1); inner() }
                end?.invoke()
            }
        },
    )
    if (note != null) Say(note, Type.caption, Modifier.padding(top = 6.dp, start = 4.dp), if (bad) c.danger else c.text2)
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(onClose: () -> Unit, full: Boolean = true, content: @Composable ColumnScope.() -> Unit) = ModalBottomSheet(
    onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = full), shape = Shape.sheet, containerColor = Ui.c.surface, contentColor = Ui.c.text, scrimColor = Ui.c.scrim,
    dragHandle = { Box(Modifier.padding(vertical = 10.dp).size(36.dp, 4.dp).clip(Shape.full).background(Ui.c.lineStrong)) },
) { Column(Modifier.navigationBarsPadding().padding(bottom = 12.dp), content = content) }

/** Only for things that cannot be undone, and for short questions. */
@Composable
fun Ask(title: String, body: String, yes: String, danger: Boolean = true, no: String = "Cancel", onNo: () -> Unit, extra: @Composable (() -> Unit)? = null, onYes: () -> Unit) = AlertDialog(
    onNo, confirmButton = { Button(yes, kind = if (danger) Btn.DANGER else Btn.PRIMARY, small = true, onClick = onYes) }, dismissButton = { Button(no, kind = Btn.TEXT, small = true, onClick = onNo) },
    title = { Say(title, Type.title) }, text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { if (body.isNotEmpty()) Say(body, Type.body, color = Ui.c.text2); extra?.invoke() } },
    shape = Shape.xl, containerColor = Ui.c.surface, titleContentColor = Ui.c.text,
)

class MenuItem(val text: String, @DrawableRes val icon: Int, val danger: Boolean = false, val onClick: () -> Unit)

@Composable
fun Menu(items: List<MenuItem>, label: String = "More", @DrawableRes icon: Int = R.drawable.ic_more_vert) = Box {
    var open by remember { mutableStateOf(false) }
    IconBtn(icon, label) { open = true }
    DropdownMenu(open, { open = false }, containerColor = Ui.c.surface, shape = Shape.m) {
        items.forEach { x ->
            val color = if (x.danger) Ui.c.danger else Ui.c.text
            DropdownMenuItem({ Say(x.text, Type.body, color = color) }, { open = false; x.onClick() }, leadingIcon = { Glyph(x.icon, tint = if (x.danger) color else Ui.c.text2) })
        }
    }
}

/** An empty place says what belongs here and how to begin. */
@Composable
fun Empty(title: String, body: String, modifier: Modifier = Modifier, action: String? = null, onClick: () -> Unit = {}) = Column(modifier.fillMaxSize().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
    Box(Modifier.size(120.dp), Alignment.Center) { Rings(Modifier.fillMaxSize(), inner = 14.dp, count = 3, moving = false); Glyph(R.drawable.mark, size = 28.dp, tint = Ui.c.primary) }
    Spacer(Modifier.height(20.dp))
    Say(title, Type.title, align = TextAlign.Center)
    Spacer(Modifier.height(8.dp))
    Say(body, Type.body, Modifier.widthIn(max = 360.dp), Ui.c.text2, align = TextAlign.Center)
    if (action != null) { Spacer(Modifier.height(20.dp)); Button(action, Modifier.widthIn(max = 320.dp), onClick = onClick) }
}

/** Grey rows in the shape of what is coming. */
@Composable
fun Skeleton(rows: Int = 8) = Column(Modifier.fillMaxWidth()) {
    val still = Ui.still
    val a by rememberInfiniteTransition(label = "load").animateFloat(0.6f, 1f, infiniteRepeatable(tween(1200), RepeatMode.Reverse), label = "alpha")
    repeat(rows) {
        Row(Modifier.fillMaxWidth().height(72.dp).padding(horizontal = 16.dp).alpha(if (still) 0.8f else a), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Box(Modifier.size(52.dp).clip(Shape.full).background(Ui.c.surface2))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(140.dp, 14.dp).clip(Shape.xs).background(Ui.c.surface2))
                Box(Modifier.size(220.dp, 12.dp).clip(Shape.xs).background(Ui.c.surface2))
            }
        }
    }
}

@Composable
fun Fab(@DrawableRes icon: Int, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) = androidx.compose.material3.FloatingActionButton(
    onClick, modifier.size(56.dp), Shape.fab, Ui.c.container, Ui.c.onContainer,
) { Glyph(icon, label = label) }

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

/** Keeps clear of the gesture bar. */
@Composable internal fun Modifier.safeBottom() = windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
