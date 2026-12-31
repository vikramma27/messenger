package app.relay.worlds

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import app.relay.core.Garden
import app.relay.ui.Day
import app.relay.ui.Night
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// The picture of the garden: everything is cloth and thread, and all of it is drawn here. While it lives no frame makes an object: what is
// alike is laid into one long row of numbers and drawn at once; the cloth of the animals is sewn once for each colour and kept.

/** Between two colours; both whole. */
internal fun mixed(a: Int, b: Int, t: Float): Int {
    val u = t.coerceIn(0f, 1f); fun part(s: Int) = ((a ushr s and 255) + ((b ushr s and 255) - (a ushr s and 255)) * u).toInt() shl s
    return part(24) or part(16) or part(8) or part(0)
}
private fun Color.whole() = toArgb()
private fun fract(v: Float) = v - floor(v)

/** The colours of the garden. They come from the dyes, by day and by night the same: the garden has a light of its own. */
internal object GardenInk {
    val white = Color.White.whole(); val black = Color.Black.whole(); val cream = Day.bg.whole()
    private val dyes = Day.dyes
    val moss = dyes[2].solid.whole(); val spruce = dyes[3].solid.whole(); val gold = Night.dyes[1].solid.whole(); val madder = dyes[0].solid.whole(); val woad = dyes[4].solid.whole()
    val grass = mixed(moss, dyes[2].tint.whole(), .38f); val sand = mixed(dyes[1].tint.whole(), gold, .38f); val sea = mixed(woad, dyes[4].tint.whole(), .22f)
    val skyDay = mixed(woad, white, .56f); val skyNight = mixed(Night.dyes[5].cloth.whole(), black, .62f); val shade = mixed(Night.dyes[5].cloth.whole(), black, .72f)
    val straw = mixed(dyes[1].tint.whole(), dyes[1].solid.whole(), .46f)
    val flowers = intArrayOf(Night.dyes[0].solid.whole(), Night.dyes[1].solid.whole(), Night.dyes[7].solid.whole(), Night.dyes[6].solid.whole(), Night.dyes[5].solid.whole())
    /** The wheel of the dyes; 0 to 1 goes round once. */
    private val wheel = IntArray(8) { mixed(dyes[it].solid.whole(), Night.dyes[it].solid.whole(), .5f) }
    fun coat(hue: Float): Int { val h = fract(hue) * 8; val i = h.toInt() and 7; return mixed(wheel[i], wheel[(i + 1) and 7], h - i) }
}

/** What the picture has to know besides the garden itself. */
internal class GardenView {
    /** Seconds since the page is there; only movement comes from it. */
    var clock = 0f
    var chosen = 0
    /** How near it is, and what is in the middle, in the measure of the picture. */
    var zoom = 1f; var midX = 0f; var midY = 0f
    /** The finger, in the measure of the picture, and what it does. */
    var hand: GardenHand? = null; var handX = 0f; var handY = 0f; var handDX = 0f; var handDY = 0f
    /** The page around the glass; 0 where there is none, as on a card. */
    var page = 0
}

internal class GardenArt(private val dp: Float) {
    private companion object {
        const val COATS = 24; const val BANDS = 12; const val GHOSTS = 16; const val DROPS = 80; const val PEARLS = 30; const val STARS = 60; const val GLINTS = 36
        const val BODY_W = 64f; const val BODY_H = 40f; const val HEAD = 34f
        /** The squares of the ground and one more on every side, so that no edge of them is seen. */
        const val WET = Garden.CELLS + 2
    }
    var w = 0f; private set
    var h = 0f; private set
    private var start = -1
    /** Where the ground begins, and where it ends. */
    private var top = 0f; private var low = 0f
    /** The measure of everything that lives here. */
    private var unit = dp

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cloth = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val weave = Paint(); private val haze = Paint(); private val dusk = Paint(); private val warmth = Paint(); private val shine = Paint(Paint.ANTI_ALIAS_FLAG)
    private val letters = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; color = GardenInk.white; isFakeBoldText = true; setShadowLayer(3f * dp, 0f, 1f * dp, GardenInk.black) }
    private val seam = DashPathEffect(floatArrayOf(5f * dp, 4f * dp), 0f)
    private val box = RectF()

    // ---- where things are seen

    private fun far(v: Float) = .62f + .50f * v
    fun atX(x: Float, y: Float): Float = w / 2 + (x / Garden.WIDE - .5f) * w * (.84f + .16f * y / Garden.WIDE)
    fun atY(y: Float): Float = top + (low - top) * (.05f + .92f * y / Garden.WIDE)
    fun groundY(sy: Float): Float = ((sy - top) / (low - top) - .05f) / .92f * Garden.WIDE
    fun groundX(sx: Float, y: Float): Float = ((sx - w / 2) / (w * (.84f + .16f * y / Garden.WIDE)) + .5f) * Garden.WIDE

    // ---- what stays while the size stays

    private var ground: Bitmap? = null
    private val wet = Bitmap.createBitmap(WET, WET, Bitmap.Config.ARGB_8888); private val wetInk = IntArray(WET * WET); private var wetAt = -99
    private val mesh = FloatArray(7 * 7 * 2)
    private val hills = Path(); private val near = Path(); private val glass = Path(); private val rim = Path(); private val shoreLine = Path()
    private val stars = FloatArray(STARS * 2); private val glints = FloatArray(GLINTS * 2); private var glinting = 0
    private val moon = Path()

    fun fit(wide: Float, high: Float, begin: Int) {
        if (wide == w && high == h && begin == start || wide < 2 || high < 2) return
        w = wide; h = high; start = begin; top = h * .25f; low = h * .985f; unit = dp * (minOf(w, h * 1.05f) / (360 * dp)).coerceIn(.34f, 1.7f)
        ground = soil(); lines()
        val k = maxOf(1, (dp * .9f).roundToInt()); weave.shader = BitmapShader(tile(k), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        haze.shader = LinearGradient(0f, 0f, 0f, top * 1.05f, GardenInk.white and 0xFFFFFF, GardenInk.white, Shader.TileMode.CLAMP)
        val glow = mixed(GardenInk.madder, GardenInk.gold, .6f); dusk.shader = LinearGradient(0f, 0f, 0f, top * 1.05f, glow and 0xFFFFFF, glow, Shader.TileMode.CLAMP)
        val hot = mixed(GardenInk.madder, GardenInk.gold, .75f); warmth.shader = RadialGradient(0f, 0f, 1f, hot, hot and 0xFFFFFF, Shader.TileMode.CLAMP)
        shine.shader = LinearGradient(0f, 0f, w * .5f, h * .7f, GardenInk.white, GardenInk.white and 0xFFFFFF, Shader.TileMode.CLAMP)
    }

    /** Threads over and under each other, only as light and shadow. */
    private fun tile(k: Int): Bitmap {
        val n = 4 * k; val b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        for (y in 0 until n) for (x in 0 until n) {
            val over = (x / (2 * k) + y / (2 * k)) % 2 == 0; val across = if (over) x % (2 * k) else y % (2 * k)
            b.setPixel(x, y, if (across == 0) alpha(GardenInk.black, 34) else if (over) alpha(GardenInk.white, 20) else alpha(GardenInk.black, 10))
        }
        return b
    }
    private fun alpha(c: Int, a: Int) = (c and 0xFFFFFF) or (a shl 24)

    /** The ground as it is dyed: small, because it is soft; the threads lie over it. */
    private fun soil(): Bitmap {
        val part = 3 * maxOf(1f, dp / 2); val bw = (w / part).toInt().coerceAtLeast(2); val bh = ((h - top) / part).toInt().coerceAtLeast(2); val ink = IntArray(bw * bh)
        for (j in 0 until bh) {
            val sy = top + (j + .5f) * part; val y = groundY(sy); val depth = (j + .5f) / bh
            for (i in 0 until bw) {
                val x = groundX((i + .5f) * part, y); val patch = sin(floor(x / 125f) * 12.9f + floor(y / 125f) * 78.2f) * .5f + .5f
                val soft = sin(x * .011f + sin(y * .013f) * 1.7f) * .5f + .5f
                val good = Garden.fertile(start, x.coerceIn(0f, 1000f), y.coerceIn(0f, 1000f))
                var c = if (start == Garden.DESERT) mixed(GardenInk.sand, GardenInk.grass, (good - .35f) * 1.1f) else mixed(mixed(GardenInk.grass, GardenInk.straw, .30f), mixed(GardenInk.grass, GardenInk.spruce, .16f), good * .9f - .1f)
                c = mixed(c, GardenInk.white, .06f * patch + .07f * soft)
                val edge = when (start) { Garden.ISLAND -> hypot((x - 500) / 440, (y - 500) / 420); Garden.POND -> 2 - hypot((x - 520) / 210, (y - 480) / 170); Garden.DESERT -> 2 - hypot((x - 420) / 90, (y - 560) / 60); else -> 0f }
                if (edge > .9f) { c = mixed(c, if (start == Garden.POND) GardenInk.moss else GardenInk.sand, ((edge - .9f) * 14f).coerceAtMost(.8f)); if (edge > .985f) c = mixed(c, mixed(GardenInk.sea, GardenInk.woad, ((edge - 1) * 1.4f).coerceIn(0f, .8f)), (edge - .985f) * 60f) }
                ink[j * bw + i] = mixed(mixed(c, GardenInk.skyDay, .30f * (1 - depth) * (1 - depth)), GardenInk.black, .10f * depth)
            }
        }
        return Bitmap.createBitmap(ink, bw, bh, Bitmap.Config.ARGB_8888)
    }

    private fun lines() {
        for (j in 0..6) for (i in 0..6) { val x = i * 200f - 100; val y = j * 200f - 100; mesh[(j * 7 + i) * 2] = atX(x, y); mesh[(j * 7 + i) * 2 + 1] = atY(y) }
        fun Path.ridge(base: Float, high: Float, step: Float, turn: Float) { rewind(); moveTo(0f, top + 2 * dp); for (i in 0..40) { val u = i / 40f; lineTo(w * u, base - high * (.5f + .32f * sin(u * step + turn) + .18f * sin(u * step * 2.3f + turn * 2))) }; lineTo(w, top + 2 * dp); close() }
        hills.ridge(top, h * .085f, 7f, .4f); near.ridge(top + dp, h * .045f, 11f, 2.1f)
        for (i in 0 until STARS) { stars[2 * i] = fract(i * .5698403f) * w; stars[2 * i + 1] = fract(i * .7548777f + .1f) * top * .92f }
        glinting = 0
        for (i in 0 until 400) { val x = fract(i * .7548777f + .13f) * 1300 - 150; val y = fract(i * .5698403f) * 1080 - 40; if (glinting < GLINTS && !Garden.land(start, x, y) && (start == Garden.ISLAND || x in 40f..960f && y in 40f..960f)) { glints[2 * glinting] = atX(x, y); glints[2 * glinting + 1] = atY(y); glinting++ } }
        shoreLine.rewind()
        val (cx, cy, rx, ry) = when (start) { Garden.ISLAND -> floatArrayOf(500f, 500f, 428f, 408f); Garden.POND -> floatArrayOf(520f, 480f, 224f, 184f); Garden.DESERT -> floatArrayOf(420f, 560f, 102f, 71f); else -> floatArrayOf(0f, 0f, 0f, 0f) }.let { a -> listOf(a[0], a[1], a[2], a[3]) }
        if (rx > 0) for (i in 0..60) { val a = i * 2 * PI.toFloat() / 60; val y = cy + ry * sin(a); val x = cx + rx * cos(a); if (i == 0) shoreLine.moveTo(atX(x, y), atY(y)) else shoreLine.lineTo(atX(x, y), atY(y)) }
        val r = minOf(w * .46f, h * .30f); val round = floatArrayOf(r, r, r, r, 22 * dp, 22 * dp, 22 * dp, 22 * dp)
        glass.rewind(); glass.fillType = Path.FillType.EVEN_ODD; glass.addRect(-2f, -2f, w + 2, h + 2, Path.Direction.CW); box.set(0f, 0f, w, h); glass.addRoundRect(box, round, Path.Direction.CW)
        rim.rewind(); box.set(3 * dp, 3 * dp, w - 3 * dp, h - 3 * dp); rim.addRoundRect(box, round, Path.Direction.CW)
        val m = 13 * unit; moon.rewind(); moon.addCircle(0f, 0f, m, Path.Direction.CW); val bite = Path().apply { addCircle(m * .5f, -m * .3f, m * .86f, Path.Direction.CW) }; moon.op(bite, Path.Op.DIFFERENCE)
    }

    // ---- the cloth of the animals

    private val bodies = arrayOfNulls<Bitmap>(COATS * 2); private val heads = arrayOfNulls<Bitmap>(COATS * 4)
    private val coats = IntArray(COATS) { GardenInk.coat(it / COATS.toFloat()) }; private val darks = IntArray(COATS) { mixed(coats[it], GardenInk.black, .36f) }
    private val fine = (dp * 1.15f).coerceIn(1f, 4f)
    private fun coatOf(hue: Float) = (hue * COATS + .5f).toInt() % COATS

    /** Sews what is needed for those who live here, before they are looked at. */
    fun sew(g: Garden) { for (i in 0 until Garden.BEINGS) if (g.kind[i] != 0) { val c = coatOf(g.hue[i]); body(g.kind[i], c); head(g.kind[i], c, false); head(g.kind[i], c, true) } }

    private fun body(kind: Int, coat: Int): Bitmap = bodies[(kind - 1) * COATS + coat] ?: piece(BODY_W, BODY_H) { c -> val p = Path()
        if (kind == Garden.GRAZER) { p.moveTo(8f, 24f); p.cubicTo(6f, 8f, 22f, 3f, 34f, 5f); p.cubicTo(50f, 6f, 58f, 13f, 56f, 23f); p.cubicTo(55f, 34f, 44f, 36f, 32f, 36f); p.cubicTo(18f, 37f, 9f, 34f, 8f, 24f) }
        else { p.moveTo(4f, 20f); p.cubicTo(6f, 9f, 20f, 9f, 32f, 11f); p.cubicTo(46f, 12f, 58f, 8f, 60f, 17f); p.cubicTo(61f, 28f, 50f, 31f, 44f, 30f); p.cubicTo(32f, 27f, 20f, 33f, 11f, 31f); p.cubicTo(5f, 29f, 3f, 26f, 4f, 20f) }
        p.close(); sewn(c, p, coats[coat], 32f, 20f)
        c.save(); c.clipPath(p)
        if (kind == Garden.GRAZER) { fill.color = alpha(GardenInk.cream, 150); c.drawOval(18f, 26f, 48f, 44f, fill); for (i in 0..5) c.drawCircle(18f + i * 6.4f, 12f + (i % 2) * 5f, 1.7f, fill) }
        else { line.color = alpha(darks[coat], 230); line.strokeWidth = 2.6f; for (i in 0..5) c.drawLine(12f + i * 8f, 7f, 9.5f + i * 8f, 20f, line) }
        c.restore()
    }.also { bodies[(kind - 1) * COATS + coat] = it }

    private fun head(kind: Int, coat: Int, asleep: Boolean): Bitmap = (((kind - 1) * 2 + (if (asleep) 1 else 0)) * COATS + coat).let { at -> heads[at] ?: piece(HEAD, HEAD) { c ->
        val ear = Path(); val p = Path(); val dark = darks[coat]
        if (kind == Garden.GRAZER) {
            for (k in 0..1) { ear.rewind(); val x = 9f + k * 6; ear.moveTo(x, 13f); ear.cubicTo(x - 9, 9f, x - 7, 1f, x - 3, 1f); ear.cubicTo(x + 3, 3f, x + 4, 8f, x + 4, 12f); ear.close(); sewn(c, ear, if (k == 0) dark else coats[coat], x - 2, 7f, false) }
            p.moveTo(5f, 17f); p.cubicTo(5f, 9f, 15f, 8f, 20f, 11f); p.cubicTo(27f, 13f, 31f, 18f, 29f, 22f); p.cubicTo(27f, 27f, 18f, 27f, 12f, 26f); p.cubicTo(7f, 25f, 5f, 22f, 5f, 17f)
        } else {
            for (k in 0..1) { ear.rewind(); val x = 7f + k * 7; ear.moveTo(x, 12f); ear.lineTo(x - 1, 1.5f); ear.lineTo(x + 7, 9f); ear.close(); sewn(c, ear, if (k == 0) dark else coats[coat], x + 2, 8f, false) }
            p.moveTo(4f, 16f); p.cubicTo(5f, 8f, 15f, 7f, 20f, 11f); p.lineTo(32f, 18f); p.cubicTo(33f, 21f, 30f, 22f, 27f, 22f); p.cubicTo(20f, 26f, 10f, 27f, 6f, 23f); p.cubicTo(4f, 21f, 4f, 19f, 4f, 16f)
        }
        p.close(); sewn(c, p, coats[coat], 16f, 17f, false)
        fill.color = GardenInk.black; line.color = GardenInk.black; line.strokeWidth = 1.5f
        if (asleep) c.drawArc(16f, 13f, 21f, 17f, 10f, 160f, false, line) else { c.drawCircle(18.5f, 15.5f, 1.9f, fill); fill.color = GardenInk.white; c.drawCircle(19.1f, 14.9f, .7f, fill) }
        fill.color = GardenInk.black; c.drawCircle(if (kind == Garden.GRAZER) 28.6f else 31.6f, if (kind == Garden.GRAZER) 19f else 18.6f, 1.4f, fill)
    }.also { heads[at] = it } }

    private inline fun piece(wide: Float, high: Float, draw: (Canvas) -> Unit): Bitmap {
        val b = Bitmap.createBitmap((wide * fine).toInt(), (high * fine).toInt(), Bitmap.Config.ARGB_8888); val c = Canvas(b); c.scale(fine, fine); draw(c); return b
    }

    /** A piece of cloth in this shape: threads, a shaded foot, a darker edge, and a seam inside it. */
    private fun sewn(c: Canvas, p: Path, color: Int, mx: Float, my: Float, seamed: Boolean = true) {
        fill.color = color; c.drawPath(p, fill); c.save(); c.clipPath(p); line.strokeWidth = .55f
        line.color = alpha(GardenInk.black, 34); var i = 0f; while (i < 66) { c.drawLine(i, 0f, i, 42f, line); i += 2.2f }
        line.color = alpha(GardenInk.white, 40); i = 1f; while (i < 42) { c.drawLine(0f, i, 66f, i, line); i += 2.2f }
        fill.color = alpha(GardenInk.black, 38); c.drawOval(mx - 34, my + 8, mx + 34, my + 40, fill); c.restore()
        line.color = mixed(color, GardenInk.black, .42f); line.strokeWidth = 1.3f; c.drawPath(p, line)
        if (seamed) { c.save(); c.scale(.86f, .80f, mx, my); line.color = alpha(GardenInk.cream, 210); line.strokeWidth = 1.1f; line.pathEffect = DashPathEffect(floatArrayOf(3.2f, 2.6f), 0f); c.drawPath(p, line); line.pathEffect = null; c.restore() }
    }

    // ---- how they are seen just now: softly after what the garden says

    private val who = IntArray(Garden.BEINGS); private val kindWas = IntArray(Garden.BEINGS)
    val rx = FloatArray(Garden.BEINGS); val ry = FloatArray(Garden.BEINGS)
    private val face = FloatArray(Garden.BEINGS); private val walk = FloatArray(Garden.BEINGS); private val lie = FloatArray(Garden.BEINGS); private val bow = FloatArray(Garden.BEINGS); private val grow = FloatArray(Garden.BEINGS); private val hueWas = FloatArray(Garden.BEINGS)
    private val gx = FloatArray(GHOSTS); private val gy = FloatArray(GHOSTS); private val gt = FloatArray(GHOSTS) { 9f }; private val gc = IntArray(GHOSTS); private var ghost = 0
    /** How wet the air and the glass are, 0 to 1. */
    private var damp = 0f; private var pearls = 0f

    /** [dt]: seconds since the last picture; 0: show it as it is, at once. */
    fun follow(g: Garden, dt: Float) {
        val k = if (dt <= 0f) 1f else 1f - exp(-dt * 11f); val slow = if (dt <= 0f) 1f else 1f - exp(-dt * 5f)
        for (i in 0 until GHOSTS) gt[i] += if (dt <= 0f) 9f else dt
        for (i in 0 until Garden.BEINGS) {
            val now = if (g.kind[i] == 0) 0 else g.id[i]
            if (now != who[i]) {
                if (who[i] != 0 && dt > 0f) { gx[ghost] = rx[i]; gy[ghost] = ry[i]; gt[ghost] = 0f; gc[ghost] = coats[coatOf(hueWas[i])]; ghost = (ghost + 1) % GHOSTS }
                who[i] = now; if (now == 0) continue
                rx[i] = g.x[i]; ry[i] = g.y[i]; face[i] = if (g.dx[i] < 0) -1f else 1f; walk[i] = i.toFloat(); lie[i] = 0f; bow[i] = 0f; grow[i] = if (dt <= 0f || g.age(i) > Garden.DAY) 1f else .1f; hueWas[i] = g.hue[i]; kindWas[i] = g.kind[i]
            }
            if (now == 0) continue
            val a = (g.x[i] - rx[i]) * k; val b = (g.y[i] - ry[i]) * k; rx[i] += a; ry[i] += b
            walk[i] = (walk[i] + sqrt(a * a + b * b) * .17f / g.size[i]) % (200 * PI.toFloat())
            if (abs(g.dx[i]) > .12f) face[i] += ((if (g.dx[i] < 0) -1f else 1f) - face[i]) * k
            lie[i] += ((if (g.doing[i] == Garden.RESTS && g.gait[i] < .05f) 1f else 0f) - lie[i]) * slow
            bow[i] += ((if (g.doing[i] == Garden.EATS && g.gait[i] < .1f) 1f else 0f) - bow[i]) * slow
            grow[i] += (1f - grow[i]) * slow
        }
        damp += ((if (g.rain > 0) 1f else 0f) - damp) * (if (dt <= 0f) 1f else 1f - exp(-dt * 1.4f)); pearls = if (g.rain > 0) minOf(1f, pearls + maxOf(dt * .4f, if (dt <= 0f) 1f else 0f)) else maxOf(0f, pearls - dt * .09f)
    }

    /** Who is under this point of the picture, or 0. */
    fun hit(g: Garden, sx: Float, sy: Float, reach: Float): Int {
        var best = 0; var near = reach
        for (i in 0 until Garden.BEINGS) if (g.kind[i] != 0) { val d = hypot(atX(rx[i], ry[i]) - sx, atY(ry[i]) - 12 * unit * far(ry[i] / Garden.WIDE) - sy); if (d < near) { near = d; best = g.id[i] } }
        return best
    }

    // ---- a picture

    private val bandOf = IntArray(Garden.PLANTS); private val beastBand = IntArray(Garden.BEINGS)
    private val blades = FloatArray(Garden.PLANTS * 6 * 8 + 16); private val leaves = FloatArray(Garden.PLANTS * 6 * 8 + 16); private val fat = FloatArray(Garden.PLANTS * 5 * 4 + 16)
    private val petals = Array(5) { FloatArray(Garden.PLANTS * 5 * 2 + 16) }; private val hearts = FloatArray(Garden.PLANTS * 2 + 16); private val petal = IntArray(5)
    private val many = FloatArray(DROPS * 4); private val legs = FloatArray(16); private val curl = FloatArray(14 * 4); private val eyes = FloatArray(Garden.MOST_HUNTERS * 2)

    fun draw(c: Canvas, g: Garden, v: GardenView) {
        if (w < 2 || h < 2) return
        val light = g.light; val night = (1f - light * 3.2f).coerceIn(0f, 1f); val low = 1f - (abs(abs(g.hour - .5f) - .30f) / .11f).coerceIn(0f, 1f)
        c.save()
        if (v.zoom > 1.001f) { c.translate(w / 2, h / 2); c.scale(v.zoom, v.zoom); c.translate(-v.midX.coerceIn(w / 2 / v.zoom, w - w / 2 / v.zoom), -v.midY.coerceIn(h / 2 / v.zoom, h - h / 2 / v.zoom)) }
        sky(c, g, v, night, low); earth(c, g, v)
        for (i in 0 until Garden.PLANTS) bandOf[i] = if (g.pk[i] == 0) -1 else (g.py[i] * BANDS / Garden.WIDE).toInt().coerceIn(0, BANDS - 1)
        for (i in 0 until Garden.BEINGS) beastBand[i] = if (g.kind[i] == 0) -1 else (ry[i] * BANDS / Garden.WIDE).toInt().coerceIn(0, BANDS - 1)
        for (b in 0 until BANDS) { plants(c, g, v, b); for (i in 0 until Garden.BEINGS) if (beastBand[i] == b) beast(c, g, v, i) }
        ghosts(c)
        if (night > 0f) { fill.color = alpha(GardenInk.shade, (night * 138).toInt()); c.drawRect(0f, 0f, w, h, fill); lamps(c, g, v, night) }
        if (low > 0f) { fill.color = alpha(GardenInk.gold, (low * 26).toInt()); c.drawRect(0f, 0f, w, h, fill) }
        weather(c, g, v); names(c, g, v); finger(c, v)
        c.restore()
        overGlass(c, v)
    }

    private fun sky(c: Canvas, g: Garden, v: GardenView, night: Float, low: Float) {
        fill.color = mixed(mixed(GardenInk.skyDay, GardenInk.skyNight, night), Color.Gray.whole(), damp * .30f); c.drawRect(0f, 0f, w, top + 3 * dp, fill)
        haze.alpha = ((1 - night) * 150).toInt(); c.drawRect(0f, 0f, w, top + 3 * dp, haze)
        if (low > 0) { dusk.alpha = (low * 210).toInt(); c.drawRect(0f, 0f, w, top + 3 * dp, dusk) }
        if (night > .1f) { line.color = alpha(GardenInk.cream, (night * (1 - damp) * 190).toInt()); line.strokeWidth = 1.5f * unit; c.drawPoints(stars, line) }
        // Sun and moon go their way, each a round patch on a thread.
        val day = g.hour in .17f..0.83f; val a = if (day) (g.hour - .17f) / .66f else (if (g.hour > .8f) g.hour - .83f else g.hour + .17f) / .34f
        val x = w * (.12f + .76f * a); val y = top * (1.06f - .78f * 4 * a * (1 - a)); val r = 12 * unit
        if (day) {
            fill.color = alpha(GardenInk.gold, (255 * (1 - damp * .6f)).toInt()); c.drawCircle(x, y, r, fill); line.color = fill.color; line.strokeWidth = 2.2f * unit
            for (i in 0 until 12) { val t = i * PI.toFloat() / 6 + v.clock * .05f; many[4 * i] = x + cos(t) * r * 1.4f; many[4 * i + 1] = y + sin(t) * r * 1.4f; many[4 * i + 2] = x + cos(t) * r * 1.95f; many[4 * i + 3] = y + sin(t) * r * 1.95f }
            c.drawLines(many, 0, 48, line)
        } else { fill.color = alpha(GardenInk.cream, (235 * (1 - damp * .6f)).toInt()); c.save(); c.translate(x, y); c.drawPath(moon, fill); c.restore() }
        for (i in 0 until 3) { // clouds of loose wool
            val drift = fract(i * .37f + v.clock * (.004f + .002f * i) + .1f) * 1.4f - .2f; val cy = top * (.24f + .2f * i); val s = (13 + 5 * i) * unit
            fill.color = alpha(mixed(GardenInk.white, GardenInk.shade, night * .6f + damp * .28f), (60 + 110 * damp).toInt())
            c.drawCircle(w * drift, cy, s * .7f, fill); c.drawCircle(w * drift + s * .8f, cy - s * .3f, s * .85f, fill); c.drawCircle(w * drift + s * 1.7f, cy, s * .65f, fill); box.set(w * drift - s * .5f, cy - s * .05f, w * drift + s * 2.2f, cy + s * .62f); c.drawRoundRect(box, s * .3f, s * .3f, fill)
        }
        if (start != Garden.ISLAND) {
            val far = if (start == Garden.DESERT) GardenInk.sand else GardenInk.spruce
            fill.color = mixed(mixed(far, GardenInk.skyDay, .58f), GardenInk.skyNight, night * .6f); c.drawPath(hills, fill)
            fill.color = mixed(mixed(if (start == Garden.DESERT) GardenInk.straw else GardenInk.moss, GardenInk.skyDay, .36f), GardenInk.skyNight, night * .5f); c.drawPath(near, fill)
            line.color = alpha(GardenInk.cream, 80); line.strokeWidth = 1.1f * unit; line.pathEffect = seam; c.drawPath(near, line); line.pathEffect = null
        }
    }

    private fun earth(c: Canvas, g: Garden, v: GardenView) {
        ground?.let { box.set(0f, top, w, h); c.drawBitmap(it, null, box, cloth) }
        // The season lies over it: warm in autumn, white in winter. It comes and goes over days.
        val warm = g.warmth; val autumn = (1 - abs((g.time / Garden.DAY.toFloat()) % Garden.YEAR - 25f) / 9f).coerceIn(0f, 1f); val snow = ((.33f - warm) * 4f).coerceIn(0f, 1f)
        if (autumn > 0) { fill.color = alpha(mixed(GardenInk.madder, GardenInk.gold, .6f), (autumn * 62).toInt()); c.drawRect(0f, top, w, h, fill) }
        if (snow > 0) { fill.color = alpha(GardenInk.white, (snow * 138).toInt()); c.drawRect(0f, top, w, h, fill) }
        if (g.time - wetAt >= 6 || g.time < wetAt || v.hand != null) {
            wetAt = g.time
            for (n in wetInk.indices) { val i = (n / WET - 1).coerceIn(0, Garden.CELLS - 1) * Garden.CELLS + (n % WET - 1).coerceIn(0, Garden.CELLS - 1); wetInk[n] = if (g.heat[i] > .04f) alpha(mixed(GardenInk.gold, GardenInk.madder, g.heat[i]), (g.heat[i] * 150).toInt()) else alpha(GardenInk.woad, ((g.water[i] - .45f) * 70).toInt().coerceIn(0, 38)) }
            wet.setPixels(wetInk, 0, WET, 0, 0, WET, WET)
        }
        c.save(); c.clipRect(0f, top, w, h); c.drawBitmapMesh(wet, 6, 6, mesh, 0, null, 0, cloth); c.restore()
        c.drawRect(0f, top, w, h, weave)
        if (start != Garden.MEADOW) {
            line.color = alpha(GardenInk.cream, 170); line.strokeWidth = 1.6f * unit; line.pathEffect = seam; c.drawPath(shoreLine, line); line.pathEffect = null
            line.color = alpha(GardenInk.white, 90); line.strokeWidth = 1.4f * unit
            for (i in 0 until glinting) { val s = sin(v.clock * 1.1f + i * 1.7f); val long = (4 + 5 * abs(s)) * unit; val x = glints[2 * i] + s * 3 * unit; many[4 * i] = x - long; many[4 * i + 1] = glints[2 * i + 1]; many[4 * i + 2] = x + long; many[4 * i + 3] = glints[2 * i + 1] }
            c.drawLines(many, 0, glinting * 4, line)
        }
    }

    private fun FloatArray.lay(n: Int, a: Float, b: Float, x: Float, y: Float): Int { this[n] = a; this[n + 1] = b; this[n + 2] = x; this[n + 3] = y; return n + 4 }

    /** All plants that stand so far away, as a few long rows of threads and knots. */
    private fun plants(c: Canvas, g: Garden, v: GardenView, band: Int) {
        var nb = 0; var nl = 0; var nf = 0; var nh = 0; petal.fill(0); val mid = far((band + .5f) / BANDS); val u = unit * mid; val warm = g.warmth; val winter = ((.36f - warm) * 4f).coerceIn(0f, 1f)
        for (i in 0 until Garden.PLANTS) {
            if (bandOf[i] != band) continue
            val x = atX(g.px[i], g.py[i]); val y = atY(g.py[i]); val m = g.pm[i]; val k = g.pk[i]
            val sway = sin(v.clock * (1.1f + k * .13f) + g.px[i] * .021f) * (.07f + .10f * hypot(g.windX, g.windY)) + g.windX * .28f
            if (start == Garden.DESERT && k % 2 == 1) { // a cactus of thick wool
                val high = (6 + 20 * m) * u; nf = fat.lay(nf, x, y, x, y - high)
                if (m > .4f) { nf = fat.lay(nf, x, y - high * .4f, x - 6 * u, y - high * .5f); nf = fat.lay(nf, x - 6 * u, y - high * .5f, x - 6 * u, y - high * .8f) }
                if (m > .65f) { nf = fat.lay(nf, x, y - high * .55f, x + 6 * u, y - high * .62f); nf = fat.lay(nf, x + 6 * u, y - high * .62f, x + 6 * u, y - high * .95f); if (winter < .5f) { val p = petals[k - 1]; var n = petal[k - 1]; p[n++] = x; p[n++] = y - high - 2 * u; petal[k - 1] = n } }
                continue
            }
            val n = 3 + k % 3; val high = (6 + 21 * m) * u
            for (j in 0 until n) {
                val s = j - (n - 1) / 2f; val lean = s * .26f + sway; val t = high * (1f - .11f * abs(s)); val fx = x + s * 1.7f * u; val mx = fx + lean * t * .32f; val my = y - t * .55f; val ex = fx + lean * t * .95f; val ey = y - t * (1f - .10f * abs(lean))
                if ((j + k) % 2 == 0) { nb = blades.lay(nb, fx, y, mx, my); nb = blades.lay(nb, mx, my, ex, ey) } else { nl = leaves.lay(nl, fx, y, mx, my); nl = leaves.lay(nl, mx, my, ex, ey) }
            }
            if (m > .5f && winter < .6f) {
                val up = high * 1.22f; val ex = x + sway * up; val ey = y - up; nb = blades.lay(nb, x, y, ex, ey)
                val p = petals[k - 1]; var q = petal[k - 1]; val r = (1.6f + 1.9f * m) * u
                if (k == 2) for (j in 0 until 4) { p[q++] = ex - sway * j * 3 * u; p[q++] = ey + j * 3.1f * u } // an ear of grass
                else { for (j in 0 until 4) { val a = j * PI.toFloat() / 2 + k; p[q++] = ex + cos(a) * r; p[q++] = ey + sin(a) * r }; hearts[nh++] = ex; hearts[nh++] = ey }
                petal[k - 1] = q
            }
        }
        val autumn = (1 - abs((g.time / Garden.DAY.toFloat()) % Garden.YEAR - 25f) / 9f).coerceIn(0f, 1f)
        line.strokeWidth = 2f * u
        line.color = mixed(mixed(GardenInk.moss, GardenInk.madder, autumn * .45f), GardenInk.cream, winter * .55f); if (nb > 0) c.drawLines(blades, 0, nb, line)
        line.color = mixed(mixed(mixed(GardenInk.moss, GardenInk.gold, .38f), GardenInk.gold, autumn * .7f), GardenInk.white, winter * .5f); if (nl > 0) c.drawLines(leaves, 0, nl, line)
        if (nf > 0) { line.strokeWidth = 6f * u; line.color = mixed(GardenInk.spruce, GardenInk.black, .16f); c.drawLines(fat, 0, nf, line); line.strokeWidth = 3.4f * u; line.color = mixed(GardenInk.spruce, GardenInk.grass, .5f); c.drawLines(fat, 0, nf, line) }
        line.strokeWidth = 4.2f * u; for (k in 0 until 5) if (petal[k] > 0) { line.color = GardenInk.flowers[k]; c.drawPoints(petals[k], 0, petal[k], line) }
        if (nh > 0) { line.strokeWidth = 3f * u; line.color = GardenInk.cream; c.drawPoints(hearts, 0, nh, line) }
    }

    private fun beast(c: Canvas, g: Garden, v: GardenView, i: Int) {
        val kind = g.kind[i]; val coat = coatOf(g.hue[i]); val y0 = ry[i]; val x = atX(rx[i], y0); val y = atY(y0); val young = (g.age(i) / (4f * Garden.DAY)).coerceIn(0f, 1f)
        val s = unit * far(y0 / Garden.WIDE) * .56f * (.55f + .55f * g.size[i]) * (.55f + .45f * young) * grow[i] * (if (kind == Garden.HUNTER) 1.18f else 1f); val go = g.gait[i]; val rest = lie[i]
        fill.color = alpha(GardenInk.black, 46); box.set(x - 25 * s, y - 4 * s, x + 25 * s, y + 5 * s); c.drawOval(box, fill)
        val step = walk[i]; val leg = 13f * (1 - rest * .8f); val hop = if (go > 1f) abs(sin(step)) * 5f else if (go > .1f) abs(sin(step)) * 1.4f else 0f; val breath = 1f + .018f * sin(v.clock * 1.9f + i)
        c.save(); c.translate(x, y - (leg + 11 + hop) * s); val f = face[i].let { if (abs(it) < .12f) .12f else it }; c.scale(f * s, s); if (go > 1f) c.rotate(-5f * sin(step))
        // Tail and legs are threads; the rest is cloth.
        line.color = darks[coat]
        if (kind == Garden.GRAZER) { fill.color = GardenInk.cream; c.drawCircle(-24f, 0f + rest * 3, 5.2f, fill) }
        else { val t = sin(v.clock * 2.2f + i) * 5; curl[0] = -26f; curl[1] = 0f; curl[2] = -34f; curl[3] = -3f + t * .4f; curl[4] = -34f; curl[5] = -3f + t * .4f; curl[6] = -40f; curl[7] = -12f + t; curl[8] = -40f; curl[9] = -12f + t; curl[10] = -37f; curl[11] = -19f + t * 1.3f; line.strokeWidth = 4.2f; c.drawLines(curl, 0, 12, line) }
        val swing = 7f * minOf(1f, go * 1.4f)
        for (l in 0 until 4) { val at = if (l < 2) -14f + l * 6 else 6f + l * 4; val a = sin(step + (if (l == 0 || l == 3) 0f else PI.toFloat())) * swing; legs[4 * l] = at; legs[4 * l + 1] = 8f; legs[4 * l + 2] = at + a; legs[4 * l + 3] = 10f + leg + (if (go > .1f) -abs(a) * .12f else 0f) }
        line.strokeWidth = if (kind == Garden.GRAZER) 4.4f else 3.8f; c.drawLines(legs, line)
        box.set(-BODY_W / 2, -BODY_H / 2 * breath, BODY_W / 2, BODY_H / 2); c.drawBitmap(body(kind, coat), null, box, cloth)
        c.translate(18f, if (kind == Garden.GRAZER) -7f + rest * 5 else -6f + rest * 6); c.rotate(bow[i] * 62f + (if (bow[i] > .5f) sin(v.clock * 6f + i) * 5f else 0f) + rest * 14f - (if (g.doing[i] == Garden.FLEES) 12f else 0f))
        box.set(-6f, -19f, HEAD - 6f, HEAD - 19f); c.drawBitmap(head(kind, coat, rest > .6f), null, box, cloth)
        c.restore()
    }

    /** One of them alone, standing still, for its own page. */
    fun portrait(c: Canvas, wide: Float, high: Float, kind: Int, hue: Float, size: Float) {
        val coat = coatOf(hue); val s = minOf(wide / 96f, high / 66f) * (.70f + .17f * size)
        c.save(); c.translate(wide / 2 - 3 * s, high / 2 - 1 * s); c.scale(s, s)
        line.color = darks[coat]; if (kind == Garden.GRAZER) { fill.color = GardenInk.cream; c.drawCircle(-24f, 0f, 5.2f, fill) } else { line.strokeWidth = 4.2f; c.drawLine(-26f, 0f, -35f, -4f, line); c.drawLine(-35f, -4f, -40f, -15f, line) }
        for (l in 0 until 4) { val at = if (l < 2) -14f + l * 6 else 6f + l * 4; legs[4 * l] = at; legs[4 * l + 1] = 8f; legs[4 * l + 2] = at; legs[4 * l + 3] = 24f }
        line.strokeWidth = if (kind == Garden.GRAZER) 4.4f else 3.8f; c.drawLines(legs, line)
        box.set(-BODY_W / 2, -BODY_H / 2, BODY_W / 2, BODY_H / 2); c.drawBitmap(body(kind, coat), null, box, cloth)
        c.translate(18f, -7f); box.set(-6f, -19f, HEAD - 6f, HEAD - 19f); c.drawBitmap(head(kind, coat, false), null, box, cloth); c.restore()
    }

    /** Whoever is gone leaves a thread that comes loose. */
    private fun ghosts(c: Canvas) {
        for (i in 0 until GHOSTS) {
            val t = gt[i] / 1.6f; if (t >= 1f) continue
            val x = atX(gx[i], gy[i]); val y = atY(gy[i]); val s = unit * far(gy[i] / Garden.WIDE); var px = 0f; var py = 0f; var n = 0
            for (k in 0..14) { val a = k * .62f + t * 2; val r = (1 - t * .3f) * k * .8f * s; val qx = x + cos(a) * r + t * k * 1.4f * s; val qy = y - (9 + 16 * t) * s + sin(a) * r; if (k > 0) n = curl.lay(n, px, py, qx, qy); px = qx; py = qy }
            line.color = alpha(gc[i], ((1 - t) * 255).toInt()); line.strokeWidth = 2.4f * s; c.drawLines(curl, 0, n, line)
        }
    }

    /** In the dark the eyes of the hunters are seen, and on warm nights fireflies. */
    private fun lamps(c: Canvas, g: Garden, v: GardenView, night: Float) {
        var n = 0
        for (i in 0 until Garden.BEINGS) if (g.kind[i] == Garden.HUNTER && lie[i] < .5f && n < eyes.size) { val s = unit * far(ry[i] / Garden.WIDE) * .56f * (.55f + .55f * g.size[i]) * 1.18f; eyes[n++] = atX(rx[i], ry[i]) + face[i] * 30.5f * s; eyes[n++] = atY(ry[i]) - 33 * s }
        if (n > 0) { line.color = alpha(GardenInk.gold, (night * 235).toInt()); line.strokeWidth = 2.6f * unit; c.drawPoints(eyes, 0, n, line) }
        if (g.warmth < .4f) return
        for (i in 0 until 16) { val a = v.clock * (.16f + .02f * (i % 5)) + i * 2.4f; many[2 * i] = w * (fract(i * .5698403f) + .05f * sin(a * 1.3f)); many[2 * i + 1] = top + (h - top) * (fract(i * .755f) * .86f + .04f + .03f * cos(a)) }
        line.color = alpha(GardenInk.gold, (night * 46).toInt()); line.strokeWidth = 11 * unit; c.drawPoints(many, 0, 32, line); line.color = alpha(GardenInk.cream, (night * 225).toInt()); line.strokeWidth = 2.6f * unit; c.drawPoints(many, 0, 32, line)
    }

    private fun weather(c: Canvas, g: Garden, v: GardenView) {
        val cold = g.warmth < .27f && start != Garden.DESERT
        if (cold && damp < .5f || cold && g.rain > 0) {
            for (i in 0 until DROPS) { many[2 * i] = fract(i * .5698403f + .03f * sin(v.clock * .7f + i)) * w; many[2 * i + 1] = fract(i * .7548777f + v.clock * (.035f + .012f * (i % 4))) * h }
            line.color = alpha(GardenInk.white, 215); line.strokeWidth = 3f * unit; c.drawPoints(many, 0, DROPS * 2, line)
        } else if (damp > .03f) {
            for (i in 0 until DROPS) { val x = fract(i * .5698403f + v.clock * .02f * g.windX) * w; val y = fract(i * .7548777f + v.clock * (1.1f + .1f * (i % 5))) * h; many.lay(4 * i, x, y, x + g.windX * 5 * dp, y + 13 * dp) }
            line.color = alpha(GardenInk.white, (damp * 120).toInt()); line.strokeWidth = 1.3f * dp; c.drawLines(many, 0, DROPS * 4, line)
        }
        val blows = hypot(g.windX, g.windY)
        if (blows > .35f) {
            for (i in 0 until 14) { val a = fract(i * .618f + v.clock * .32f * (if (g.windX < 0) -1 else 1)); val x = a * w * 1.3f - w * .15f; val y = top + (h - top) * fract(i * .381f + v.clock * .02f * g.windY); many.lay(4 * i, x, y, x + g.windX * 26 * unit, y + g.windY * 12 * unit) }
            line.color = alpha(GardenInk.white, (blows * 70).toInt().coerceAtMost(110)); line.strokeWidth = 1.5f * unit; c.drawLines(many, 0, 56, line)
        }
    }

    /** How large the letters of the names are. */
    var text = 13f
    /** Kept beside the garden's own list, so that no list is walked with a new object in each picture. */
    var called: Array<String> = emptyArray(); var callers: IntArray = IntArray(0)

    private fun names(c: Canvas, g: Garden, v: GardenView) {
        letters.textSize = text * dp / v.zoom.coerceAtMost(1.6f)
        for (n in callers.indices) { val i = place(callers[n]); if (i >= 0) c.drawText(called[n], atX(rx[i], ry[i]), atY(ry[i]) - (36 * (.5f + .5f * g.size[i])) * unit * far(ry[i] / Garden.WIDE), letters) }
        val i = place(v.chosen); if (i < 0) return
        val s = unit * far(ry[i] / Garden.WIDE) * (.7f + .4f * g.size[i]); val x = atX(rx[i], ry[i]); val y = atY(ry[i]) - 11 * s
        line.color = GardenInk.cream; line.strokeWidth = 2f * unit; line.pathEffect = seam; box.set(x - 25 * s, y - 21 * s, x + 25 * s, y + 18 * s); c.drawOval(box, line); line.pathEffect = null
    }
    private fun place(id: Int): Int { if (id != 0) for (i in who.indices) if (who[i] == id) return i; return -1 }

    private fun finger(c: Canvas, v: GardenView) {
        val x = v.handX; val y = v.handY
        when (v.hand) {
            GardenHand.RAIN -> {
                fill.color = alpha(mixed(GardenInk.white, GardenInk.woad, .34f), 235); val s = 17 * unit; val cy = y - 74 * unit
                c.drawCircle(x - s, cy, s * .75f, fill); c.drawCircle(x, cy - s * .45f, s, fill); c.drawCircle(x + s, cy, s * .8f, fill); box.set(x - s * 1.7f, cy - s * .1f, x + s * 1.8f, cy + s * .75f); c.drawRoundRect(box, s * .4f, s * .4f, fill)
                for (i in 0 until 18) { val a = x + (fract(i * .618f) - .5f) * 54 * unit; val b = cy + 14 * unit + fract(i * .37f + v.clock * 1.7f) * 66 * unit; many.lay(4 * i, a, b, a, b + 8 * unit) }
                line.color = alpha(GardenInk.woad, 220); line.strokeWidth = 1.8f * unit; c.drawLines(many, 0, 72, line)
            }
            GardenHand.WARM -> { val r = (58 + 4 * sin(v.clock * 5)) * unit; c.save(); c.translate(x, y); c.scale(r, r * .7f); warmth.alpha = 170; c.drawCircle(0f, 0f, 1f, warmth); c.restore() }
            GardenHand.WIND -> {
                for (i in 0 until 9) { val b = y + (i - 4) * 8 * unit; val a = x + sin(i * 2.1f + v.clock * 9) * 12 * unit; many.lay(4 * i, a, b, a - v.handDX.coerceIn(-60 * unit, 60 * unit) - 6 * unit, b - v.handDY.coerceIn(-30 * unit, 30 * unit)) }
                line.color = alpha(GardenInk.white, 190); line.strokeWidth = 2 * unit; c.drawLines(many, 0, 36, line)
            }
            else -> Unit
        }
    }

    /** What is on this side of the glass: drops that run down, the light in it, and the page around it. */
    private fun overGlass(c: Canvas, v: GardenView) {
        if (pearls > .02f) {
            for (i in 0 until PEARLS) { val runs = if (i % 4 == 0) fract(v.clock * .035f + i * .29f) else fract(i * .7548777f + .2f); many[2 * i] = fract(i * .5698403f + .31f) * w + (if (i % 4 == 0) sin(runs * 20) * 2 * dp else 0f); many[2 * i + 1] = runs * h }
            line.color = alpha(GardenInk.white, (pearls * 84).toInt()); line.strokeWidth = 6 * dp; c.drawPoints(many, 0, PEARLS * 2, line)
            for (i in 0 until PEARLS) { many[2 * i] -= 1.2f * dp; many[2 * i + 1] -= 1.4f * dp }
            line.color = alpha(GardenInk.white, (pearls * 220).toInt()); line.strokeWidth = 1.8f * dp; c.drawPoints(many, 0, PEARLS * 2, line)
        }
        if (v.page == 0) return
        fill.color = v.page; c.drawPath(glass, fill)
        shine.style = Paint.Style.STROKE; shine.strokeWidth = 5 * dp; shine.alpha = 120; c.drawPath(rim, shine)
        line.color = alpha(GardenInk.white, 70); line.strokeWidth = 1.2f * dp; c.drawPath(rim, line)
    }
}

/** A still picture of a garden, for a card. */
internal fun gardenPicture(g: Garden, wide: Int, high: Int, dp: Float): Bitmap {
    val b = Bitmap.createBitmap(wide, high, Bitmap.Config.ARGB_8888); val art = GardenArt(dp)
    art.fit(wide.toFloat(), high.toFloat(), g.start); art.follow(g, 0f); art.draw(Canvas(b), g, GardenView().also { it.clock = 3f })
    return b
}
