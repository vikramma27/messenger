package app.relay.core

import java.nio.ByteBuffer
import java.util.Base64
import java.util.zip.CRC32
import kotlin.math.abs
import kotlin.math.sqrt
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

/** A sky as a short text: `G1.` and all its numbers, and at the end a sum over them. What does not fit in every point is no sky. */
object SkyText {
    const val VERSION = 1
    private const val HEAD = "G$VERSION."; private const val BODY = 23; private const val GRAIN = 9

    fun write(s: Sky): String {
        // Dust is written coarsely: it pulls at nothing, and so a full sky still fits into one message.
        val far = Short.MAX_VALUE / 2.0; val grains = (0 until s.dust).filter { abs(s.dx[it]) < far && abs(s.dy[it]) < far && abs(s.du[it]) < far / 4 && abs(s.dv[it]) < far / 4 }
        val b = ByteBuffer.allocate(2 + s.n * BODY + grains.size * GRAIN); b.put(s.n.toByte()); b.put(grains.size.toByte())
        for (i in 0 until s.n) { b.put(s.kind[i].toByte()); b.put(s.dye[i].toByte()); b.put(s.fresh[i].toByte()); for (v in doubleArrayOf(s.mass[i].coerceAtMost(Sky.HEAVIEST), s.x[i], s.y[i], s.vx[i].coerceIn(-Sky.FASTEST, Sky.FASTEST), s.vy[i].coerceIn(-Sky.FASTEST, Sky.FASTEST))) b.putFloat(v.toFloat()) }
        for (g in grains) { b.put(s.dustDye[g].toByte()); b.putShort(Math.round(s.dx[g] * 2).toInt().toShort()); b.putShort(Math.round(s.dy[g] * 2).toInt().toShort()); b.putShort(Math.round(s.du[g] * 8).toInt().toShort()); b.putShort(Math.round(s.dv[g] * 8).toInt().toShort()) }
        return HEAD + Base64.getUrlEncoder().withoutPadding().encodeToString(b.array()) + "." + sum(b.array())
    }
    private fun sum(a: ByteArray) = "%08x".format(java.util.Locale.ROOT, CRC32().apply { update(a) }.value)

    /** Null: it is damaged, or made by somebody who wanted to do harm. */
    fun read(text: String): Sky? {
        if (!text.startsWith(HEAD) || text.length > WorldCard.SEED) return null
        val parts = text.split('.'); if (parts.size != 3) return null
        val a = try { Base64.getUrlDecoder().decode(parts[1]) } catch (_: IllegalArgumentException) { return null }
        if (a.size < 2 || sum(a) != parts[2]) return null
        val b = ByteBuffer.wrap(a); val n = b.get().toInt() and 255; val d = b.get().toInt() and 255
        if (n > Sky.MOST || d > Sky.DUST || a.size != 2 + n * BODY + d * GRAIN) return null
        val s = Sky()
        repeat(n) {
            val k = b.get().toInt(); val dye = b.get().toInt(); val fresh = b.get().toInt(); val m = b.float.toDouble(); val x = b.float.toDouble(); val y = b.float.toDouble(); val u = b.float.toDouble(); val v = b.float.toDouble()
            if (dye !in 0 until Sky.DYES || fresh !in 0..96 || m < 1 || s.add(k, m, x, y, u, v, dye, fresh) == 0) return null // a value that is no number fails every one of these
        }
        repeat(d) { val dye = b.get().toInt(); if (dye !in 0 until Sky.DYES || !s.grain(b.short / 2.0, b.short / 2.0, b.short / 8.0, b.short / 8.0, dye)) return null }
        return s
    }
    /** Written by an app that is newer than this one. */
    fun newer(text: String) = Regex("G(\\d{1,4})\\..*").matchEntire(text)?.let { it.groupValues[1].toInt() > VERSION } ?: false
}

/** A sky to begin with. */
class ReadySky(val id: String, val title: String, val about: String, /** So far from the middle one should see. */ val wide: Double, private val make: (Sky) -> Unit) { fun begin() = Sky().also(make) }

object ReadySkies {
    /** Puts a body on a round path about the body [about], [far] from it, at [degrees]; [way] -1: the other way round. */
    fun circle(s: Sky, about: Int, kind: Int, mass: Double, far: Double, degrees: Double, dye: Int, way: Int = 1): Int {
        val c = s.at(about); if (c < 0) return 0
        val w = degrees * Math.PI / 180; val a = StrictMath.cos(w); val b = StrictMath.sin(w); val v = around(s.mass[c] + mass, far) * way
        return s.add(kind, mass, s.x[c] + a * far, s.y[c] + b * far, s.vx[c] - b * v, s.vy[c] + a * v, dye)
    }
    /** How fast something goes round [mass] at the distance [far]. */
    fun around(mass: Double, far: Double): Double { val q = far * far + Sky.SOFT; return sqrt(mass * far * far / (q * sqrt(q))) }
    internal fun star(s: Sky, mass: Double = 4e6, x: Double = 0.0, y: Double = 0.0, u: Double = 0.0, v: Double = 0.0, dye: Int = 1) = s.add(SkyKind.STAR, mass, x, y, u, v, dye)
    internal fun pair(s: Sky) { val v = sqrt(4e6 / 130) / 2; star(s, 2e6, -65.0, 0.0, 0.0, -v, 1); star(s, 2e6, 65.0, 0.0, 0.0, v, 0) }
    private fun disc(s: Sky, about: Int, from: Double, rings: Int, step: Double, count: Int, way: Int, dye: Int, other: Int) {
        val c = s.at(about)
        for (k in 0 until count) {
            val far = from + (k % rings) * step; val w = k * 137.50776405 * Math.PI / 180; val a = StrictMath.cos(w); val b = StrictMath.sin(w); val v = around(s.mass[c], far) * way
            s.grain(s.x[c] + a * far, s.y[c] + b * far, s.vx[c] - b * v, s.vy[c] + a * v, if (k % 3 == 0) other else dye)
        }
    }

    val ALL = listOf(
        ReadySky("solar", "Our sun and its planets", "All eight, in their order. Sizes and distances are drawn much closer together than they are.", 600.0) { s ->
            val sun = star(s)
            fun planet(mass: Double, far: Double, at: Double, dye: Int) = circle(s, sun, SkyKind.PLANET, mass, far, at, dye)
            planet(120.0, 62.0, 20.0, 7); planet(500.0, 92.0, 140.0, 1); planet(600.0, 126.0, 250.0, 4); planet(200.0, 164.0, 80.0, 0); planet(6000.0, 250.0, 200.0, 1)
            val rings = planet(2000.0, 355.0, 320.0, 6); planet(500.0, 460.0, 100.0, 3); planet(550.0, 565.0, 230.0, 5)
            disc(s, rings, 7.0, 3, 1.4, 45, 1, 1, 6)
        },
        ReadySky("two", "Two suns", "They circle each other, and two planets go around both.", 520.0) { s ->
            pair(s)
            fun planet(far: Double, at: Double, mass: Double, dye: Int) { val w = at * Math.PI / 180; val a = StrictMath.cos(w); val b = StrictMath.sin(w); val v = sqrt(4e6 / far); s.add(SkyKind.PLANET, mass, a * far, b * far, -b * v, a * v, dye) }
            planet(330.0, 40.0, 3000.0, 4); planet(480.0, 200.0, 6000.0, 3)
        },
        ReadySky("eight", "Figure of eight", "Three equal stars chase each other along one thread, and never meet.", 330.0) { s ->
            val l = 230.0; val m = 1.2e6; val v = sqrt(m / l); val x = 0.97000436 * l; val y = 0.24308753 * l; val a = 0.93240737 * v; val b = 0.86473146 * v
            star(s, m, x, -y, a / 2, b / 2, 1); star(s, m, -x, y, a / 2, b / 2, 4); star(s, m, 0.0, 0.0, -a, -b, 7)
        },
        ReadySky("ring", "Ring of moons", "Thirty-four moons in two rings that turn against each other.", 330.0) { s ->
            val p = s.add(SkyKind.PLANET, 7e5, 0.0, 0.0, 0.0, 0.0, 5)
            for (i in 0 until 22) circle(s, p, SkyKind.MOON, 50.0, 170.0, i * 360.0 / 22, if (i % 2 == 1) 2 else 3)
            for (i in 0 until 12) circle(s, p, SkyKind.MOON, 50.0, 260.0, i * 30.0, 6, -1)
        },
        ReadySky("galaxy", "Galaxy swirl", "Two black holes, each with its own dust, pull threads out of one another.", 620.0) { s ->
            val m = 9e6; val d = 560.0; val b = 260.0; val v = sqrt(4 * m / sqrt(d * d + b * b)) * 0.42
            val p = s.add(SkyKind.HOLE, m, -d / 2, -b / 2, v * 0.86, 0.0, 5); val q = s.add(SkyKind.HOLE, m, d / 2, b / 2, -v * 0.86, 0.0, 1)
            disc(s, p, 52.0, 15, 11.0, 120, -1, 4, 5); disc(s, q, 52.0, 15, 11.0, 120, -1, 7, 1)
        },
        ReadySky("empty", "An empty sky", "Only night. Everything in it will be yours.", 420.0) { },
    )
    fun of(id: String) = ALL.find { it.id == id }
}

/** One of a person's own skies. */
@Serializable data class SkyKept(val id: String, val name: String, val seed: String, val at: Long)

/** What this phone keeps of the skies, in [Kv]: a person's own ones, where they left off, and the stars of the tasks. */
class Skies(private val e: Engine) {
    fun mine(): Flow<List<SkyKept>> = e.dao.kvStartingFlow(OWN).map { all -> all.mapNotNull { k -> read(k.v) }.sortedByDescending { it.at } }.distinctUntilChanged()
    private fun read(v: ByteArray) = runCatching { json.decodeFromString(SkyKept.serializer(), v.decodeToString()) }.getOrNull()?.takeIf { SkyText.read(it.seed) != null }

    /** Keeps a sky under a name; the same name again takes the place of the old one. */
    suspend fun keep(name: String, seed: String) = e.tx {
        val clean = name.trim().take(NAME); require(clean.isNotEmpty()) { "name" }; require(SkyText.read(seed) != null) { "sky" }
        val all = kvStarting(OWN).mapNotNull { read(it.v) }; val old = all.find { it.name.equals(clean, true) }
        check(old != null || all.size < MANY) { "skies_many" }
        val s = SkyKept(old?.id ?: newId(), clean, seed, e.now()); put(Kv(OWN + s.id, json.encodeToString(SkyKept.serializer(), s).encodeToByteArray()))
    }
    suspend fun drop(id: String) = e.tx { dropKv(OWN + id) }

    suspend fun leave(seed: String) = e.tx { put(Kv(LAST, seed.encodeToByteArray())) }
    suspend fun last(): String? = e.tx { kv(LAST) }?.decodeToString()?.takeIf { SkyText.read(it) != null }

    private fun stars(v: ByteArray?): Map<String, Int> = v?.let { runCatching { json.decodeFromString(STARS_FORM, it.decodeToString()) }.getOrNull() }.orEmpty().filter { (k, n) -> n in 1..7 && SkyTasks.of(k) != null }
    /** For each task which of its three stars were earned, a bit for each. A star once earned stays. */
    fun stars(): Flow<Map<String, Int>> = e.dao.kvFlow(STARS).map { stars(it) }.distinctUntilChanged()
    suspend fun earn(task: String, bits: Int) = e.tx { val was = stars(kv(STARS)); if (SkyTasks.of(task) != null && bits in 1..7) put(Kv(STARS, json.encodeToString(STARS_FORM, was + (task to (bits or (was[task] ?: 0)))).encodeToByteArray())) }

    companion object {
        const val KEY = "sky/"; private const val OWN = "sky/own/"; private const val LAST = "sky/last"; private const val STARS = "sky/stars"
        const val NAME = 40; const val MANY = 60
        private val STARS_FORM = MapSerializer(String.serializer(), Int.serializer())
    }
}
