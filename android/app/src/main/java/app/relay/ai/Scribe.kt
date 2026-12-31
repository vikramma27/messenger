package app.relay.ai

import android.media.MediaCodec
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.sqrt

/** Tamil and English in one recording. */
const val BOTH = "both"

/** Speech into text with the small recogniser on this phone: a recording as a whole, or somebody who speaks now. A language is "ta", "en" or [BOTH]. */
interface Scribe {
    /** This kind of phone can do it, once the language is here. */
    val can: Boolean
    fun has(code: String): Boolean
    /** How many bytes are still to be fetched for it. */
    fun lacks(code: String): Long
    val coming: StateFlow<Pair<String, Float>?>
    val turn: StateFlow<Int>
    fun fetch(code: String, onFault: (Exception) -> Unit)
    /** Stops fetching. What is here already is kept, and it goes on from there another time. */
    fun halt()
    fun drop(code: String)
    /** Writes a recording down. [heard] gets the words as they grow. Empty: nobody speaks in it. */
    suspend fun write(voice: MediaDataSource, code: String, heard: suspend (String) -> Unit): String
    /** Listens to the microphone until [stops], or until nobody has said anything for a while. False: it cannot listen now. */
    suspend fun listen(code: String, stops: () -> Boolean, heard: suspend (String) -> Unit): Boolean
}

/** What [Writing] needs of the recogniser: [TinyEars] on a phone. */
internal interface Hears {
    fun open(code: String): Long
    fun feed(file: Long, x: FloatArray, n: Int)
    fun last(file: Long)
    /** Null: it needs more of the sound first. */
    fun next(file: Long): ByteArray?
    fun shut(file: Long)
    /** How likely it is Tamil and not English, 0 to 1; below 0: nobody speaks. */
    fun tamil(x: FloatArray, n: Int): Float
}

/**
 * Writes down 16,000 numbers a second, however long they go on: only the words are kept, and of the sound no more than [Pieces.MOST]. With both languages it
 * is cut in the pauses and each piece is judged. What is surely English goes to the English file. Everything else is heard as Tamil, and as the Tamil file
 * leaves English words out, there is a hole in time where they were: the English one listens into the holes. Neighbouring pieces of Tamil are heard together, as single ones are understood
 * worse. Of the ways that were measured this does best over all kinds of speech. [grows]: somebody is watching, so the words of such a stretch are shown before it is complete.
 */
internal class Writing(private val ears: Hears, private val code: String, private val grows: Boolean = false, private val heard: suspend (String) -> Unit) : AutoCloseable {
    private val text = StringBuilder(); private var file = 0L; private var now = ""; private var was = ""
    private val tamil by lazy { FloatArray(Pieces.MOST * Tongues.RATE) }; private var many = 0; private var shown = 0
    private val pieces = Pieces()
    val words get() = text.toString()

    suspend fun put(x: FloatArray, n: Int) { if (code != BOTH) hear(code, x, n) else pieces.put(x, n) { b, k -> piece(b, k) } }
    suspend fun end(): String { if (code == BOTH) { pieces.rest { b, k -> piece(b, k) }; settle() }; finish(); return if (hums(words)) "" else words }

    private suspend fun piece(x: FloatArray, n: Int) {
        val p = ears.tamil(x, n)
        // Nobody has spoken yet: nothing to write. A quiet piece belongs to the language before it.
        val c = if (p < 0) was.ifEmpty { return } else if (p < SURE) "en" else "ta"
        was = c
        if (c == "en") { settle(); hear(c, x, n); return }
        finish(); if (many + n > tamil.size) settle()
        x.copyInto(tamil, many, 0, n); many += n
        if (many >= TOGETHER) settle() else if (grows && many - shown >= STEP) { shown = many; val all = (listOf(words) + mixed()).filter { it.isNotEmpty() }.joinToString(" "); if (!hums(all)) heard(all) }
    }
    /** The stretch of Tamil that waits is heard for good. */
    private suspend fun settle() {
        if (many == 0) return
        val all = mixed(); many = 0; shown = 0
        if (all.isNotEmpty()) { all.forEach(::add); if (!hums(words)) heard(words) }
    }
    private suspend fun mixed(): List<String> {
        val n = many; var at = 0f; val out = ArrayList<String>()
        for (w in whole("ta", tamil, 0, n) + null) {
            val to = w?.start ?: (n / RATE)
            if (to - at >= HOLE) whole("en", tamil, ((at - EDGE) * RATE).toInt().coerceIn(0, n), ((to + EDGE) * RATE).toInt().coerceIn(0, n)).forEach { out += it.text }
            if (w != null) { out += w.text; at = maxOf(at, w.end) }
        }
        return out
    }
    /** All words of one piece, with a little silence around it. */
    private suspend fun whole(code: String, x: FloatArray, from: Int, to: Int): List<Word> {
        currentCoroutineContext().ensureActive(); if (to <= from) return emptyList()
        val f = ears.open(code); check(f != 0L) { "no_ears" }
        try {
            val lead = if (code == "ta") 0 else QUIET; val y = FloatArray(to - from + 2 * lead); x.copyInto(y, lead, from, to)
            ears.feed(f, y, y.size); ears.last(f)
            return buildList { while (true) addAll(told(ears.next(f) ?: break)) }
        } finally { ears.shut(f) }
    }
    private fun add(w: String) { if (text.isNotEmpty()) text.append(' '); text.append(w) }
    private suspend fun hear(c: String, x: FloatArray, n: Int) {
        if (c != now) { finish(); now = c; file = ears.open(c); check(file != 0L) { "no_ears" } }
        ears.feed(file, x, n); take()
    }
    private suspend fun take() {
        var grown = false
        while (true) {
            val a = ears.next(file) ?: break
            for (w in told(a)) { add(w.text); grown = true }
            currentCoroutineContext().ensureActive()
        }
        if (grown && !hums(words)) heard(words)
    }
    private suspend fun finish() { if (file == 0L) return; try { ears.last(file); take() } finally { close() } }
    override fun close() { if (file != 0L) ears.shut(file); file = 0L; now = "" }

    @Serializable internal data class Word(val text: String = "", val start: Float = 0f, val end: Float = 0f)
    companion object {
        private const val SURE = 0.2f; private const val HOLE = 0.6f; private const val EDGE = 0.05f; private const val TOGETHER = 12 * Tongues.RATE; private const val STEP = 4 * Tongues.RATE; private const val RATE = Tongues.RATE.toFloat(); private const val QUIET = Tongues.RATE * 3 / 10
        /** Rain and rustling become "mm" in Tamil. Where there is nothing else, nobody has said anything. */
        internal fun hums(x: String) = x.split(' ').all { w -> w.filter { it.isLetterOrDigit() || it == '\u0bcd' } in HUMS }
        private val HUMS = setOf("", "ம்", "ம்ம்", "ஆ", "அ", "உம்", "ஹ்ம்")
        private val json = Json { ignoreUnknownKeys = true }
/** Strange times would make strange holes: such a word stands where it is, without any. */
        internal fun told(a: ByteArray): List<Word> = runCatching { json.decodeFromString<List<Word>>(a.decodeToString()) }.getOrDefault(emptyList()).mapNotNull { w -> word(w.text)?.let { Word(it, w.start.takeIf(Float::isFinite) ?: 0f, w.end.takeIf(Float::isFinite) ?: 0f) } }
    }
}

/** Cuts sound in its pauses: a piece ends in a pause of 0.4 seconds once it is two seconds long, and at the latest after [MOST]. The same rule as in android/hear/measure. */
internal class Pieces {
    private val all = FloatArray(MOST * Tongues.RATE); private var n = 0
    private val loud = FloatArray(MOST * 10); private val sorted = FloatArray(loud.size); private var parts = 0
    private var sum = 0.0; private var inPart = 0

    suspend fun put(x: FloatArray, count: Int, done: suspend (FloatArray, Int) -> Unit) {
        for (i in 0 until count) {
            all[n++] = x[i]; sum += x[i] * x[i]
            if (++inPart == PART) { loud[parts++] = sqrt(sum / PART).toFloat(); sum = 0.0; inPart = 0; if (n == all.size || parts >= LEAST && pause()) { val k = n; clear(); done(all, k) } }
        }
    }
    suspend fun rest(done: suspend (FloatArray, Int) -> Unit) { if (n > 0) { val k = n; clear(); done(all, k) } }
    private fun clear() { n = 0; parts = 0; sum = 0.0; inPart = 0 }
    private fun pause(): Boolean {
        var last = 0f; for (i in parts - 4 until parts) last = maxOf(last, loud[i])
        loud.copyInto(sorted, 0, 0, parts); sorted.sort(0, parts)
        var s = 0f; for (i in parts / 2 until parts) s += sorted[i]
        return last < 0.25f * s / (parts - parts / 2)
    }
    companion object { const val MOST = 20; private const val PART = Tongues.RATE / 10; private const val LEAST = 20 }
}

/** From whatever rate and channels to 16,000 numbers a second: the middle of what lies between, so that high tones do not fold down into the voice. */
internal class Narrow(private val rate: Int, private val channels: Int) {
    private var sum = 0f; private var n = 0; private var step = 0; private var last = 0f
    /** Of [frames] frames of [x]; [to] gets each number. */
    inline fun put(x: java.nio.ShortBuffer, frames: Int, to: (Float) -> Unit) { for (i in 0 until frames) { var v = 0f; for (k in 0 until channels) v += x.get(i * channels + k); add(v / channels / 32_768f); while (more()) to(last()) } }
    fun add(v: Float) { sum += v; n++; step += Tongues.RATE }
    fun more() = step >= rate
    fun last(): Float { step -= rate; if (n > 0) { last = sum / n; sum = 0f; n = 0 }; return last }
}

/** Unpacks a recording into parts of 16,000 numbers a second. It is read where it lies, encrypted: no open copy is written anywhere. */
internal suspend fun unpack(voice: MediaDataSource, to: suspend (FloatArray, Int) -> Unit) = withContext(Dispatchers.IO) {
    val x = MediaExtractor()
    try {
        x.setDataSource(voice)
        val t = (0 until x.trackCount).firstOrNull { x.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/") } ?: throw IllegalStateException("no_sound")
        x.selectTrack(t); val f = x.getTrackFormat(t); val codec = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME)!!)
        try {
            codec.configure(f, null, null, 0); codec.start()
            var narrow = Narrow(f.getInteger(MediaFormat.KEY_SAMPLE_RATE), f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)); var channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val part = FloatArray(Tongues.RATE / 10); var n = 0; val info = MediaCodec.BufferInfo(); var fed = false; var idle = 0
            while (true) {
                currentCoroutineContext().ensureActive()
                if (!fed) { val i = codec.dequeueInputBuffer(10_000); if (i >= 0) { val s = x.readSampleData(codec.getInputBuffer(i)!!, 0); if (s < 0) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true } else { codec.queueInputBuffer(i, 0, s, x.sampleTime, 0); x.advance() } } }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { val g = codec.outputFormat; channels = g.getInteger(MediaFormat.KEY_CHANNEL_COUNT); narrow = Narrow(g.getInteger(MediaFormat.KEY_SAMPLE_RATE), channels) }
                if (o < 0) { check(!fed || ++idle < 500) { "no_sound" }; continue } // a broken file must not hold it for ever
                idle = 0
                codec.getOutputBuffer(o)?.asShortBuffer()?.let { s -> narrow.put(s, s.remaining() / channels) { v -> part[n++] = v; if (n == part.size) { to(part, n); n = 0 } } }
                codec.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
            if (n > 0) to(part, n)
        } finally { codec.release() }
    } finally { x.release(); voice.close() }
}

/** The sound of somebody who dictates: it ends when they stop it, when they say nothing for a while, or after [LONGEST]. */
internal class Dictated(private val mic: Tongues.Sound, private val stops: () -> Boolean, /** The words come only after each pause, so it has to wait longer for them. */ private val slow: Boolean = false) : Tongues.Sound {
    private var millis = 0; private var since = 0; private var any = false
    fun said() { any = true; since = millis }
    override fun read(to: FloatArray): Int {
        if (stops() || millis >= LONGEST || millis - since >= if (slow) SLOW else if (any) PAUSE else PATIENCE) return 0
        return mic.read(to).also { if (it > 0) millis += it * 1000 / Tongues.RATE }
    }
    override fun close() = mic.close()
    companion object { const val PAUSE = 5_000; const val PATIENCE = 10_000; const val SLOW = 24_000; const val LONGEST = 180_000 }
}

internal class PhoneScribe(private val tongues: Tongues, private val microphone: () -> Tongues.Sound? = tongues::microphone) : Scribe {
    override val can get() = tongues.can
    override val coming get() = tongues.coming
    override val turn get() = tongues.turn
    private fun of(code: String) = if (code == BOTH) Tongues.ALL else listOf(Tongues.of(code))
    override fun has(code: String) = can && of(code).all { tongues.has(it) } && (code != BOTH || tongues.judges)
    override fun lacks(code: String) = of(code).filter { !tongues.has(it) }.sumOf { it.size } + if (code == BOTH && !tongues.judges) Tongues.JUDGE.size else 0
    override fun fetch(code: String, onFault: (Exception) -> Unit) = tongues.fetch(code, of(code).filter { !tongues.has(it) } + if (code == BOTH && !tongues.judges) listOf(Tongues.JUDGE) else emptyList(), onFault)
    override fun halt() = tongues.halt()
    override fun drop(code: String) = tongues.drop(if (code == BOTH) Tongues.JUDGE else Tongues.of(code))

    /** One at a time: a chat full of voice messages must not open the recogniser ten times. */
    private val one = Mutex()
    override suspend fun write(voice: MediaDataSource, code: String, heard: suspend (String) -> Unit): String = one.withLock { try {
        writing(code, false, heard) { w -> unpack(voice) { x, n -> w.put(x, n) } }
    } finally { voice.close() } }

    override suspend fun listen(code: String, stops: () -> Boolean, heard: suspend (String) -> Unit): Boolean = withContext(Dispatchers.IO) {
        if (!has(code)) return@withContext false
        val mic = microphone() ?: return@withContext false
        // Word by word, Tamil is understood hardly faster than it is spoken, even on a large computer: a phone would fall behind and lose some of it. After each
        // pause it goes twelve times faster and as well (measured, see docs/TECHNOLOGY_SELECTION.md). English is fast enough to grow while somebody speaks.
        Dictated(mic, stops, code != "en").use { s ->
            if (code == "en") {
                var before = ""
                tongues.follow(Tongues.of(code), s, true) { words, over -> s.said(); val all = "$before $words".trim(); heard(all); if (over) before = all }
            } else { writing(code, true, { s.said(); heard(it) }) { w -> val x = FloatArray(Tongues.RATE / 10); while (true) { currentCoroutineContext().ensureActive(); val n = s.read(x); if (n <= 0) break; w.put(x, n) } }; true }
        }
    }

    private suspend fun writing(code: String, grows: Boolean, heard: suspend (String) -> Unit, work: suspend (Writing) -> Unit): String = withContext(Dispatchers.IO) {
        Opened(code).use { ears -> Writing(ears, code, grows) { x -> withContext(Dispatchers.Main) { heard(x) } }.use { w -> work(w); w.end() } }
    }

    /** The language files are opened when they are needed, and all of them are closed at the end. */
    private inner class Opened(code: String) : Hears, AutoCloseable {
        private val models = HashMap<String, Long>(); private var judge = 0L
        init { if (code == BOTH) { val (a, b) = tongues.judging(); judge = TinyEars.judge(a, b); check(judge != 0L) { "no_ears" } } }
        override fun open(code: String): Long { val m = models.getOrPut(code) { val (a, b) = tongues.files(Tongues.of(code)); TinyEars.load(a, b) }; return if (m == 0L) 0L else TinyEars.open(m, code) }
        override fun feed(file: Long, x: FloatArray, n: Int) = TinyEars.feed(file, x, n)
        override fun last(file: Long) = TinyEars.last(file)
        override fun next(file: Long) = TinyEars.next(file)
        override fun shut(file: Long) = TinyEars.shut(file)
        override fun tamil(x: FloatArray, n: Int) = TinyEars.which(judge, x, n, "ta,en")
        override fun close() { models.values.forEach { if (it != 0L) TinyEars.free(it) }; models.clear(); if (judge != 0L) TinyEars.dismiss(judge); judge = 0L }
    }
}
