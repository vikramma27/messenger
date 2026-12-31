package app.relay.worlds

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/** What the sound becomes. */
internal enum class ShapeLook(val title: String, val told: String) {
    RINGS("Rings", "Rings of thread around a knot. Low sounds swell the knot, voices bend the rings, high ones stitch the rim."),
    HILLS("Hills", "A flight over pleated hills. Every ridge is a moment that you have just heard."),
    SPARKS("Sparks", "A ball of yarn that throws off lint, a handful at every beat."),
    CLOTH("Cloth", "The sound weaves: each row is a moment, and stays in the cloth."),
    BELLS("Bells", "Ribbons that swing, each with a voice of its own, and bells that ring with the beat."),
    KNOT("Knot", "One long thread that ties itself, and trembles with every sound."),
}

/**
 * One moment as it went into the picture: what was heard, which look, and where the finger was. These moments, given to a [ShapeWorld] one after the
 * other, make the same picture every time, on the screen and in the film.
 */
internal object ShapeInput {
    private const val LOOK = ShapeTone.SIZE; private const val DOWN = LOOK + 1; private const val X = DOWN + 1; private const val Y = X + 2
    const val SIZE = Y + 2
    /** [x] and [y] from 0 to 1. */
    fun write(b: ByteArray, look: Int, down: Boolean, x: Float, y: Float) { b[LOOK] = look.toByte(); b[DOWN] = if (down) 1 else 0; two(b, X, x); two(b, Y, y) }
    fun look(b: ByteArray, o: Int) = b[o + LOOK].toInt().coerceIn(0, ShapeLook.entries.size - 1)
    fun down(b: ByteArray, o: Int) = b[o + DOWN].toInt() == 1
    fun x(b: ByteArray, o: Int) = read(b, o + X)
    fun y(b: ByteArray, o: Int) = read(b, o + Y)
    private fun two(b: ByteArray, at: Int, v: Float) { val n = (v.coerceIn(0f, 1f) * 65_535f).toInt(); b[at] = (n shr 8).toByte(); b[at + 1] = n.toByte() }
    private fun read(b: ByteArray, at: Int) = ((b[at].toInt() and 255 shl 8) or (b[at + 1].toInt() and 255)) / 65_535f
}

/**
 * Everything that moves in the picture. Its shorter side is 1 long, so that a small film shows what a large screen has shown. It goes on in steps of a
 * sixtieth of a second and draws its chance from itself: the same steps give the same world.
 *
 * Nothing in it can flicker: brightness follows the sound only as fast as [RISE] and [FALL] allow, and a beat moves things instead of lighting them.
 */
internal class ShapeWorld(val w: Float, val h: Float, val calm: Boolean) {
    /** As in [ShapeTone], but softened; at BEAT stands how much of the last beat is left. */
    val level = FloatArray(ShapeTone.SIZE)
    var time = 0f; private set
    var look = 0; private set
    /** The look before, while the new one is drawn over it; [turn] goes from 0 to 1 then. */
    var before = 0; private set
    var turn = 1f; private set
    // ---- the finger
    var fx = w / 2; private set
    var fy = h / 2; private set
    var force = 0f; private set
    private var vx = 0f; private var vy = 0f; private var spin = 0f; private var held = false
    private var chance = 7
    private var begun = false
    /** What each look keeps for itself. */
    val own = arrayOf(FloatArray(WAVES + 6), FloatArray(2 + RIDGES * ShapeTone.BANDS), FloatArray(1 + LINT * 6), FloatArray(2 + ROWS * ROW), FloatArray(1 + 2 * RIBBONS), FloatArray(2))
    init { for (i in 0 until WAVES) own[0][i] = -1f }

    /** How many ribbons hang here. */
    val ribbons = (w / 0.17f).toInt().coerceIn(5, RIBBONS)

    fun copy(): ShapeWorld = ShapeWorld(w, h, calm).also { c ->
        level.copyInto(c.level); c.time = time; c.look = look; c.before = before; c.turn = turn; c.fx = fx; c.fy = fy; c.force = force
        c.vx = vx; c.vy = vy; c.spin = spin; c.held = held; c.chance = chance; c.begun = begun
        for (i in own.indices) own[i].copyInto(c.own[i])
    }

    private fun random(): Float { chance = chance * 1_103_515_245 + 12_345; return (chance ushr 8 and 0xFFFF) / 65_536f }

    /** One step, with the moment that stands in [b] from [o] on. */
    fun step(b: ByteArray, o: Int = 0) {
        val to = ShapeInput.look(b, o)
        if (!begun) { look = to; before = to; begun = true } else if (to != look) { before = look; look = to; turn = 0f }
        if (turn < 1f) turn = (turn + DT / if (calm) 1.2f else 0.7f).coerceAtMost(1f)
        val rise = (if (calm) 1.0f else RISE) * DT; val fall = (if (calm) 0.7f else FALL) * DT
        for (i in 0 until ShapeTone.BEAT) { val v = ShapeTone.of(b, o + i); level[i] += (v - level[i]).coerceIn(-fall, rise) }
        val beat = ShapeTone.of(b, o + ShapeTone.BEAT) * if (calm) 0.3f else 1f
        level[ShapeTone.BEAT] = maxOf(level[ShapeTone.BEAT] * (1f - 4.5f * DT), beat)
        time += DT * if (calm) 0.4f else 1f
        finger(ShapeInput.down(b, o), ShapeInput.x(b, o) * w, ShapeInput.y(b, o) * h)
        one(look, beat); if (turn < 1f && before != look) one(before, beat)
    }

    private fun one(which: Int, beat: Float) { val s = own[which]; when (which) { 0 -> rings(s, beat); 1 -> hills(s); 2 -> sparks(s, beat); 3 -> cloth(s); 4 -> bells(s, beat); else -> knot(s) } }

    private fun finger(down: Boolean, x: Float, y: Float) {
        if (down) {
            if (!held && force < 0.05f) { vx = 0f; vy = 0f } else { vx += ((x - fx) / DT - vx) * 0.2f; vy += ((y - fy) / DT - vy) * 0.2f }
            if (!held && force >= 0.05f) { vx = 0f; vy = 0f } // another touch before the last one has faded
            fx = x; fy = y
        } else { val k = 1f - 3f * DT; vx *= k; vy *= k }
        vx = vx.coerceIn(-4f, 4f); vy = vy.coerceIn(-4f, 4f); held = down
        force += ((if (down) 1f else 0f) - force) * DT * if (down) 12f else 2.2f
        spin += (((fx - w / 2) * vy - (fy - h / 2) * vx).times(2.5f).coerceIn(-1.4f, 1.4f) - spin) * DT * 4f
    }

    var bx = 0f; private set
    var by = 0f; private set
    /** Where the point goes when the finger bends the picture: into [bx] and [by]. */
    fun bend(x: Float, y: Float) {
        val dx = x - fx; val dy = y - fy; val far = (dx * dx + dy * dy) / REACH
        if (force < 0.003f || far > 7f) { bx = x; by = y; return }
        val g = force * exp(-far)
        bx = x + g * (dx * 0.75f - dy * spin + vx * 0.10f); by = y + g * (dy * 0.75f + dx * spin + vy * 0.10f)
    }

    // ---- what each look does in a step

    private fun rings(s: FloatArray, beat: Float) {
        for (i in 0 until WAVES) if (s[i] >= 0f) { s[i] += DT / if (calm) 3f else 1.5f; if (s[i] > 1f) s[i] = -1f }
        if (beat > 0f) { var free = 0; for (i in 0 until WAVES) if (s[i] < 0f) free = i; s[free] = 0f }
        for (i in 0 until 6) s[WAVES + i] += DT * (if (i % 2 == 0) 1f else -1f) * (0.25f + 1.1f * level[2 + i * 2]) * if (calm) 0.35f else 1f
    }

    private fun hills(s: FloatArray) {
        s[0] += DT * if (calm) 1.6f else 5f + 6f * level[ShapeTone.MIDDLE]
        while (s[0] >= 1f) {
            s[0] -= 1f; s[1] = (s[1] + 1f) % 840f
            System.arraycopy(s, 2, s, 2 + ShapeTone.BANDS, (RIDGES - 1) * ShapeTone.BANDS); System.arraycopy(level, 0, s, 2, ShapeTone.BANDS)
        }
    }

    private fun sparks(s: FloatArray, beat: Float) {
        s[0] += level[ShapeTone.TREBLE] * (if (calm) 0.5f else 2.2f) + level[ShapeTone.LOUD] * 0.25f + if (beat > 0f) (if (calm) 8f else 34f) * beat else 0f
        val swirl = (level[ShapeTone.MIDDLE] * 2.6f + 0.2f) * if (calm) 0.3f else 1f; val ball = 0.09f + 0.06f * level[ShapeTone.BASS]
        for (i in 0 until LINT) {
            val p = 1 + i * 6
            if (s[p + 4] <= 0f) {
                if (s[0] < 1f) continue
                s[0] -= 1f
                val a = random() * 2 * PI.toFloat(); val fast = (0.12f + 0.75f * level[ShapeTone.BASS] * random() + 0.15f * random()) * if (calm) 0.4f else 1f
                s[p] = w / 2 + cos(a) * ball; s[p + 1] = h / 2 + sin(a) * ball; s[p + 2] = cos(a) * fast; s[p + 3] = sin(a) * fast; s[p + 4] = 1f; s[p + 5] = random()
            }
            val dx = s[p] - w / 2; val dy = s[p + 1] - h / 2; val r = sqrt(dx * dx + dy * dy) + 0.05f
            s[p + 2] += (-dy / r * swirl * 0.5f - s[p + 2] * 0.55f) * DT; s[p + 3] += (dx / r * swirl * 0.5f - s[p + 3] * 0.55f) * DT
            val gx = s[p] - fx; val gy = s[p + 1] - fy; val g = if (force < 0.01f) 0f else force * exp(-(gx * gx + gy * gy) / REACH)
            s[p + 2] += (g * (gx * 6f + vx * 2.5f - gy * spin * 4f)) * DT; s[p + 3] += (g * (gy * 6f + vy * 2.5f + gx * spin * 4f)) * DT
            s[p] += s[p + 2] * DT; s[p + 1] += s[p + 3] * DT; s[p + 4] -= DT / (1.6f + 1.8f * s[p + 5])
        }
        if (s[0] > 60f) s[0] = 60f
    }

    private fun cloth(s: FloatArray) {
        s[0] += DT * if (calm) 3f else 8f
        while (s[0] >= 1f) {
            s[0] -= 1f; s[1] = (s[1] + 1f) % 840f
            System.arraycopy(s, 2, s, 2 + ROW, (ROWS - 1) * ROW); System.arraycopy(level, 0, s, 2, ShapeTone.BANDS); s[2 + ShapeTone.BANDS] = level[ShapeTone.BEAT]
        }
    }

    private fun bells(s: FloatArray, beat: Float) {
        for (i in 0 until ribbons) {
            val a = 1 + 2 * i; val band = level[bandOf(i)]
            var push = -30f * s[a] - 1.8f * s[a + 1] + band * sin(time * 4.2f + i * 1.7f) * 3.4f * if (calm) 0.4f else 1f
            val near = force * exp(-sq(ribbonAt(i) - fx) / REACH); push += near * vx * 7f
            s[a + 1] += push * DT + if (beat > 0f) (if ((i + s[0].toInt()) % 2 == 0) 1f else -1f) * beat * (0.5f + 0.7f * band) else 0f
            s[a] = (s[a] + s[a + 1] * DT).coerceIn(-0.8f, 0.8f)
        }
        if (beat > 0f) s[0] = (s[0] + 1f) % 2f
    }

    private fun knot(s: FloatArray) { val k = if (calm) 0.3f else 1f; s[0] += DT * (0.25f + 0.9f * level[ShapeTone.MIDDLE]) * k; s[1] += DT * (1f + 5f * level[ShapeTone.TREBLE]) * k }

    fun ribbonAt(i: Int) = w * (i + 0.5f) / ribbons
    fun ribbonLong(i: Int) = h * (0.40f + 0.26f * abs(sin(i * 2.1f + 0.6f)))
    fun bandOf(i: Int) = i * (ShapeTone.BANDS - 2) / (ribbons - 1)
    private fun sq(x: Float) = x * x

    companion object {
        const val DT = 1f / ShapeTone.STEPS
        /** The most a brightness may grow and sink in a second; the whole way is 1. */
        const val RISE = 6f; const val FALL = 1.7f
        const val WAVES = 4; const val RIDGES = 26; const val LINT = 260; const val ROWS = 92; const val ROW = ShapeTone.BANDS + 1; const val RIBBONS = 11
        private const val REACH = 0.055f
    }
}

/** A stretch of the picture that becomes a film: how the world stood when it began, and every moment since. */
internal class ShapeTake(world: ShapeWorld, val dyes: IntArray) {
    private val start = world.copy()
    private var data = ByteArray(ShapeInput.SIZE * ShapeTone.STEPS * 4)
    var steps = 0; private set
    val full get() = steps >= MOST
    val millis get() = ShapeTone.millisOf(steps.toLong())
    fun add(b: ByteArray) {
        if (full) return
        if ((steps + 1) * ShapeInput.SIZE > data.size) data = data.copyOf(data.size * 2)
        System.arraycopy(b, 0, data, steps * ShapeInput.SIZE, ShapeInput.SIZE); steps++
    }
    /** The world as it was at the beginning, once more. */
    fun again() = start.copy()
    fun step(w: ShapeWorld, i: Int) = w.step(data, i * ShapeInput.SIZE)

    companion object { const val LONGEST = 30; const val MOST = LONGEST * ShapeTone.STEPS }
}

/** A piece of music that nobody has to play, for the small picture on the first page: sixty times a second a moment of it. */
internal fun pretended(step: Int, out: ByteArray) {
    val t = step / ShapeTone.STEPS.toFloat(); val beat = step % 36; val bar = step / 36 % 8
    fun put(i: Int, v: Float) { out[i] = (v.coerceIn(0f, 1f) * 255).toInt().toByte() }
    val thump = exp(-beat / 9f)
    for (b in 0 until ShapeTone.BANDS) {
        val low = if (b < 5) thump * (1f - b * 0.12f) else 0f; val tune = exp(-sq2(b - 6.5f - 2.5f * sin(bar * 1.9f)) / 2.2f) * (0.55f + 0.35f * sin(t * 2.1f)); val high = if (b > 11) (0.28f + 0.4f * abs(sin(t * 3.3f + b))) else 0f
        put(b, maxOf(low, tune, high))
    }
    put(ShapeTone.BASS, thump); put(ShapeTone.MIDDLE, 0.5f + 0.35f * sin(t * 2.1f)); put(ShapeTone.TREBLE, 0.3f + 0.3f * abs(sin(t * 3.3f))); put(ShapeTone.LOUD, 0.55f + 0.35f * thump); put(ShapeTone.BEAT, if (beat == 0) 0.9f else 0f)
}
private fun sq2(x: Float) = x * x
