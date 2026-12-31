package app.relay.worlds

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import app.relay.ui.Night
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/**
 * What a sky is drawn with. All of it is made once: the night cloth, balls of yarn, their light. While a sky moves they are only laid down, so that no
 * object is made for a picture. [dp]: pixels in one dp.
 */
internal class SkyArt(val dp: Float) {
    /** A dye as light: on the night cloth it is brighter than on a page. */
    val light = IntArray(8) { lerp(Night.dyes[it].solid, Color.White, 0.18f).toArgb() }
    val pale = IntArray(8) { lerp(Night.dyes[it].solid, Color.White, 0.62f).toArgb() }
    val words = Night.text.toArgb(); val night = GROUND.toArgb(); val wrong = Night.danger.toArgb(); val black = Night.scrim.toArgb()
    private val tint = Array(8) { PorterDuffColorFilter(light[it], PorterDuff.Mode.MULTIPLY) }
    private val shine = Array(8) { PorterDuffColorFilter(pale[it], PorterDuff.Mode.MULTIPLY) }

    val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val flat = Paint()
    private val laid = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val box = RectF(); private val part = Rect()

    private val weave = cloth()
    private val weaves = Paint().apply { shader = BitmapShader(weave, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT) }
    private val haze = haze()
    private val glow = round { c, p, r -> p.shader = RadialGradient(r, r, r, intArrayOf(-1, 0x66FFFFFF, 0x1EFFFFFF, 0x00FFFFFF), floatArrayOf(0f, 0.28f, 0.6f, 1f), Shader.TileMode.CLAMP); c.drawCircle(r, r, r, p) }
    private val yarn = round(::ball)
    private val dusk = round { c, p, r -> p.shader = RadialGradient(r * 1.5f, r, r * 1.62f, intArrayOf(0x00000000, 0x18000000, 0xB8000000.toInt()), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP); c.drawCircle(r, r, r * 0.965f, p) }

    private fun round(make: (Canvas, Paint, Float) -> Unit): Bitmap = Bitmap.createBitmap(SPRITE, SPRITE, Bitmap.Config.ARGB_8888).also { make(Canvas(it), Paint(Paint.ANTI_ALIAS_FLAG), SPRITE / 2f) }

    /** A ball of wool in greys: three layers of thread, wound in three directions. */
    private fun ball(c: Canvas, p: Paint, r: Float) {
        fun grey(v: Int, a: Int = 255) = (a shl 24) or (v shl 16) or (v shl 8) or v
        p.shader = RadialGradient(r * 0.8f, r * 0.75f, r * 1.3f, intArrayOf(grey(238), grey(196), grey(140)), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        val whole = android.graphics.Path().apply { addCircle(r, r, r * 0.965f, android.graphics.Path.Direction.CW) }
        c.drawPath(whole, p); p.shader = null; p.style = Paint.Style.STROKE
        c.save(); c.clipPath(whole)
        for ((turn, from, to) in listOf(Triple(-38f, -0.95f, 0.95f), Triple(52f, -0.5f, 0.62f), Triple(8f, -0.16f, 0.4f))) {
            c.save(); c.rotate(turn, r, r); val n = ((to - from) * 9).toInt().coerceAtLeast(3)
            for (k in 0..n) {
                val u = from + (to - from) * k / n; val high = r * (0.25f + 0.5f * (1 - u * u)); val y = r + u * r
                p.strokeWidth = r * 0.115f; p.color = grey(if (k % 2 == 0) 226 else 204); box.set(-r * 0.1f, y - high * 0.42f, 2.1f * r, y + high * 0.42f); c.drawArc(box, 8f, 164f, false, p)
                p.strokeWidth = r * 0.028f; p.color = grey(70, 120); box.offset(0f, r * 0.062f); c.drawArc(box, 8f, 164f, false, p)
            }
            c.restore()
        }
        c.restore()
    }

    /** The night, woven: a piece that fits to itself on all four sides. */
    private fun cloth(): Bitmap {
        val k = (1.5f * dp).toInt().coerceAtLeast(1); val cells = 24; val side = cells * 2 * k; val b = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888); val row = IntArray(side)
        for (y in 0 until side) {
            for (x in 0 until side) {
                val i = x / (2 * k); val j = y / (2 * k); val over = (i + j) % 2 == 0; val along = if (over) x % (2 * k) else y % (2 * k)
                val slub = ((i * 73 + j * 151 + (i * j) % 7 * 31) % 17) / 17f * 0.10f; val f = (if (along == 0) 0.74f else if (over) 1.0f else 0.92f) + slub
                row[x] = Color((GROUND.red * f).coerceAtMost(1f), (GROUND.green * f).coerceAtMost(1f), (GROUND.blue * f).coerceAtMost(1f)).toArgb()
            }
            b.setPixels(row, 0, side, 0, y, side, 1)
        }
        return b
    }
    /** Dye that ran into the cloth: large soft clouds. Small, and drawn large. */
    private fun haze(): Bitmap {
        val w = 64; val h = 64; val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val spots = listOf(floatArrayOf(0.18f, 0.22f, 0.30f, 5f, 0.34f), floatArrayOf(0.82f, 0.40f, 0.26f, 6f, 0.24f), floatArrayOf(0.42f, 0.84f, 0.34f, 4f, 0.24f), floatArrayOf(0.95f, 0.92f, 0.22f, 7f, 0.16f))
        for (y in 0 until h) for (x in 0 until w) {
            var r = 0f; var g = 0f; var bl = 0f; var a = 0f; val u = x / (w - 1f); val v = y / (h - 1f)
            for (s in spots) { val d = ((u - s[0]) * (u - s[0]) + (v - s[1]) * (v - s[1])) / (s[2] * s[2]); val k = s[4] * exp(-d) * (0.8f + 0.2f * sin(u * 17f + s[3]) * cos(v * 13f)); val c = Night.dyes[s[3].toInt()].cloth; r += c.red * k; g += c.green * k; bl += c.blue * k; a += k }
            b.setPixel(x, y, if (a <= 0.002f) 0 else Color((r / a).coerceIn(0f, 1f), (g / a).coerceIn(0f, 1f), (bl / a).coerceIn(0f, 1f), a.coerceAtMost(0.6f)).toArgb())
        }
        return b
    }

    fun ground(c: Canvas, w: Float, h: Float) {
        c.drawRect(0f, 0f, w, h, weaves)
        part.set(0, 0, haze.width, haze.height); box.set(-w * 0.1f, -h * 0.1f, w * 1.1f, h * 1.1f); laid.colorFilter = null; laid.alpha = 255; c.drawBitmap(haze, part, box, laid)
    }
    private fun lay(c: Canvas, b: Bitmap, x: Float, y: Float, r: Float) { box.set(x - r, y - r, x + r, y + r); c.drawBitmap(b, null, box, laid) }
    fun glow(c: Canvas, x: Float, y: Float, r: Float, dye: Int, alpha: Float) { laid.colorFilter = tint[dye]; laid.alpha = (alpha * 255).toInt().coerceIn(0, 255); lay(c, glow, x, y, r) }
    /** [turn]: how far the ball has rolled, in degrees. */
    fun ball(c: Canvas, x: Float, y: Float, r: Float, dye: Int, turn: Float, bright: Boolean, alpha: Float = 1f) { laid.colorFilter = if (bright) shine[dye] else tint[dye]; laid.alpha = (alpha * 255).toInt().coerceIn(0, 255); c.save(); c.rotate(turn, x, y); lay(c, yarn, x, y, r); c.restore() }
    /** The night side of a ball. [to]: where the light comes from, in degrees. */
    fun dusk(c: Canvas, x: Float, y: Float, r: Float, to: Float) { laid.colorFilter = null; laid.alpha = 255; c.save(); c.rotate(to, x, y); lay(c, dusk, x, y, r); c.restore() }
    fun disc(c: Canvas, x: Float, y: Float, r: Float, color: Int) { flat.isAntiAlias = true; flat.color = color; c.drawCircle(x, y, r, flat) }
    fun arc(c: Canvas, x: Float, y: Float, r: Float, from: Float, sweep: Float, p: Paint) { box.set(x - r, y - r, x + r, y + r); c.drawArc(box, from, sweep, false, p) }

    companion object {
        private const val SPRITE = 192
        val GROUND = lerp(Night.vault, Night.dyes[5].cloth, 0.26f)
        private var made: SkyArt? = null
        /** One for the whole app: the skies in a chat share it. */
        fun of(dp: Float): SkyArt = synchronized(this) { made?.takeIf { it.dp == dp } ?: SkyArt(dp).also { made = it } }
        const val TURN = (180 / PI).toFloat()
    }
}
