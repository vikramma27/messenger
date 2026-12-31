package app.relay.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.os.Build
import android.util.LruCache
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withSave
import app.relay.core.Webp
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlin.math.PI
import kotlin.math.cos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

// The stickers of our own: a button, a ball of yarn, a needle and their friends, drawn as lines by scripts/stickers and kept as lines, so they are sharp at
// any size and all of them together weigh less than one photo. Here they are read, painted, and turned into an ordinary picture file when one is sent.

/** One of our own. [means] is said by a screen reader and travels with it; [text]: the words that stand on it. */
class Own(val id: String, val pack: String, val means: String, val text: String, val faces: List<String>, val find: List<String>, val millis: Int)

/** Something that takes other values in time: [at] from 0 to 1, and the way to each value as scripts/stickers/draw.py has it. */
private class Track(private val at: FloatArray, private val v: FloatArray, private val way: CharArray) {
    fun of(t: Float): Float {
        if (at.size == 1 || t <= at[0]) return v[0]
        for (i in 1 until at.size) if (t < at[i]) {
            val u = (t - at[i - 1]) / (at[i] - at[i - 1])
            return v[i - 1] + (v[i] - v[i - 1]) * when (way[i]) {
                '~' -> ((1 - cos(PI * u)) / 2).toFloat(); '|' -> 0f; '<' -> u * u; '>' -> 1 - (1 - u) * (1 - u)
                '^' -> { val q = u - 1; 1 + 2.70158f * q * q * q + 1.70158f * q * q }
                else -> u
            }
        }
        return v.last()
    }
    companion object {
        fun read(s: String, k: Float = 1f): Track {
            if (':' !in s) return Track(floatArrayOf(0f), floatArrayOf(s.toFloat() * k), charArrayOf('-'))
            val p = s.split(','); val at = FloatArray(p.size); val v = FloatArray(p.size); val way = CharArray(p.size)
            p.forEachIndexed { i, x -> val c = x.indexOf(':'); val w = x.last(); val named = !w.isDigit() && w != '.'; at[i] = x.substring(0, c).toFloat(); v[i] = x.substring(c + 1, if (named) x.length - 1 else x.length).toFloat() * k; way[i] = if (named) w else '~' }
            return Track(at, v, way)
        }
    }
}

/** The points of a path: letters m l c z, and numbers. */
private class Line(private val op: String, private val n: FloatArray) {
    fun path(to: Path, other: Line? = null, f: Float = 0f) {
        to.rewind(); var i = 0
        fun v(): Float { val a = n[i]; val b = if (other == null) a else a + (other.n[i] - a) * f; i++; return b }
        for (o in op) when (o) { 'm' -> to.moveTo(v(), v()); 'l' -> to.lineTo(v(), v()); 'c' -> to.cubicTo(v(), v(), v(), v(), v(), v()); else -> to.close() }
    }
    companion object {
        /** Each point is counted from the one before it, in halves. */
        fun read(s: String): Line {
            val op = StringBuilder(); val n = ArrayList<Float>(s.length / 3); var x = 0; var y = 0; var i = 0
            fun number(): Int { while (s[i] == ' ') i++; val minus = s[i] == '-'; if (minus) i++; var v = 0; while (i < s.length && s[i] in '0'..'9') v = v * 10 + (s[i++] - '0'); return if (minus) -v else v }
            while (i < s.length) {
                val o = s[i++]; op.append(o); val pairs = when (o) { 'm', 'l' -> 1; 'c' -> 3; else -> 0 }
                var lx = x; var ly = y
                repeat(pairs) { lx = x + number(); ly = y + number(); n += lx / 2f; n += ly / 2f }
                x = lx; y = ly
            }
            return Line(op.toString(), n.toFloatArray())
        }
    }
}

private sealed interface Node
private class Leaf(val fill: Int?, val line: Int?, val w: Float, val rim: Boolean, val under: Boolean, odd: Boolean, val dash: DashPathEffect?, val shapes: List<Line>, val morph: Track?) : Node {
    private val path = Path(); private var made = false
    private val rule = if (odd) Path.FillType.EVEN_ODD else Path.FillType.WINDING // set anew each time: a path that is emptied forgets it
    fun path(t: Float): Path {
        if (morph == null || shapes.size < 2) { if (!made) { shapes[0].path(path); path.fillType = rule; made = true }; return path }
        val v = morph.of(t).coerceIn(0f, shapes.size - 1f); val i = minOf(v.toInt(), shapes.size - 2)
        shapes[i].path(path, shapes[i + 1], v - i); path.fillType = rule; return path
    }
}
private class Branch(val px: Float, val py: Float, val clip: Path?, val move: Map<Char, Track>, val kids: List<Node>) : Node

/** Something that is painted at any moment of its movement: a sticker of our own, or a moving emoji ([Moving]). */
interface Painted {
    val millis: Int
    /** Paints it as it looks at [t] (0 to 1, and 1 is 0 again) into a square of [side] dots. At 0 it is as it shall look at rest. */
    fun paint(c: Canvas, side: Float, t: Float)
    fun bitmap(side: Int, t: Float = 0f): Bitmap = createBitmap(side, side).also { paint(Canvas(it), side.toFloat(), t) }
}

/** One sticker, read and ready to be painted. Not for two threads at once: its paths and brushes are used again and again. */
class Patchwork private constructor(private val root: Branch, override val millis: Int) : Painted {
    private val brush = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }

    /** Paints it as it looks at [t] (0 to 1, and 1 is 0 again) into a square of [side] dots: first the white rim of all of it, then the sticker. */
    @Synchronized override fun paint(c: Canvas, side: Float, t: Float) = c.withSave { scale(side / SIDE, side / SIDE); node(this, root, t, true, 1f); node(this, root, t, false, 1f) }

    private fun node(c: Canvas, n: Node, t: Float, rim: Boolean, alpha: Float) {
        when (n) {
            is Leaf -> leaf(c, n, t, rim, alpha)
            is Branch -> {
                fun v(k: Char, or: Float) = n.move[k]?.of(t) ?: or
                val a = alpha * v('a', 1f); if (a <= 0.004f) return
                c.withSave {
                    translate(v('x', 0f) + n.px, v('y', 0f) + n.py); rotate(v('r', 0f)); scale(v('u', 1f), v('v', 1f)); translate(-n.px, -n.py)
                    n.clip?.let { clipPath(it) }
                    for (k in n.kids) node(c, k, t, rim, a)
                }
            }
        }
    }

    private fun leaf(c: Canvas, n: Leaf, t: Float, rim: Boolean, alpha: Float) {
        if (rim && !n.rim) return
        val p = n.path(t)
        fun Paint.of(color: Int) { this.color = color; if (alpha < 1f) this.alpha = (this.alpha * alpha).toInt().coerceIn(0, 255) }
        if (rim) {
            pen.of(WHITE); pen.strokeWidth = n.w + 2 * RIM; pen.pathEffect = null; c.drawPath(p, pen)
            if (n.fill != null) { brush.of(WHITE); c.drawPath(p, brush) }
            return
        }
        if (n.fill != null && !n.under) { brush.of(n.fill); c.drawPath(p, brush) }
        if (n.line != null && n.w > 0) { pen.of(n.line); pen.strokeWidth = n.w; pen.pathEffect = n.dash; c.drawPath(p, pen) }
        if (n.fill != null && n.under) { brush.of(n.fill); c.drawPath(p, brush) } // letters: the line lies around them, not on them
    }

    companion object {
        /** The square it is drawn in. */
        const val SIDE = 512f
        private const val RIM = 9f
        private const val WHITE = -1

        /** [lines]: from behind its "S" to the next one. */
        fun read(lines: List<String>, millis: Int): Patchwork {
            var i = 0
            fun kids(): List<Node> {
                val all = ArrayList<Node>()
                while (i < lines.size) {
                    val p = lines[i++].split('\t')
                    when (p[0]) {
                        "E" -> return all
                        "P" -> { val f = p[4]; val d = f.indexOf('d'); all += Leaf(color(p[1]), color(p[2]), p[3].toFloat() / 2, 'r' in f, 'u' in f, 'o' in f, if (d < 0) null else DashPathEffect(f.substring(d + 1).split(',').map { maxOf(0.01f, it.toFloat() / 2) }.toFloatArray(), 0f), p[5].split('|').map(Line::read), p.getOrNull(6)?.takeIf { it.isNotEmpty() }?.let { Track.read(it) }) }
                        "G" -> { val move = p.drop(4).filter { it.isNotEmpty() }.associate { it[0] to Track.read(it.substring(1), if (it[0] == 'x' || it[0] == 'y') 0.5f else 1f) }; all += Branch(p[1].toFloat() / 2, p[2].toFloat() / 2, p[3].takeIf { it.isNotEmpty() }?.let { s -> Path().also { Line.read(s).path(it) } }, move, kids()) }
                    }
                }
                return all
            }
            return Patchwork(Branch(0f, 0f, null, emptyMap(), kids()), millis)
        }
        /** RRGGBB, or RRGGBBAA. */
        private fun color(s: String): Int? = if (s == "-") null else s.toLong(16).let { v -> if (s.length == 8) ((v and 255) shl 24 or (v shr 8)).toInt() else (v or 0xFF000000).toInt() }
    }
}

/** All stickers that come with the app: read once, painted when they are seen. Everything here happens beside the screen, never on it. */
object Yarnfolk {
    /** A pack: what one wants to say with it. [find]: words that find all of it. */
    class Pack(val id: String, val name: String, val find: List<String>)
    val PACKS = listOf(
        Pack("yes", "Yes and no", listOf("answer")), Pack("laugh", "Laughing", listOf("laugh", "sirippu", "hasi", "funny", "comedy")), Pack("wow", "Wow", listOf("shock", "surprise", "adhirchi")),
        Pack("f-tamil", "People: Tamil", listOf("tamil", "people")), Pack("f-tanglish", "People: Tanglish", listOf("tanglish", "tamil", "people")), Pack("f-hindi", "People: Hindi", listOf("hindi", "people")), Pack("f-english", "People: English", listOf("english", "people")),
        Pack("where", "Where are you?", listOf("where", "enga", "kahan")), Pack("food", "Eating", listOf("food", "saapadu", "khana", "hungry")), Pack("day", "Morning and night", listOf("sleep", "thookkam", "neend")),
        Pack("kind", "Hello, thanks, sorry", listOf("greeting")), Pack("love", "Love", listOf("love", "kadhal", "anbu", "pyaar")), Pack("angry", "Anger", listOf("angry", "kovam", "kobam", "gussa")), Pack("sad", "Sad", listOf("sad", "sogam", "cry", "dukhi")),
        Pack("f-home", "People at home", listOf("home", "family", "people")), Pack("f-work", "People at work and college", listOf("work", "college", "people")),
        Pack("work", "Work and exams", listOf("work", "velai", "kaam", "office")), Pack("party", "Birthday and joy", listOf("party", "kondattam")), Pack("festival", "Festivals", listOf("festival", "vizha", "tyohar", "wishes")),
        Pack("cricket", "Cricket", listOf("cricket", "match")), Pack("travel", "On the road", listOf("travel", "payanam", "safar", "weather")),
        Pack("f-go", "Doodles on the go", listOf("doodle")), Pack("f-rest", "Doodles at rest", listOf("doodle")),
    )

    private val one = Mutex()
    @Volatile private var known: List<Own>? = null
    private var ids: Map<String, Own> = emptyMap()
    private val read = LruCache<String, Patchwork>(40)
    private val texts = LruCache<String, String>(2)

    suspend fun all(c: Context): List<Own> = known ?: withContext(Dispatchers.IO) { one.withLock {
        known ?: (open(c, "own") + open(c, "folk")).lineSequence().filter { it.startsWith("S\t") }.map { l -> val p = l.split('\t'); Own(p[1], p[2], p[3], p[4], p[5].split(' '), p[6].split(' '), p[7].toInt()) }.toList().also { l -> ids = l.associateBy { it.id }; known = l }
    } }
    suspend fun find(c: Context, id: String): Own? { all(c); return ids[id] }

    private fun open(c: Context, name: String) = c.assets.open("stickers/$name.txt").use { it.readBytes().decodeToString() }

    suspend fun drawn(c: Context, o: Own): Patchwork = read.get(o.id) ?: withContext(Dispatchers.Default) { one.withLock {
        read.get(o.id) ?: run {
            val t = texts.get(o.pack) ?: open(c, o.pack).also { texts.put(o.pack, it) }
            val head = "S\t${o.id}\n"; val from = if (t.startsWith(head)) head.length else t.indexOf("\n$head").also { if (it < 0) throw IOException("no sticker ${o.id}") } + head.length + 1
            val to = t.indexOf("\nS\t", from - 1).let { if (it < 0) t.length else it }
            Patchwork.read(t.substring(from, to).lines(), o.millis).also { read.put(o.id, it) }
        }
    } }

    // ---- as a file, for everybody

    /** As large as a sticker is sent: sharp on every phone in a chat, and light. */
    const val SENT = 400
    private const val STEP = 80
    /** So often it is played where it is seen; then it stands still, on its first picture. */
    private const val TIMES = 3
    /** Goes up when the drawings change, so that no file of before is sent. */
    private const val DRAWN = 1

    /** The sticker as an ordinary WebP that moves: an app of before shows it like any other sticker. Made once, then kept as long as Android leaves it. */
    suspend fun file(c: Context, o: Own): ByteArray = file(c, o.id) { drawn(c, o) }

    /** The same for anything that is painted; [id] is one of the app's own tables, never a name from outside. */
    suspend fun file(c: Context, id: String, drawn: suspend () -> Painted): ByteArray = withContext(Dispatchers.Default) {
        val kept = File(c.cacheDir, "stickers").let { it.mkdirs(); File(it, "$id-$DRAWN.webp") }
        runCatching { kept.readBytes().takeIf { Webp.look(it).moves } }.getOrNull() ?: moving(drawn()) { ensureActive() }.also { b ->
            val part = File(kept.path + ".part"); runCatching { part.writeBytes(b); part.renameTo(kept) }.onFailure { part.delete() } // no room: it is made again next time
        }
    }

    /** Paints every step, leaves out what looks like the one before, and keeps of the others only the part that has changed. */
    internal fun moving(d: Painted, side: Int = SENT, going: () -> Unit = {}): ByteArray {
        val n = (d.millis / STEP).coerceIn(1, 48); val each = d.millis / n
        val frames = ArrayList<Webp.Frame>(); var was: IntArray? = null; val b = createBitmap(side, side); val c = Canvas(b); val px = IntArray(side * side)
        var part: ByteArray? = null; var px0 = 0; var py0 = 0; var long = 0
        fun done() { part?.let { frames += Webp.Frame(it, px0, py0, long) } }
        for (i in 0 until n) {
            going()
            b.eraseColor(0); d.paint(c, side.toFloat(), i / n.toFloat()); b.getPixels(px, 0, side, 0, 0, side, side)
            val old = was
            if (old == null) { part = webp(b); long = each; was = px.clone(); continue }
            var l = side; var t = side; var r = -1; var low = -1
            for (y in 0 until side) for (x in 0 until side) if (px[y * side + x] != old[y * side + x]) { if (x < l) l = x; if (x > r) r = x; if (y < t) t = y; low = y }
            if (r < 0) { long += each; continue }
            done(); l = l and 1.inv(); t = t and 1.inv()
            part = webp(Bitmap.createBitmap(b, l, t, r - l + 1, low - t + 1)); px0 = l; py0 = t; long = each; px.copyInto(old)
        }
        done()
        return Webp.moving(side, side, frames, TIMES)
    }

    private fun webp(b: Bitmap): ByteArray = ByteArrayOutputStream().also { o ->
        @Suppress("DEPRECATION") val kind = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
        check(b.compress(kind, 80, o)) { "webp" }
    }.toByteArray()
}
