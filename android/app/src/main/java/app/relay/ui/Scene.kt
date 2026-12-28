package app.relay.ui

import kotlin.math.hypot
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemBars
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import app.relay.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

// The stage of every place: a large dyed cloth hangs over it, in pleats, with something true woven in. The list comes out from under its hem.

// ---- the light of the hour

/** What light falls on the cloth. [at]: the hour of the day, 0 to 24. The sun and the moon stand where the hour puts them. */
@Immutable
class Daylight(val at: Float) {
    val day = at >= 6f && at < 19.5f
    /** Morning, noon, evening and night have a light of their own; between them it changes slowly. */
    val tint: Color = run {
        val i = KEYS.indexOfLast { it.first <= at }.coerceIn(0, KEYS.size - 2); val (a, x) = KEYS[i]; val (b, y) = KEYS[i + 1]
        androidx.compose.ui.graphics.lerp(x, y, ((at - a) / (b - a)).coerceIn(0f, 1f))
    }
    /** Where it stands on its way, 0 to 1 from left to right, and how high, 0 to 1. */
    val along = if (day) (at - 6f) / 13.5f else (if (at >= 19.5f) at - 19.5f else at + 4.5f) / 10.5f
    val high = sin(PI.toFloat() * along)

    companion object {
        private val KEYS = listOf(0f to Color(0.66f, 0.72f, 0.95f), 5f to Color(0.66f, 0.72f, 0.95f), 7f to Color(1f, 0.88f, 0.76f), 10.5f to Color.White, 15.5f to Color.White, 18.3f to Color(1f, 0.80f, 0.66f), 20.5f to Color(0.70f, 0.74f, 0.95f), 24f to Color(0.66f, 0.72f, 0.95f))
        /** Tests hold the hour fast: a picture must not depend on when it was taken. */
        internal var held by mutableStateOf<Float?>(null)
        fun now(): Float = held ?: java.time.LocalTime.now().let { it.hour + it.minute / 60f }
    }
}

/** The light of this hour. It is looked at when the page comes and when the app comes back, not all the time. */
@Composable
internal fun rememberDaylight(): Daylight {
    var x by remember(Daylight.held) { mutableStateOf(Daylight(Daylight.now())) }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_START) { val n = Daylight.now(); if (abs(n - x.at) > 0.1f) x = Daylight(n) }
    return x
}

// ---- what is woven in

/** The picture in the cloth: the sign of a place, or the line somebody drew for themselves. */
@Immutable
sealed interface Figure {
    data class Icon(@param:DrawableRes val res: Int) : Figure
    data class Mark(val id: String) : Figure
}

/** So many threads high and wide is a figure. */
private const val STITCHES = 54

/** The figure as the loom needs it: one point for every crossing of two threads. */
@Composable
private fun rememberStitches(f: Figure): ImageBitmap {
    val painter = (f as? Figure.Icon)?.let { painterResource(it.res) }
    val lines = (f as? Figure.Mark)?.let { LocalLooks.current.lines(it.id) }
    return remember(f, lines) {
        ImageBitmap(STITCHES + 4, STITCHES + 4).also { b ->
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(b), Size(b.width.toFloat(), b.height.toFloat())) {
                translate(2f, 2f) {
                    val whole = Size(STITCHES.toFloat(), STITCHES.toFloat())
                    if (painter != null) with(painter) { draw(whole, 1f, ColorFilter.tint(Color.White)) }
                    else if (lines != null) CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, drawContext.canvas, whole) { sign(lines, Color.White, 5.2f) }
                }
            }
        }
    }
}

// ---- the cloth

private const val DRAPE = """
uniform float2 uBox; uniform float2 uSpan; uniform float uDp; uniform float uCell; uniform float4 uMove; uniform float4 uSun; uniform float3 uTint; uniform float3 uRun; uniform float2 uFig; uniform float uFigLight; uniform float4 uWords; uniform float4 uNote; uniform float uNight;
layout(color) uniform half4 uDye; layout(color) uniform half4 uOld; layout(color) uniform half4 uThread; layout(color) uniform half4 uGlow;
uniform shader uFigure;
float hash(float n) { return fract(sin(n) * 43758.5453); }
float beside(float4 r, float2 p) { float2 d = max(r.xy - p, p - r.zw); return smoothstep(0.0, 12.0 * uDp, max(d.x, d.y)); }
half4 main(float2 p) {
    float W = uBox.x; float H = max(uBox.y, 1.0); float wide = max(uSpan.y - uSpan.x, 1.0);
    float bunch = 1.0 - wide / W; float gather = uMove.x; float v = clamp(p.y / H, 0.0, 1.3);
    float swing = uMove.y * v * v + uMove.z * sin(v * 7.0 - uMove.w * 24.0) * v;
    float x = (p.x - uSpan.x) * W / wide - swing;
    float a = x / (8.6 * uDp) + 1.25 * sin(x / (83.0 * uDp)) + 0.5 * sin(x / (37.0 * uDp) + 2.0);
    float deep = mix(0.22, 1.0, smoothstep(0.05, 1.0, v)) * (1.0 - 0.45 * gather) + bunch * 0.9;
    float hem = H + uDp * ((4.6 * sin(a) + 3.0 * sin(x / (61.0 * uDp) + 0.7)) * (1.0 - 0.7 * gather) + 3.0 * bunch * sin(a)) + abs(uMove.z) * 0.5 * sin(x / (30.0 * uDp) - uMove.w * 20.0);
    float ragged = 2.5 * uDp * sin(p.y / (19.0 * uDp)) * step(0.001, bunch);
    float sides = smoothstep(uSpan.x - 0.7, uSpan.x + 0.7, p.x + (uSpan.x > 0.5 ? ragged : 1.5)) * (1.0 - smoothstep(uSpan.y - 0.7, uSpan.y + 0.7, p.x + (uSpan.y < W - 0.5 ? ragged : -1.5)));
    float inside = clamp(hem - p.y + 0.5, 0.0, 1.0);
    float low = max(p.y - hem, 0.0) / uDp; float crest = 0.5 + 0.5 * sin(a); float under = low / 20.0;
    float ends = smoothstep(-14.0 * uDp, 10.0 * uDp, p.x - uSpan.x) * smoothstep(-14.0 * uDp, 10.0 * uDp, uSpan.y - p.x);
    half4 below = half4(0.0, 0.0, 0.0, half(0.30 * exp(-3.2 * under) * smoothstep(1.35, 0.6, under) * ends));
    if (uNight > 0.0) {
        float fades = clamp(1.0 - low / (28.0 * mix(0.75, 1.0, crest)), 0.0, 1.0); float glow = uNight * mix(0.7, 1.0, crest) * pow(fades, 1.4) * ends;
        below = half4(half3(float3(uGlow.rgb) * glow), half(glow));
    }
    if (inside * sides < 0.004) return below;
    float2 q = float2(x, p.y + 1.6 * uDp * sin(a) * deep);
    float2 g = q / uCell; float2 cell = floor(g); float2 f = fract(g); float2 mid = (cell + 0.5) * uCell;
    float fig = step(0.5, float(uFigure.eval(cell - uFig + 0.5).a)) * uFigLight * mix(0.22, 1.0, min(beside(uWords, p), beside(uNote, p)));
    float lit = 0.0;
    if (uSun.z > 0.5) {
        float2 to = mid - uSun.xy; float d = length(to) / uSun.z; float veil = mod(cell.x + 2.0 * cell.y, 5.0) / 5.0;
        if (uSun.w > 0.5) {
            float ray = step(fract(atan(to.y, to.x) * 1.9099 + 0.22), 0.44) * step(1.38, d) * step(d, 2.05);
            lit = max(step(d, 1.0), ray) * 0.86; lit = max(lit, step(veil + 0.02, 0.62 * exp(-1.1 * max(d - 1.0, 0.0))) * 0.20);
        } else {
            lit = step(d, 1.0) * step(0.84, length(to - float2(0.46, -0.30) * uSun.z) / uSun.z) * 0.86;
            lit = max(lit, step(veil + 0.02, 0.42 * exp(-1.0 * max(d - 1.0, 0.0))) * 0.16);
            lit = max(lit, step(0.9955, hash(cell.x * 7.31 + cell.y * 113.7)) * step(v, 0.66) * 0.72);
        }
    }
    float over = mod(cell.x + cell.y + step(0.01, fig + lit), 2.0);
    float warp = smoothstep(0.0, 0.28, f.x) * (1.0 - smoothstep(0.72, 1.0, f.x)); float weft = smoothstep(0.0, 0.28, f.y) * (1.0 - smoothstep(0.72, 1.0, f.y));
    float weave = 0.87 + 0.13 * mix(weft, warp, over) + (hash(cell.x * 17.0 + cell.y * 3.0) - 0.5) * 0.05;
    float from = clamp((uSun.x / W - 0.5) * -3.0, -1.0, 1.0); float valley = 0.5 - 0.5 * sin(a);
    float shade = 1.0 - deep * (0.15 * (0.5 - 0.5 * cos(a) * from) + 0.27 * valley * valley);
    if (uNight > 0.0) shade *= 1.0 + 0.08 * crest * crest * (0.4 + 0.6 * deep);
    float tuck = 4.0 * gather * (1.0 - gather) * smoothstep(0.15, 0.9, v) + 0.55 * gather * smoothstep(0.70, 1.0, v);
    shade *= 1.0 - 0.30 * tuck * (0.5 + 0.5 * cos(v * 27.0 + 1.3 * sin(x / (58.0 * uDp))));
    shade *= mix(0.86, 1.0, smoothstep(0.0, 0.22, v)) * weave; shade *= 1.0 - 0.35 * smoothstep(5.0 * uDp, 0.0, hem - p.y);
    float3 dye = float3(uDye.rgb);
    if (uRun.z >= 0.0) {
        float d = distance(p, uRun.xy) + (hash(cell.y * 3.7) - 0.5) * 34.0 * uDp + (hash(cell.x * 5.1 + 9.0) - 0.5) * 22.0 * uDp + 12.0 * uDp * sin(cell.x * 0.21 + cell.y * 0.13);
        float wet = smoothstep(uRun.z, uRun.z - 9.0 * uDp, d); dye = mix(float3(uOld.rgb), dye, wet) * (1.0 - 0.34 * exp(-abs(d - uRun.z) / (13.0 * uDp)));
    }
    float3 thread = float3(uThread.rgb);
    float3 c = mix(dye * uTint, thread * mix(float3(1.0), uTint, 0.6), max(fig, lit)) * shade;
    float seam = smoothstep(1.5 * uDp, 0.7 * uDp, abs(hem - 10.0 * uDp - p.y)) * step(fract(x / (12.0 * uDp)), 0.62);
    c = mix(c, thread * 0.95 * shade, seam * 0.9);
    float cover = inside * sides;
    return half4(half3(c * cover) + below.rgb * half(1.0 - cover), half(cover) + below.a * half(1.0 - cover));
}
"""

@RequiresApi(33)
private class Loomed { val shader = RuntimeShader(DRAPE); val brush = ShaderBrush(shader) }

/** At night no shadow is seen on a dark page. What tells there that a cloth hangs before it is the light its dye throws below the hem: so strong at a crest, and so far. Words that stand in it are still read. */
internal const val GLOW = 0.20f
internal val GLOW_FAR = 28.dp
/** That light from the edge of the cloth (0) to where it ends (1), for a straight edge. */
internal fun lightOf(dye: Dye): Array<Pair<Float, Color>> = Array(9) { i -> val u = i / 8f; u to dye.solid.copy(alpha = 0.9f * GLOW * (1f - u).pow(1.4f)) }

/** From 0 at [from] to 1 at [to], without a corner at either end. */
private fun eased(from: Float, to: Float, x: Float) = ((x - from) / (to - from)).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
/** The shadow by day, from the edge of the cloth (0) to where it ends (1), for a straight edge. */
internal val SHADE: Array<Pair<Float, Color>> = Array(9) { i -> val u = i / 8f; u to Color.Black.copy(alpha = 0.22f * exp(-3.2f * 1.35f * u) * eased(1f, 0.45f, u)) }

/** So much is left of the figure where letters lie on it, and so far beside them it is whole again. */
private const val PALE = 0.22f
private val CLEAR = 12.dp
/** The size of a thread of the large cloths. */
private val CELL = 3.dp

/** All that a cloth needs to be drawn in one moment. Read while drawing only. */
internal class Hang(
    val high: Float, val left: Float, val right: Float, val gather: Float, val sway: Float, val wave: Float, val time: Float,
    val run: Float = -1f, val runAt: Offset = Offset.Zero, val old: Color = Color.Transparent,
    /** A closed curtain over the whole page: no sky and no figure in it. */
    val whole: Boolean = false,
    /** Where the title begins: sun and moon stay above it, smaller where there is little room. */
    val roof: Float = Float.MAX_VALUE,
    /** Where the title lies, and the words below it: the figure is paler there. */
    val words: Rect = Rect.Zero, val note: Rect = Rect.Zero,
    /** Between what is touched at the top at the left (x) and at the right (y): there the sun and the moon have their way. */
    val sky: Offset = Offset(0f, Float.MAX_VALUE),
)

/** Half of the sun's disc: whole with its rays (twice as far out) between the edge of the screen and the title, and no sun at all where only a dot would be left. */
internal fun sunSize(full: Float, roof: Float) = minOf(full, roof / 4.6f).let { if (it < full * 0.4f) 0f else it }

/** How far to the right it stands: on its way through the day, but whole with its rays beside what is touched at the top. White signs on a white sun are not seen. */
internal fun sunAt(along: Float, width: Float, r: Float, sky: Offset): Float { val low = sky.x + 2f * r; return (width * (0.13f + 0.47f * along)).coerceIn(low, maxOf(low, sky.y - 2f * r)) }

/** How low its middle stands: it rises and sets with the hem of a cloth so [high], [up] is 1 at noon. Above the title, and never out of the screen: on a phone that is not very high only the lower half was left at noon. A ray that touches the edge looks cut off, so there is some air above it. */
internal fun sunLow(high: Float, up: Float, roof: Float, r: Float, dp: Float) = minOf(high - 122f * dp - up * high * 0.2f, roof - r * 2.2f).coerceAtLeast(r * 2.4f)

/** Tests look at the cloth of the older phones with it. */
internal var plain = false

/** Large cloth in pleats over the upper part of the page, with its shadow on what lies below it, or, at [night], its light. Below Android 13 the same picture is put together from a woven tile and lines. */
internal class Drapery(private val dye: Dye, private val light: Daylight, private val stitches: ImageBitmap, private val night: Boolean = false) {
    private val loom: Any? = if (Build.VERSION.SDK_INT >= 33 && !plain) runCatching { Loomed().also { it.shader.setInputShader("uFigure", BitmapShader(stitches.asAndroidBitmap(), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)) } }.getOrNull() else null
    private val tile by lazy { ShaderBrush(ImageShader(tile(dye.cloth, 3), TileMode.Repeated, TileMode.Repeated)) }

    fun DrawScope.draw(h: Hang) {
        if (h.high < 1f || h.right - h.left < 1f) return
        val c = CELL.toPx(); val open = 1f - h.gather
        val r = sunSize(21.dp.toPx(), minOf(h.roof, h.sky.y - h.sky.x)) * open.coerceIn(0f, 1f).let { if (h.high < 150.dp.toPx() || h.whole) 0f else it }
        val sun = Offset(sunAt(light.along, size.width, r, h.sky), sunLow(h.high, light.high, h.roof, r, density))
        val fig = Offset((size.width - 164.dp.toPx()) / c, (h.high - 172.dp.toPx()) / c)
        val shows = if (h.whole) 0f else 0.24f * ((open - 0.15f) / 0.85f).coerceIn(0f, 1f)
        if (Build.VERSION.SDK_INT >= 33 && loom is Loomed) loom.shader.let { s ->
            s.setFloatUniform("uBox", size.width, h.high); s.setFloatUniform("uSpan", h.left, h.right); s.setFloatUniform("uDp", density); s.setFloatUniform("uCell", c)
            s.setFloatUniform("uMove", h.gather, h.sway, h.wave, h.time); s.setFloatUniform("uSun", sun.x, sun.y, r, if (light.day) 1f else 0f); s.setFloatUniform("uTint", light.tint.red, light.tint.green, light.tint.blue)
            s.setFloatUniform("uRun", h.runAt.x, h.runAt.y, h.run); s.setFloatUniform("uFig", kotlin.math.floor(fig.x), kotlin.math.floor(fig.y)); s.setFloatUniform("uFigLight", shows)
            s.setFloatUniform("uWords", h.words.left, h.words.top, h.words.right, h.words.bottom); s.setFloatUniform("uNote", h.note.left, h.note.top, h.note.right, h.note.bottom)
            s.setColorUniform("uDye", dye.cloth.toArgb()); s.setColorUniform("uOld", (if (h.run >= 0f) h.old else dye.cloth).toArgb()); s.setColorUniform("uThread", dye.onCloth.toArgb())
            s.setFloatUniform("uNight", if (night) GLOW else 0f); s.setColorUniform("uGlow", dye.solid.toArgb())
            // Only as wide as the cloth hangs: while the room turns there are two of them, and each point of them costs.
            val from = (h.left - 16.dp.toPx()).coerceAtLeast(0f); val to = (h.right + 16.dp.toPx()).coerceAtMost(size.width)
            drawRect(loom.brush, Offset(from, 0f), Size(to - from, h.high + (if (night) 40 else 32).dp.toPx()))
        } else byHand(h, sun, r, fig * c, shows)
    }

    /** The same without the shader: pleats as soft strips, the hem as a line cut out of the tile. */
    private fun DrawScope.byHand(h: Hang, sun: Offset, r: Float, fig: Offset, shows: Float) {
        val dp = density; val wide = h.right - h.left; val n = 64
        /** The hem, or a line [low] below it, further under a crest than under a valley. */
        fun Path.edge(low: Float, begins: Boolean) { for (i in 0..n) { val x = wide * i / n; val s = sin(x / (8.6f * dp)); val y = h.high + dp * (4.6f * s + 3f * sin(x / (61f * dp) + 0.7f)) * (1f - 0.7f * h.gather) + low * (0.86f + 0.14f * s); if (i == 0 && begins) moveTo(h.left, y) else lineTo(h.left + x, y) } }
        /** The cloth from [top] down to there. */
        fun cut(top: Float = 0f, low: Float = 0f) = Path().apply { moveTo(h.left, top); edge(low, false); lineTo(h.right, top); close() }
        val hem = cut(); val whole = Size(size.width, h.high + 12f * dp) // it hangs a little lower than its box
        if (night) {
            val m = 10
            fun left(k: Int): Float = (1f - k / m.toFloat()).pow(1.4f)
            for (k in 1..m) drawPath(cut(h.high - 12f * dp, GLOW_FAR.toPx() * k / m), dye.solid.copy(alpha = 0.9f * GLOW * (left(k - 1) - left(k))))
        } else for (k in 1..5) translate(0f, k * 3f * dp) { drawPath(hem, Color.Black.copy(alpha = 0.045f)) }
        clipPath(hem) {
            drawRect(tile, size = whole); val t = light.tint; drawRect(Color(t.red, t.green, t.blue), size = whole, blendMode = BlendMode.Modulate)
            if (shows > 0f) {
                val large = Size(stitches.width * CELL.toPx(), stitches.height * CELL.toPx()); val soft = CLEAR.toPx(); val rings = 6
                fun figure(share: Float) = drawImage(stitches, dstOffset = IntOffset(fig.x.roundToInt(), fig.y.roundToInt()), dstSize = IntSize(large.width.roundToInt(), large.height.roundToInt()), alpha = shows * share, colorFilter = ColorFilter.tint(dye.onCloth), filterQuality = FilterQuality.None)
                fun near(k: Int) = Path().apply { addRect(h.words.inflate(soft * k / rings)); addRect(h.note.inflate(soft * k / rings)) }
                if (listOf(h.words, h.note).none { it.inflate(soft).overlaps(Rect(fig, large)) }) figure(1f) else {
                    clipPath(near(rings), ClipOp.Difference) { figure(1f) }
                    for (k in 1..rings) clipPath(near(k)) { clipPath(near(k - 1), ClipOp.Difference) { figure(PALE + (1f - PALE) * eased(0f, 1f, (k - 0.5f) / rings)) } }
                    clipPath(near(0)) { figure(PALE) }
                }
            }
            if (r > 0f) {
                drawCircle(dye.onCloth.copy(alpha = 0.10f), r * 1.8f, sun)
                val disc = Path().apply { addOval(Rect(sun, r)) }
                if (!light.day) disc.op(disc, Path().apply { addOval(Rect(sun + Offset(0.46f * r, -0.30f * r), r * 0.84f)) }, androidx.compose.ui.graphics.PathOperation.Difference)
                drawPath(disc, dye.onCloth.copy(alpha = 0.86f))
                if (light.day) for (i in 0..11) { val a = i * PI.toFloat() / 6; val to = Offset(cos(a), sin(a)); drawLine(dye.onCloth.copy(alpha = 0.86f), sun + to * (r * 1.4f), sun + to * (r * 2f), 3f * dp) }
            }
            var x = 0f; var k = 0
            while (x < wide) { val w = (13f + 9f * sin(k * 1.7f)) * dp; val s = h.sway; drawPath(Path().apply { moveTo(h.left + x, 0f); lineTo(h.left + x + w * 0.4f, 0f); lineTo(h.left + x + w * 0.8f + s, h.high * 1.1f); lineTo(h.left + x - w * 0.2f + s, h.high * 1.1f); close() }, Color.Black.copy(alpha = 0.11f))
                if (night) { val b = h.left + x + 18f * dp; drawPath(Path().apply { moveTo(b, 0f); lineTo(b + 9f * dp, 0f); lineTo(b + 13f * dp + s, h.high * 1.1f); lineTo(b - 2f * dp + s, h.high * 1.1f); close() }, dye.solid.copy(alpha = 0.09f)) } // the crest beside the valley
                x += 54f * dp * wide / size.width; k++ }
            translate(0f, -10f * dp) { drawPath(Path().apply { edge(0f, true) }, dye.onCloth.copy(alpha = 0.86f), style = Stroke(1.7f * dp, pathEffect = PathEffect.dashPathEffect(floatArrayOf(7.4f * dp, 4.6f * dp)))) }
        }
    }

    private fun tile(c: Color, k: Int): ImageBitmap {
        val b = android.graphics.Bitmap.createBitmap(4 * k, 4 * k, android.graphics.Bitmap.Config.ARGB_8888)
        fun shade(f: Float) = Color(c.red * f, c.green * f, c.blue * f).toArgb()
        for (y in 0 until 4 * k) for (x in 0 until 4 * k) { val i = x / (2 * k); val j = y / (2 * k); val along = if ((i + j) % 2 == 0) x % (2 * k) else y % (2 * k); b.setPixel(x, y, shade(if (along == 0) 0.86f else if ((i + j) % 2 == 0) 0.98f else 0.94f)) }
        return b.asImageBitmap()
    }
}

/** What a cloth throws on the page below it: by day its shadow, at night the light of its dye. For cloths that are not the large one. It is drawn outside of what it belongs to: put it before a `clip`. */
@Composable
internal fun Modifier.castBelow(dye: Dye, high: Dp = 28.dp): Modifier {
    val night = (LocalPaper.current ?: Ui.c).dark; val page = LocalWindowInfo.current.containerSize.width
    return drawWithCache {
        val far = high.toPx()
        val stops = if (night) lightOf(dye) else SHADE
        val fall = Brush.verticalGradient(*stops, startY = size.height, endY = size.height + far)
        // A cloth that is narrower than the page lies on it: what it throws ends softly within its sides. In narrow pieces, whole pixels wide, so that no seam shows between two of them.
        val edge = if (size.width >= page - 1f) 0f else minOf(14.dp.toPx(), size.width * 0.4f); val piece = 2.dp.roundToPx().coerceAtLeast(1)
        fun ends(x: Float) = if (edge <= 0f) 1f else eased(0f, edge, x) * eased(0f, edge, size.width - x)
        val a = kotlin.math.ceil(edge).toInt(); val b = kotlin.math.floor(size.width - edge).toInt().coerceAtLeast(a); val right = kotlin.math.ceil(size.width).toInt()
        onDrawBehind {
            fun put(from: Int, to: Int) { if (to > from) drawRect(fall, Offset(from.toFloat(), size.height), Size((to - from).toFloat(), far), alpha = ends((from + to) / 2f)) }
            for (x in 0 until a step piece) put(x, minOf(x + piece, a))
            put(a, b)
            for (x in b until right step piece) put(x, minOf(x + piece, right))
        }
    }
}

// ---- how the cloth moves

/** The cloth of one place: how far it is gathered, and its swinging. Moves only when something moves it, and comes to rest. */
@Stable
class HeadCloth(private val kept: FloatArray, private val scope: CoroutineScope, private val still: Boolean, private val feel: () -> Unit) {
    private val gathered = mutableFloatStateOf(kept[0])
    /** 0: hangs open, 1: gathered into the slim bar. Kept when another page lies over this one. */
    var gather: Float get() = gathered.floatValue; private set(v) { gathered.floatValue = v; kept[0] = v }
    /** How far it is pulled down beyond its length, in pixels. */
    var pull by mutableFloatStateOf(0f); private set
    var sway by mutableFloatStateOf(0f); private set
    /** Seconds since it was plucked; below 0 it hangs still. */
    var struck by mutableFloatStateOf(-1f); private set
    internal var fall = 0f // how much longer it is when it hangs open; set by the layout
    internal var dp = 1f
    internal var roof = 0f // where the title begins; set by the layout
    internal var words by mutableStateOf(Rect.Zero) // where it lies on the page, and the words below it; the figure is drawn anew when they are others
    internal var note by mutableStateOf(Rect.Zero)
    internal var sky by mutableStateOf(Offset(0f, Float.MAX_VALUE)) // from the arrow at the left to the keys at the right
    private var speed = 0f; private var swinging: Job? = null; private var letting: Job? = null; private var felt = false

    /** The wave that runs down a cloth that was plucked. */
    val wave get() = if (struck < 0) 0f else 9f * dp * exp(-4.2f * struck)

    fun pluck() { if (still) return; struck = 0f; run() }

    /** Whoever scrolls pulls at the hem: the pleats lag behind and swing out. */
    private fun kick(dy: Float) { if (still || dy == 0f) return; speed = (speed + dy * 5.5f).coerceIn(-260f * dp, 260f * dp); run() }

    private fun run() {
        if (swinging?.isActive == true) return
        swinging = scope.launch {
            var was = withFrameNanos { it }
            while (true) {
                val now = withFrameNanos { it }; val t = ((now - was) / 1e9f).coerceIn(0f, 0.034f); was = now
                if (struck >= 0) { struck += t; if (struck > 1.1f) struck = -1f }
                speed += (-190f * sway - 7.5f * speed) * t; sway = (sway + speed * t).coerceIn(-26f * dp, 26f * dp)
                if (struck < 0 && abs(sway) < 0.4f && abs(speed) < 5f) { sway = 0f; speed = 0f; break }
            }
        }
    }

    /** Gathers or opens by itself, as when the keyboard comes. */
    fun to(share: Float) { letting?.cancel(); if (gather == share) return; letting = scope.launch { if (still) gather = share else androidx.compose.animation.core.animate(gather, share, animationSpec = Motion.soft()) { v, _ -> gather = v.coerceIn(0f, 1f) } } }

    private fun take(dy: Float): Float { // up: gathers; down: falls open. What it used of the way
        if (fall <= 0f) return 0f
        val was = gather; gather = (was - dy / fall).coerceIn(0f, 1f); return (was - gather) * fall
    }

    val scroll = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (available.y >= 0f) return Offset.Zero
            letting?.cancel(); kick(available.y)
            val slack = minOf(pull, -available.y); pull -= slack
            return Offset(0f, -slack + take(available.y + slack))
        }
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (consumed.y > 0f) kick(consumed.y)
            if (available.y <= 0f) return Offset.Zero
            letting?.cancel(); kick(available.y)
            val used = take(available.y); val left = available.y - used
            if (left > 0f && source == NestedScrollSource.UserInput && !still) {
                pull += left * 0.42f * (1f - pull / (130f * dp)).coerceIn(0f, 1f) // heavier the further it goes
                if (pull > 54f * dp && !felt) { felt = true; feel() }
                return available
            }
            return Offset(0f, used)
        }
        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity { rest(); return Velocity.Zero }
    }

    /** The finger is gone: what was pulled springs back and rings out, what hangs half way decides for one side. */
    private fun rest() {
        val far = pull; felt = false
        letting = scope.launch {
            if (far > 0f) { if (far > 24f * dp) pluck(); androidx.compose.animation.core.animate(far, 0f, animationSpec = spring(0.34f, 420f)) { v, _ -> pull = v } }
            else if (gather > 0f && gather < 1f) { val side = if (gather > 0.5f) 1f else 0f; if (still) gather = side else androidx.compose.animation.core.animate(gather, side, animationSpec = Motion.soft()) { v, _ -> gather = v.coerceIn(0f, 1f) } }
        }
    }
}

@Composable
fun rememberCloth(): HeadCloth {
    val scope = rememberCoroutineScope(); val still = Ui.still; val tap = haptics(); val dp = LocalDensity.current.density
    val at = rememberSaveable { floatArrayOf(0f) }
    val x = remember(still) { HeadCloth(at, scope, still) { tap.play(Tap.THRESHOLD) } }
    x.dp = dp
    return x
}

// ---- the stage

/** While the whole room turns: how far this place is away (0 here, 1 gone) and to which side; [hem] tells where the edge of its cloth ends. */
@Stable
class RoomTurn(val away: () -> Float, val side: () -> Float) { var hem = 0f }
val LocalTurn = compositionLocalOf<RoomTurn?> { null }

/** The colours of the paper, for what opens over a cloth: a question, a sheet. Null where nothing hangs. */
internal val LocalPaper = staticCompositionLocalOf<Palette?> { null }

/** The same names as everywhere, for things that lie on the cloth [d]: words and signs in the light thread. */
internal fun Palette.on(d: Dye): Palette {
    fun deep(f: Float) = Color(d.cloth.red * f, d.cloth.green * f, d.cloth.blue * f)
    return Palette(true, Color.Transparent, deep(0.80f), deep(0.70f), deep(0.60f), d.onCloth.copy(alpha = 0.35f), d.onCloth.copy(alpha = 0.7f), d.onCloth, d.onCloth, d.onCloth, d.onCloth, d.cloth, bubbleOut, onBubbleOut, bubbleOutMeta, d.onCloth, d.cloth, d.onCloth, d.onCloth, scrim, vault, dyes, cards)
}

/** On the cloth of [d]; what is inside [Papered] goes back to the paper. */
@Composable
internal fun OnCloth(d: Dye, content: @Composable () -> Unit) { val c = Ui.c; val paper = LocalPaper.current ?: c; CompositionLocalProvider(paperOf(c.on(d)), LocalPaper provides paper, LocalContentColor provides d.onCloth, content = content) }
@Composable
internal fun Papered(content: @Composable () -> Unit) { val p = LocalPaper.current ?: return content(); CompositionLocalProvider(paperOf(p), LocalPaper provides null, LocalContentColor provides p.text, content = content) }

/** The list begins this far below the hem; it is part of the list, so that what scrolls goes under the cloth. */
val HEM_ROOM = 20.dp
/** The page reaches this far under the cloth, or paper would show through between two pleats. */
private val UNDER = 8.dp
private val SLIM = 64.dp
/** So much more cloth below a field that stands in the slim bar: the seam runs 10 dp above the hem, and the folds lift it. */
private val BELOW_FIELD = 12.dp
/** How long the rows of a page take to be woven in. */
private const val WOVEN = 420

/** How much of the head there is room for: nothing but the clock, the slim bar, or the whole cloth. */
object Stand { const val NONE = 0; const val SLIM = 1; const val FULL = 2 }

/**
 * How much longer than the slim bar the cloth hangs: much on a tall phone, nothing on a low one, where the list needs the room. With a face on
 * it there is always a little.
 */
@Composable
internal fun clothFall(face: Boolean = false): Dp {
    val here = LocalDensity.current; val bars = WindowInsets.systemBars; val page = LocalWindowInfo.current.containerSize.height
    val high = with(here) { (page - bars.getTop(here) - bars.getBottom(here)).toDp() }
    val free = ((high - 620.dp) * 0.68f).coerceIn(0.dp, 152.dp).let { if (it < 64.dp) 0.dp else it }
    return if (face) maxOf(free, 112.dp) else free
}

/** [emptyHigh] on a page with the large cloth. */
@Composable
internal fun placeHigh(most: Dp): Dp = minOf(most, maxOf(emptyHigh(5_000.dp) - clothFall() - (HEM_ROOM - UNDER), 228.dp))

/**
 * A place: its cloth hangs over the top, with the [title] large on it, and the list comes out from under the hem. Scrolling up gathers the cloth
 * into a slim bar, pulling down lets it fall open, pulling further plucks it. [face]: somebody's picture, which becomes small with the bar.
 * [bar]: stands in the slim row in place of everything, such as the actions for picked chats or a field to search with; a [tight] cloth hangs
 * lower then, so that the seam runs clear below the field. [steady]: the page
 * keeps the height it has under the slim bar, for one that is built anew for every height. [woven]: its rows are woven in from the seam when
 * it is opened.
 */
@Composable
fun PlaceStage(
    title: String, dye: Dye, figure: Figure, modifier: Modifier = Modifier, cloth: HeadCloth = rememberCloth(), onBack: (() -> Unit)? = null, note: String? = null, stand: Int = Stand.FULL,
    named: Modifier = Modifier, face: (@Composable () -> Unit)? = null, bar: (@Composable () -> Unit)? = null, tight: Boolean = false, steady: Boolean = false, woven: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {}, body: @Composable () -> Unit,
) {
    val light = rememberDaylight()
    val stitches = rememberStitches(figure)
    val night = Ui.c.dark
    val drapery = remember(dye, light, stitches, night) { Drapery(dye, light, stitches, night) }
    val still = Ui.still
    val compact = room() == Room.COMPACT
    val turn = LocalTurn.current
    val opening = LocalDawn.current
    val fall = if (tight) 0.dp else clothFall(face != null)
    if (compact && stand > Stand.NONE) LightBars(bottom = false)
    // The keyboard is up: the page needs the room of the cloth.
    val slim = stand < Stand.FULL
    val was = remember { floatArrayOf(-1f) }
    LaunchedEffect(slim) { if (slim) { was[0] = cloth.gather; cloth.to(1f) } else if (was[0] >= 0f) { cloth.to(was[0]); was[0] = -1f } }
    // Another colour is chosen: it runs into the cloth from where the finger is, as dye runs in water.
    val touch = LocalTouch.current
    val run = remember { Animatable(-1f) }; val before = remember { arrayOf(dye.cloth, dye.cloth) }; val from = remember { arrayOf(Offset.Zero) }; val lit = remember { booleanArrayOf(night) }; val here = remember { arrayOf(Offset.Zero) }
    val fresh = before[1] != dye.cloth
    if (fresh) { before[0] = before[1]; before[1] = dye.cloth }
    LaunchedEffect(dye.cloth) {
        val old = before[0]
        if (old == dye.cloth || still || lit[0] != night) { lit[0] = night; before[0] = dye.cloth; return@LaunchedEffect }
        from[0] = (touch?.at ?: Offset.Zero) - here[0]
        run.snapTo(0f); run.animateTo(1f, tween(620, easing = LinearEasing)); run.snapTo(-1f); before[0] = dye.cloth
        cloth.pluck()
    }
    var seen by rememberSaveable { mutableStateOf(!woven) }
    val comes = remember { Animatable(if (seen || still) 1f else 0f) }
    LaunchedEffect(Unit) { seen = true; if (comes.value < 1f) comes.animateTo(1f, tween(WOVEN, 60, LinearEasing)) }
    val top = WindowInsets.safeDrawing
    val sides = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
    val direction = LocalLayoutDirection.current
    Layout({
        Box(Modifier.layoutId("body").graphicsLayer {
            // The room turns: this one swings away round the edge it shares with the next one.
            val t = turn?.away?.invoke() ?: 0f
            if (t <= 0.001f) return@graphicsLayer
            val s = turn!!.side()
            translationX = s * size.width * t; transformOrigin = TransformOrigin(if (s > 0f) 0f else 1f, 0.4f); rotationY = -s * 58f * t; cameraDistance = 9f
        }.drawWithContent { drawContent(); val t = turn?.away?.invoke() ?: 0f; if (t > 0.001f) drawRect(Color.Black.copy(alpha = 0.55f * t)) }.loomed({ opening?.let { (it.share() - it.rows) / (1f - it.rows) } ?: comes.value }, dye.solid)) { body() }
        Spacer(Modifier.layoutId("cloth").drawBehind {
            val t = turn?.away?.invoke() ?: 0f; val s = turn?.side?.invoke() ?: 0f
            val drop = opening?.let { dropped(it.share()) } ?: 1f
            val down = if (compact) 0f else top.getTop(this).toFloat() // beside the rail the clock stands on paper
            val r = run.value
            val h = Hang((size.height - down) * drop, if (s > 0f) size.width * t else 0f, if (s < 0f) size.width * (1f - t) else size.width, cloth.gather.let { if (cloth.fall <= 0f) 1f else it }, cloth.sway, cloth.wave, cloth.struck.coerceAtLeast(0f),
                if (fresh && r < 0f && !still && lit[0] == night) 0f else if (r < 0f) -1f else { val near = (from[0].y - size.height).coerceAtLeast(0f); near + r * (2f - r) * (hypot(maxOf(from[0].x, size.width - from[0].x), from[0].y) + 90.dp.toPx() - near) }, from[0], before[0], roof = cloth.roof - down, words = cloth.words.translate(0f, -down), note = cloth.note.translate(0f, -down), sky = cloth.sky)
            turn?.hem = size.height
            translate(0f, down) { with(drapery) { draw(h) } }
        })
        OnCloth(dye) {
            if (stand > Stand.NONE) {
                if (bar != null) Box(Modifier.layoutId("bar").consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) { bar() }
                else {
                    Box(Modifier.layoutId("back")) { if (onBack != null) IconBtn(R.drawable.ic_arrow_back, "Back", onClick = rememberOnce(onBack)) }
                    if (face != null) Box(Modifier.layoutId("face")) { face() }
                    Whole(title, Type.display, Modifier.layoutId("title").then(named).semantics { heading() }, dye.onCloth, least = if (face != null) 0.6f else 0.36f, lines = if (face != null) 2 else 1)
                    if (!note.isNullOrEmpty()) Say(note, Type.bodySmall, Modifier.layoutId("note"), dye.onCloth, 4) // four: with the largest letters on the narrowest phone
                    Row(Modifier.layoutId("actions").heightIn(min = SLIM), verticalAlignment = Alignment.CenterVertically) { actions() }
                }
            }
        }
    }, modifier.fillMaxSize().onPlaced { here[0] = it.positionInRoot() }.nestedScroll(cloth.scroll)) { all, c ->
        fun of(id: String) = all.firstOrNull { it.layoutId == id }
        val clock = top.getTop(this); val w = c.maxWidth; val left = sides.getLeft(this, direction); val right = sides.getRight(this, direction)
        val loose = Constraints(maxWidth = (w - left - right).coerceAtLeast(0), maxHeight = c.maxHeight)
        val back = of("back")?.measure(loose); val acts = of("actions")?.measure(loose); val pic = of("face")?.measure(loose); val row = of("bar")?.measure(loose.copy(minWidth = loose.maxWidth))
        val edge = 20.dp.roundToPx(); val gap = 14.dp.roundToPx(); val bar = SLIM.roundToPx()
        // The large title and the small one are one and the same: it only grows and shrinks on its way.
        val small = 0.7f; val faceSmall = if (pic == null) 1f else 40.dp.toPx() / pic.width.coerceAtLeast(1)
        val slimX = left + (if ((back?.width ?: 0) > 0) 4.dp.roundToPx() + back!!.width else edge) + if (pic != null) (pic.width * faceSmall).roundToInt() + 10.dp.roundToPx() else if ((back?.width ?: 0) > 0) 4.dp.roundToPx() else 0
        val wideX = left + edge + if (pic != null) pic.width + gap else 0
        val room = minOf((w - right - edge - wideX).toFloat(), (w - right - slimX - (acts?.width ?: 0) - 8.dp.toPx()) / small).toInt().coerceAtLeast(1)
        val name = of("title")?.measure(Constraints(maxWidth = room)); val line = of("note")?.measure(Constraints(maxWidth = (w - right - edge - wideX).coerceAtLeast(1)))
        // In the slim bar a title of two lines, or of large letters, becomes smaller still: it stands above the seam, never on it. One line stays in line with the arrow.
        val clear = bar - 15.dp.roundToPx(); val two = name != null && name[FirstBaseline] != name[LastBaseline]
        val less = minOf(small, (if (two) clear - 2.dp.toPx() else 2 * clear - bar + 4.dp.toPx()) / (name?.height ?: 1).coerceAtLeast(1))
        val text = (name?.height ?: 0) + (line?.let { it.height + 2.dp.roundToPx() } ?: 0); val low = 28.dp.roundToPx()
        val more = if (stand == Stand.NONE || fall == 0.dp || row != null && tight) 0 else maxOf(fall.roundToPx(), maxOf(text, pic?.height ?: 0) + low)
        cloth.fall = more.toFloat()
        val g = if (more == 0) 1f else cloth.gather
        val far = cloth.pull.roundToInt()
        val head = clock + if (stand == Stand.NONE) 0 else maxOf(bar, row?.height ?: 0) + (if (row != null && tight) BELOW_FIELD.roundToPx() else 0) + (more * (1f - g)).roundToInt() + far
        val under = if (stand == Stand.NONE) 0 else UNDER.roundToPx()
        val page = of("body")!!.measure(Constraints.fixed(w, (c.maxHeight - (if (steady) clock + bar else head - far) + under).coerceAtLeast(0)))
        val sheet = of("cloth")!!.measure(Constraints.fixed(w, head))
        layout(w, c.maxHeight) {
            page.place(0, head - under)
            if (stand > Stand.NONE) sheet.place(0, 0)
            fun sign(p: androidx.compose.ui.layout.Placeable, x: Int, y: Int) = p.placeWithLayer(x, y) { ride(turn, opening, x, w) }
            row?.let { sign(it, left, clock) }
            back?.let { sign(it, left + 4.dp.roundToPx(), clock + (bar - it.height) / 2) }; acts?.let { sign(it, w - right - it.width - 4.dp.roundToPx(), clock + (bar - it.height) / 2) }
            val rim = 8.dp.toPx() // so much of a key is empty at its edge
            cloth.sky = Offset(if ((back?.width ?: 0) > 0) left + 4.dp.roundToPx() + back!!.width - rim else 0f, if ((acts?.width ?: 0) > 0) w - right - acts!!.width - 4.dp.roundToPx() + rim else w.toFloat())
            val foot = head - low
            fun mix(a: Float, b: Float) = a + (b - a) * g
            if (pic != null) {
                val k = mix(1f, faceSmall); val y = mix(foot - (maxOf(text, pic.height) + pic.height) / 2f, clock + (bar - pic.height * faceSmall) / 2f); val x = mix((left + edge).toFloat(), slimX - pic.width * faceSmall - 10.dp.toPx())
                pic.placeWithLayer(IntOffset(x.roundToInt(), y.roundToInt())) { transformOrigin = TransformOrigin(0f, 0f); scaleX = k; scaleY = k; ride(turn, opening, x.roundToInt(), w) }
            }
            if (name != null) {
                val k = mix(1f, less); val y = mix(foot - (maxOf(text, pic?.height ?: 0) + text) / 2f, clock + minOf((bar - name.height * less) / 2f, if (two) clear - name.height * less else Float.MAX_VALUE))
                val nameX = mix(wideX.toFloat(), slimX.toFloat()).roundToInt(); cloth.roof = y
                name.placeWithLayer(IntOffset(nameX, y.roundToInt())) { transformOrigin = TransformOrigin(0f, 0f); scaleX = k; scaleY = k; ride(turn, opening, nameX, w) }
                line?.placeWithLayer(IntOffset(nameX, (y + name.height * k + 2.dp.toPx()).roundToInt())) { alpha = (1f - 2.6f * g).coerceIn(0f, 1f); if (turn != null || opening != null) { val own = alpha; alpha = 1f; ride(turn, opening, nameX, w); alpha *= own } }
                val ends = y + name.height * k; cloth.words = Rect(nameX.toFloat(), y, nameX + name.width * k, ends); cloth.note = line?.let { Rect(Offset(nameX.toFloat(), ends + 2.dp.toPx()), Size(it.width.toFloat(), it.height.toFloat())) } ?: Rect.Zero
            } else { cloth.words = Rect.Zero; cloth.note = Rect.Zero }
        }
    }
}

/**
 * A place one step below another one, with a cloth of its own: what scrolls goes out of sight under the hem, never at a bare edge. What stands
 * first in it leaves [HEM_ROOM] free.
 */
@Composable
internal fun Hall(title: String, @DrawableRes sign: Int, dye: Dye, onBack: () -> Unit, note: String? = null, actions: @Composable RowScope.() -> Unit = {}, body: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) =
    PlaceStage(title, dye, Figure.Icon(sign), onBack = onBack, note = note, woven = true, actions = actions) { androidx.compose.foundation.layout.Column(Modifier.fillMaxSize(), content = body) }

/** What stands on a cloth at [x] goes with it: squeezed with the pleats while the cloth, [wide] when it hangs open, is drawn aside; and there only when the cloth has fallen. */
private fun androidx.compose.ui.graphics.GraphicsLayerScope.ride(turn: RoomTurn?, opening: Dawn?, x: Int, wide: Int) {
    val t = (turn?.away?.invoke() ?: 0f).coerceIn(0f, 1f)
    if (t > 0.001f) { transformOrigin = TransformOrigin(0f, 0f); translationX = t * (if (turn!!.side() > 0f) (wide - x).toFloat() else -x.toFloat()); scaleX *= 1f - t; alpha = (1.5f - 1.6f * t).coerceIn(0f, 1f) }
    if (opening != null) { val o = opening.share(); if (o < 1f) alpha *= ((o - 0.30f) / 0.25f).coerceIn(0f, 1f) }
}

/** How far the cloth has fallen at [u] of the opening: quickly, a little too far, and back. */
internal fun dropped(u: Float): Float { val k = ((u - 0.02f) / 0.62f).coerceIn(0f, 1f); return if (k >= 1f) 1f else 1f - exp(-6.2f * k) * cos(7.4f * k) }

// ---- rows that are woven in

/**
 * What is inside is woven, row by row, as a shuttle goes: a thread of [dye] shoots across, from the left and then from the right, and the row
 * follows it. Drawn only: everything can be touched from the first moment.
 */
internal fun Modifier.loomed(share: () -> Float, dye: Color): Modifier = drawWithContent {
    val u = share().coerceIn(0f, 1f)
    if (u >= 1f) return@drawWithContent drawContent()
    val high = 78.dp.toPx(); val n = (size.height / high).toInt() + 1; val each = 0.46f
    fun part(i: Int) = ((u - (1f - each) * i / n) / each).coerceIn(0f, 1f)
    val done = Path()
    for (i in 0 until n) { val s = Film.glide.transform(((part(i) - 0.22f) / 0.78f).coerceIn(0f, 1f)); if (s > 0f) { val y = i * high; if (i % 2 == 0) done.addRect(Rect(0f, y, size.width * s, y + high)) else done.addRect(Rect(size.width * (1f - s), y, size.width, y + high)) } }
    clipPath(done) { this@drawWithContent.drawContent() }
    for (i in 0 until n) {
        val p = part(i); if (p <= 0f || p >= 1f) continue
        val y = (i + 0.5f) * high; val s = Film.glide.transform(((p - 0.22f) / 0.78f).coerceIn(0f, 1f)); val shot = Film.enter.transform((p / 0.5f).coerceAtMost(1f))
        val back = size.width * s; val tip = size.width * maxOf(shot, s); val w = 4.dp.toPx()
        val a = if (i % 2 == 0) back else size.width - back; val b = if (i % 2 == 0) tip else size.width - tip
        cord(Path().apply { moveTo(a, y); lineTo(b, y) }, dye, w)
        // The comb that beats the row against the one before it.
        if (s > 0f && s < 1f) drawLine(dye, Offset(a, y - high * 0.42f), Offset(a, y + high * 0.42f), 2.5.dp.toPx(), StrokeCap.Round)
    }
}
