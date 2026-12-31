package app.relay.worlds

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import app.relay.ui.Night
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Draws a [ShapeWorld]. The same hand draws on the screen and in the film. It makes no objects while it draws, except when the size or the dyes change.
 * [keep]: the ground is kept as a picture, for a canvas without the help of the graphics chip.
 */
internal class ShapePaint(private val keep: Boolean = false) {
    private class Tint(val solid: Int, val light: Int, val dim: Int, val deep: Int)
    private var dyes = IntArray(0); private var tints = emptyArray<Tint>(); private var ground = 0; private var wide = 0; private var high = 0
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val flat = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val rows = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.BUTT }
    private val weave = Paint(); private val shade = Paint(); private val plain = Paint()
    private var cloth: Bitmap? = null
    private val path = Path(); private val back = Path()
    private val at = FloatArray(2 * 400)
    private val seg = FloatArray(4 * 400)
    /** The threads of the cloth, by dye and by how loud they were. */
    private val woven = Array(MANY * 3) { FloatArray(0) }; private val count = IntArray(MANY * 3)
    private val bell = Path().apply { moveTo(-0.12f, 0f); cubicTo(-0.55f, 0.1f, -0.42f, 0.8f, -0.85f, 1.25f); lineTo(0.85f, 1.25f); cubicTo(0.42f, 0.8f, 0.55f, 0.1f, 0.12f, 0f); close() }
    private var u = 1f

    fun draw(c: Canvas, w: Int, h: Int, world: ShapeWorld, chosen: IntArray) {
        if (w < 2 || h < 2) return
        if (w != wide || h != high || !chosen.contentEquals(dyes)) dress(w, h, chosen)
        u = min(w, h).toFloat()
        val kept = cloth
        if (kept != null) c.drawBitmap(kept, 0f, 0f, plain) else { c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), weave); c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), shade) }
        if (world.turn >= 1f || world.before == world.look) return one(c, world, world.look)
        // The new look is drawn in from the left, like a piece of cloth that is pulled over; its hem runs ahead.
        val t = world.turn; val x = w * t * t * (3f - 2f * t)
        c.save(); c.clipRect(x, 0f, w.toFloat(), h.toFloat()); one(c, world, world.before); c.restore()
        c.save(); c.clipRect(0f, 0f, x, h.toFloat()); one(c, world, world.look); c.restore()
        line.color = tints[0].light; line.strokeWidth = u * 0.008f; path.rewind(); path.moveTo(x, 0f)
        for (i in 1..24) path.lineTo(x + sin(i * 1.3f + t * 9f) * u * 0.008f, h * i / 24f)
        c.drawPath(path, line)
    }

    private fun one(c: Canvas, w: ShapeWorld, look: Int) { when (look) { 0 -> rings(c, w); 1 -> hills(c, w); 2 -> sparks(c, w); 3 -> cloth(c, w); 4 -> bells(c, w); else -> knot(c, w) } }

    private fun dress(w: Int, h: Int, chosen: IntArray) {
        val all = chosen.filter { it in Night.dyes.indices }.distinct().take(MANY).ifEmpty { listOf(0) }
        fun deep(x: Color, f: Float) = Color(x.red * f, x.green * f, x.blue * f)
        tints = Array(all.size) { i -> val d = Night.dyes[all[i]]; Tint(d.solid.toArgb(), lerp(d.solid, d.onCloth, 0.5f).toArgb(), lerp(d.cloth, d.solid, 0.35f).toArgb(), deep(d.cloth, 0.75f).toArgb()) }
        dyes = chosen.copyOf(); wide = w; high = h
        val base = deep(Night.dyes[all[0]].cloth, 0.30f); ground = base.toArgb()
        val size = 4; val tile = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        for (y in 0 until size) for (x in 0 until size) { val over = (x / 2 + y / 2) % 2 == 0; val along = if (over) y % 2 else x % 2; tile.setPixel(x, y, deep(base, (if (over) 1.10f else 0.94f) * if (along == 0) 0.90f else 1.06f).toArgb()) }
        weave.shader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply { val k = min(w, h) / 420f; setLocalMatrix(Matrix().apply { setScale(k, k) }) }
        val dark = Night.scrim
        shade.shader = RadialGradient(w / 2f, h / 2f, sqrt(w.toFloat() * w + h.toFloat() * h) / 2f, intArrayOf(dark.copy(alpha = 0f).toArgb(), dark.copy(alpha = 0.12f).toArgb(), dark.copy(alpha = 0.62f).toArgb()), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        cloth = if (!keep) null else Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { val c = Canvas(it); c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), weave); c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), shade) }
    }

    private fun tint(i: Int) = tints[Math.floorMod(i, tints.size)]
    private fun put(w: ShapeWorld, i: Int, x: Float, y: Float) { w.bend(x, y); at[2 * i] = w.bx * u; at[2 * i + 1] = w.by * u }

    /** The first [n] points as one twisted thread. */
    private fun thread(c: Canvas, n: Int, t: Tint, width: Float, closed: Boolean) {
        path.rewind(); path.moveTo(at[0], at[1]); for (i in 1 until n) path.lineTo(at[2 * i], at[2 * i + 1]); if (closed) path.close()
        line.color = t.solid; line.strokeWidth = width * u; c.drawPath(path, line)
        // Every other piece of it catches the light: by that one sees the twist.
        var k = 0; var i = 0
        while (i + 1 < n) { seg[k++] = at[2 * i]; seg[k++] = at[2 * i + 1]; seg[k++] = at[2 * i + 2]; seg[k++] = at[2 * i + 3]; i += 2 }
        line.color = t.light; line.strokeWidth = width * u * 0.42f; c.drawLines(seg, 0, k, line)
    }

    private fun rings(c: Canvas, w: ShapeWorld) {
        val s = w.own[0]; val cx = w.w / 2; val cy = w.h / 2; val bass = w.level[ShapeTone.BASS]; val kick = w.level[ShapeTone.BEAT]
        for (i in 0 until ShapeWorld.WAVES) { // what a beat has thrown out
            val a = s[i]; if (a < 0f) continue
            val r = 0.12f + 0.75f * a; for (k in 0 until 72) { val x = k * 2 * PI.toFloat() / 72; put(w, k, cx + cos(x) * r, cy + sin(x) * r) }
            path.rewind(); path.moveTo(at[0], at[1]); for (k in 1 until 72) path.lineTo(at[2 * k], at[2 * k + 1]); path.close()
            line.color = tint(i).dim; line.alpha = (255 * (1f - a)).toInt(); line.strokeWidth = u * 0.010f * (1.2f - a); c.drawPath(path, line)
        }
        for (i in 5 downTo 0) {
            val v = w.level[1 + i * 2] * 0.6f + w.level[2 + i * 2] * 0.4f; val r = (0.125f + 0.058f * i) * (1f + 0.10f * bass); val leaves = 3 + i; val high = 0.008f + 0.046f * v; val turn = s[ShapeWorld.WAVES + i]
            for (k in 0 until 120) { val a = k * 2 * PI.toFloat() / 120; val x = r + high * sin(a * leaves + turn * 2f) + high * 0.35f * sin(a * (leaves * 2 + 1) - turn * 3f); put(w, k, cx + cos(a + turn * 0.3f) * x, cy + sin(a + turn * 0.3f) * x) }
            thread(c, 120, tint(i), 0.0055f + 0.010f * v, true)
        }
        val high = w.level[ShapeTone.TREBLE]; var k = 0
        for (i in 0 until 72) {
            val a = i * 2 * PI.toFloat() / 72 + w.time * 0.05f; val long = 0.008f + 0.055f * w.level[10 + i % 6] * (0.4f + 0.6f * high); val r = 0.445f
            w.bend(cx + cos(a) * r, cy + sin(a) * r); seg[k++] = w.bx * u; seg[k++] = w.by * u; w.bend(cx + cos(a) * (r + long), cy + sin(a) * (r + long)); seg[k++] = w.bx * u; seg[k++] = w.by * u
        }
        line.color = tint(1).light; line.strokeWidth = u * 0.005f; c.drawLines(seg, 0, k, line)
        yarn(c, w, cx, cy, 0.045f + 0.045f * bass + 0.012f * kick, tint(0))
    }

    /** A ball of yarn. */
    private fun yarn(c: Canvas, w: ShapeWorld, x: Float, y: Float, r: Float, t: Tint) {
        w.bend(x, y); val px = w.bx * u; val py = w.by * u; val q = r * u
        flat.color = t.solid; c.drawCircle(px, py, q, flat)
        c.save(); c.translate(px, py); line.strokeWidth = q * 0.09f
        for (set in 0 until 3) {
            c.rotate(60f + 6f * sin(w.time * 0.5f)); line.color = if (set == 1) t.light else t.deep
            for (i in -2..2) { val o = i * 0.32f * q; val half = sqrt((q * q - o * o).coerceAtLeast(0f)) * 0.90f; path.rewind(); path.moveTo(-half, o); path.quadTo(0f, o + q * 0.28f, half, o); if ((i + set) % 2 == 0) c.drawPath(path, line) }
        }
        c.restore()
    }

    private fun hills(c: Canvas, w: ShapeWorld) {
        val s = w.own[1]; val sky = w.h * if (w.w > w.h) 0.42f else 0.36f; val cx = w.w / 2
        var k = 0; val high = w.level[ShapeTone.TREBLE]
        for (i in 0 until 46) { // stars, sewn as small crosses
            val x = frac(i * 0.61803f + 0.13f) * w.w; val y = frac(i * 0.38197f * 1.7f) * sky * 0.92f; val r = 0.003f + 0.010f * high * frac(i * 0.7548f)
            seg[k++] = (x - r) * u; seg[k++] = y * u; seg[k++] = (x + r) * u; seg[k++] = y * u; seg[k++] = x * u; seg[k++] = (y - r) * u; seg[k++] = x * u; seg[k++] = (y + r) * u
        }
        line.color = tint(2).light; line.strokeWidth = u * 0.0028f; c.drawLines(seg, 0, k, line)
        w.bend(cx, sky * 0.62f); val mx = w.bx * u; val my = w.by * u; val moon = (0.085f + 0.055f * w.level[ShapeTone.LOUD] + 0.01f * w.level[ShapeTone.BEAT]) * u
        flat.color = tint(1).solid; c.drawCircle(mx, my, moon, flat)
        line.color = ground; line.strokeWidth = moon * 0.07f
        for (i in 0 until 5) { val y = moon * (0.05f + 0.19f * i); val half = sqrt((moon * moon - y * y).coerceAtLeast(0f)); c.drawLine(mx - half, my + y, mx + half, my + y, line) }
        for (old in 0 until ShapeWorld.RIDGES) ridge(c, w, s, old, sky, cx) // from far to near: the newest is the farthest, and each one hides what lies behind it
    }

    private fun ridge(c: Canvas, w: ShapeWorld, s: FloatArray, old: Int, sky: Float, cx: Float) {
        val d = (old + s[0]) / ShapeWorld.RIDGES; val y = sky + (w.h * 1.04f - sky) * d.pow(1.7f); val size = 0.20f + 1.25f * d
        val o = 2 + old * ShapeTone.BANDS; val n = 41; val half = w.w * (0.56f + 0.25f * d); val seen = w.w * 0.5f / half
        for (j in 0 until n) {
            val side = abs(j - 20) / 20f; val f = (side / seen).coerceAtMost(1f) * (ShapeTone.BANDS - 1); val b = f.toInt().coerceAtMost(ShapeTone.BANDS - 2); val t = f - b
            // Low sounds make the mountains at both sides, high ones the small folds in the valley one flies through.
            val v = s[o + ShapeTone.BANDS - 1 - b] * (1 - t) + s[o + ShapeTone.BANDS - 2 - b] * t
            put(w, j, cx + (j - 20) / 20f * half, y - (0.012f + v * 0.24f * (0.35f + 0.65f * side)) * size)
        }
        path.rewind(); path.moveTo(at[0], at[1]); for (j in 1 until n) path.lineTo(at[2 * j], at[2 * j + 1])
        val low = (y + 0.16f * size) * u; path.lineTo(at[2 * n - 2], low); path.lineTo(at[0], low); path.close()
        flat.color = ground; c.drawPath(path, flat)
        val number = (s[1].toInt() - old + 840) % 840
        thread(c, n, tint(number / 3), (0.0022f + 0.0075f * d), false)
    }
    private fun frac(x: Float) = x - kotlin.math.floor(x)

    private fun sparks(c: Canvas, w: ShapeWorld) {
        val s = w.own[2]
        for (t in tints.indices) for (thick in 0 until 3) {
            var k = 0
            for (i in 0 until ShapeWorld.LINT) {
                val p = 1 + i * 6; val left = s[p + 4]; if (left <= 0f || (left * 2.99f).toInt() != thick || (s[p + 5] * 997).toInt() % tints.size != t || k >= seg.size) continue
                val x = s[p] * u; val y = s[p + 1] * u; seg[k++] = x; seg[k++] = y; seg[k++] = x - s[p + 2] * 0.075f * u - 0.5f; seg[k++] = y - s[p + 3] * 0.075f * u - 0.5f
            }
            line.color = if (thick == 2) tints[t].light else if (thick == 1) tints[t].solid else tints[t].dim; line.strokeWidth = u * (0.0035f + 0.0030f * thick); if (k > 0) c.drawLines(seg, 0, k, line)
        }
        // Loose ends that stand out as far as each band is loud.
        for (i in 0 until 32) {
            val a = i * 2 * PI.toFloat() / 32 + w.time * 0.15f; val r = 0.08f + 0.05f * w.level[ShapeTone.BASS]; val long = 0.02f + 0.16f * w.level[i % 16]
            w.bend(w.w / 2 + cos(a) * r, w.h / 2 + sin(a) * r); path.rewind(); path.moveTo(w.bx * u, w.by * u)
            w.bend(w.w / 2 + cos(a + 0.12f) * (r + long * 0.6f), w.h / 2 + sin(a + 0.12f) * (r + long * 0.6f)); val qx = w.bx * u; val qy = w.by * u
            w.bend(w.w / 2 + cos(a - 0.06f) * (r + long), w.h / 2 + sin(a - 0.06f) * (r + long)); path.quadTo(qx, qy, w.bx * u, w.by * u)
            line.color = tint(i % 16 / 4).solid; line.strokeWidth = u * 0.005f; c.drawPath(path, line)
        }
        yarn(c, w, w.w / 2, w.h / 2, 0.09f + 0.055f * w.level[ShapeTone.BASS] + 0.012f * w.level[ShapeTone.BEAT], tint(0))
    }

    private fun cloth(c: Canvas, w: ShapeWorld) {
        val s = w.own[3]; val cell = CELL; val cols = (w.w / cell).toInt() + 2; val rows = min(ShapeWorld.ROWS, ((w.h - FELL) / cell).toInt() + 2); val fell = FELL + 0.010f * w.level[ShapeTone.BEAT]
        // The threads that wait for the shuttle.
        var k = 0
        for (i in 0 until cols) { val x = (i + 0.5f) * cell - cell / 2; w.bend(x, -0.01f); seg[k++] = w.bx * u; seg[k++] = w.by * u; w.bend(x + if (i % 2 == 0) 0.004f else -0.004f, fell); seg[k++] = w.bx * u; seg[k++] = w.by * u; if (k >= seg.size) break }
        line.color = tint(0).dim; line.strokeWidth = u * 0.004f; c.drawLines(seg, 0, k, line)
        val need = (rows * cols + rows) * 4; for (i in 0 until tints.size * 3) { if (woven[i].size < need) woven[i] = FloatArray(need); count[i] = 0 }
        val number = s[1].toInt()
        for (r in 0 until rows) {
            val o = 2 + r * ShapeWorld.ROW; val y = fell + (r + s[0]) * cell; val beat = s[o + ShapeTone.BANDS] > 0.45f && (r + 1 >= ShapeWorld.ROWS || s[o + ShapeWorld.ROW + ShapeTone.BANDS] <= 0.45f); val row = Math.floorMod(number - r, 840)
            for (i in 0 until cols) {
                val far = abs((i + 0.5f) * cell - w.w / 2) / (w.w / 2); val b = (far * ShapeTone.BANDS).toInt().coerceIn(0, ShapeTone.BANDS - 1); val v = s[o + b]
                val over = (row + i) % 2 == 0
                if (!over && !beat && v < 0.42f) continue // the thread goes under here, unless the sound lifts it
                // A beat is one plain thread from edge to edge: brighter ones, row after row, would flicker.
                val how = if (beat) 1 else if (v > 0.62f) 2 else if (v > 0.28f) 1 else 0; val which = (if (beat) 0 else b * tints.size / ShapeTone.BANDS) * 3 + how
                val a = woven[which]; var n = count[which]
                w.bend(i * cell - cell / 2, y); a[n++] = w.bx * u; a[n++] = w.by * u; w.bend((i + 1) * cell - cell / 2, y); a[n++] = w.bx * u; a[n++] = w.by * u; count[which] = n
            }
        }
        for (i in 0 until tints.size * 3) { if (count[i] == 0) continue; val t = tints[i / 3]; this.rows.color = when (i % 3) { 0 -> t.deep; 1 -> t.solid; else -> t.light }; this.rows.strokeWidth = u * cell * when (i % 3) { 0 -> 0.55f; 1 -> 0.74f; else -> 0.88f }; c.drawLines(woven[i], 0, count[i], this.rows) }
        shuttle(c, w, fell - cell * 1.4f, if (number % 2 == 0) s[0] else 1f - s[0])
    }

    private fun shuttle(c: Canvas, w: ShapeWorld, y: Float, share: Float) {
        w.bend(share * w.w, y); val x = w.bx * u; val q = w.by * u; val long = 0.075f * u; val thick = 0.017f * u
        path.rewind(); path.moveTo(x - long, q); path.quadTo(x, q - thick * 2f, x + long, q); path.quadTo(x, q + thick * 2f, x - long, q); path.close()
        flat.color = tint(1).light; c.drawPath(path, flat); flat.color = tint(1).deep; c.drawRect(x - long * 0.35f, q - thick * 0.35f, x + long * 0.35f, q + thick * 0.35f, flat)
    }

    private fun bells(c: Canvas, w: ShapeWorld) {
        val s = w.own[4]; val n = w.ribbons
        for (i in 0 until n) {
            val a = s[1 + 2 * i]; val fast = s[2 + 2 * i]; val band = w.level[w.bandOf(i)]; val long = w.ribbonLong(i); val x0 = w.ribbonAt(i); val t = tint(i)
            path.rewind(); back.rewind(); var lx = 0f; var ly = 0f; var rx = 0f; var ry = 0f; var ex = 0f; var ey = 0f
            for (k in 0..PLEATS) {
                val z = k / PLEATS.toFloat(); val x = x0 + sin(a) * long * z.pow(1.5f) + sin(z * 8f - w.time * 3f + i * 1.3f) * (0.006f + 0.040f * band) * z; val y = -0.02f + (long + 0.02f) * z * cos(a * z)
                val face = cos(z * 5.5f + w.time * 0.9f + i * 2f + band * 1.5f); val half = 0.026f * (0.25f + 0.75f * abs(face))
                w.bend(x - half, y); val ax = w.bx * u; val ay = w.by * u; w.bend(x + half, y); val bx = w.bx * u; val by = w.by * u
                if (k > 0) { val p = if (face >= 0f) path else back; p.moveTo(lx, ly); p.lineTo(rx, ry); p.lineTo(bx, by); p.lineTo(ax, ay); p.close() }
                lx = ax; ly = ay; rx = bx; ry = by; ex = (ax + bx) / 2; ey = (ay + by) / 2
            }
            flat.color = t.deep; c.drawPath(back, flat); line.color = t.deep; line.strokeWidth = u * 0.0015f; c.drawPath(back, line)
            flat.color = t.solid; c.drawPath(path, flat); line.color = t.solid; c.drawPath(path, line)
            val size = (0.045f + 0.016f * band) * u; val o = tint(i + 1)
            c.save(); c.translate(ex, ey); c.rotate(-a * 75f); c.scale(size, size)
            flat.color = o.dim; c.drawCircle((-fast * 0.16f).coerceIn(-0.45f, 0.45f), 1.36f, 0.24f, flat)
            flat.color = o.solid; c.drawPath(bell, flat); line.color = o.light; line.strokeWidth = 0.10f; c.drawLine(-0.70f, 1.02f, 0.70f, 1.02f, line); line.strokeWidth = 0.07f; c.drawLine(-0.33f, 0.45f, -0.45f, 0.82f, line)
            val rings = ((abs(fast) - 0.7f) / 1.6f).coerceIn(0f, 1f)
            if (rings > 0.02f) { line.color = o.light; line.alpha = (190 * rings).toInt(); line.strokeWidth = 0.06f; for (q in 1..2) { val r = 1.05f + 0.34f * q; c.drawArc(-r, 0.7f - r, r, 0.7f + r, -28f, 56f, false, line); c.drawArc(-r, 0.7f - r, r, 0.7f + r, 152f, 56f, false, line) } }
            c.restore()
        }
        // Small jingles between them, for what is high.
        for (i in 0 until n - 1) {
            val x = (w.ribbonAt(i) + w.ribbonAt(i + 1)) / 2; val y = w.h * (0.10f + 0.10f * abs(sin(i * 1.7f))); val v = w.level[11 + i % 5]; val q = sin(w.time * 17f + i * 2f) * 0.020f * v
            w.bend(x, 0f); val ax = w.bx * u; val ay = w.by * u; w.bend(x + q, y); val px = w.bx * u; val py = w.by * u
            line.color = tint(i + 2).dim; line.strokeWidth = u * 0.003f; c.drawLine(ax, ay, px, py, line); flat.color = tint(i + 2).light; c.drawCircle(px, py, u * (0.008f + 0.012f * v), flat)
        }
        line.color = tint(0).light; line.strokeWidth = u * 0.012f; c.drawLine(0f, 0f, w.w * u, 0f, line)
    }

    private fun knot(c: Canvas, w: ShapeWorld) {
        val s = w.own[5]; val n = 396; val bass = w.level[ShapeTone.BASS]; val size = (0.235f + 0.055f * bass + 0.010f * w.level[ShapeTone.BEAT]); val tall = if (w.h > w.w * 1.3f) 1.25f else 1f; val broad = if (w.w > w.h * 1.3f) 1.25f else 1f
        for (i in 0 until n) {
            val a = i * 2 * PI.toFloat() / (n - 1); val b = i * ShapeTone.BANDS / n; val v = w.level[b]
            val r = size * (1.12f + 0.52f * cos(5f * a)) + 0.040f * v * sin(a * 40f + s[1] * 6f)
            put(w, i, w.w / 2 + cos(3f * a + s[0] * 0.6f) * r * broad, w.h / 2 + sin(3f * a + s[0] * 0.6f) * r * tall)
        }
        // What lies below first, then what lies over it, with a dark rim where they cross.
        for (over in 0..1) for (part in 0 until PARTS) {
            val from = part * (n - 1) / PARTS; val to = (part + 1) * (n - 1) / PARTS
            if ((sin(5f * (from + to) / 2f * 2 * PI.toFloat() / (n - 1)) > 0f) != (over == 1)) continue
            path.rewind(); path.moveTo(at[2 * from], at[2 * from + 1]); for (i in from + 1..to) path.lineTo(at[2 * i], at[2 * i + 1])
            val b = part * ShapeTone.BANDS / PARTS; val v = w.level[b]; val t = tint(part * tints.size / PARTS); val thick = (0.014f + 0.016f * v) * u
            if (over == 1) { line.color = ground; line.strokeWidth = thick * 1.7f; line.strokeCap = Paint.Cap.BUTT; c.drawPath(path, line); line.strokeCap = Paint.Cap.ROUND }
            line.color = if (over == 1) t.solid else t.dim; line.strokeWidth = thick; c.drawPath(path, line)
            var k = 0; var i = from; while (i + 1 <= to) { seg[k++] = at[2 * i]; seg[k++] = at[2 * i + 1]; seg[k++] = at[2 * i + 2]; seg[k++] = at[2 * i + 3]; i += 2 }
            line.color = if (over == 1) t.light else t.solid; line.strokeWidth = thick * 0.4f; c.drawLines(seg, 0, k, line)
        }
        val high = w.level[ShapeTone.TREBLE]; var k = 0
        for (i in 0 until 60) { val a = i * 2 * PI.toFloat() / 60 - w.time * 0.07f; val r = 0.47f; val q = 0.004f + 0.030f * high * w.level[10 + i % 6]; val x = w.w / 2 + cos(a) * r * broad; val y = w.h / 2 + sin(a) * r * tall; w.bend(x, y); seg[k++] = w.bx * u; seg[k++] = w.by * u; w.bend(x + cos(a) * q, y + sin(a) * q); seg[k++] = w.bx * u; seg[k++] = w.by * u }
        line.color = tint(1).dim; line.strokeWidth = u * 0.006f; c.drawLines(seg, 0, k, line)
    }

    companion object { /** So many dyes at once. */ const val MANY = 5; private const val PLEATS = 16; private const val PARTS = 44; private const val CELL = 0.034f; private const val FELL = 0.16f }
}
