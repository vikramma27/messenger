package app.relay.record

import android.graphics.Bitmap
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import app.relay.Graph
import app.relay.calls.Call
import app.relay.calls.Place
import app.relay.calls.Stage
import app.relay.core.Diary
import app.relay.core.Engine
import app.relay.core.Recording
import app.relay.core.RecordingState
import app.relay.ui.Day
import app.relay.ui.Looks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import java.io.FileNotFoundException
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.Base64

/** The recording of the running call, as the pages show it. */
class Now(val call: String, val taping: Taping) {
    /** The picture is recorded too. */
    var picture by mutableStateOf(false)
        internal set
    internal var film: Film? = null
    /** Tried once: a phone without an encoder is not asked again every second. */
    internal var filmed = false
    val resting get() = taping.resting
}

/** Records calls on this phone: decides when, keeps the list and the files together, closes what an ended app left open. [look], [hand] and [end] are for the main thread. */
class Tape(private val graph: Graph, private val shelf: Shelf = PhoneShelf(graph.app), private val coder: () -> SoundCoder = ::AacCoder,
    private val films: (ReelWriter, () -> Long, () -> Boolean, () -> Unit) -> Film? = { w, time, rests, failed -> GlFilm.of(graph.app, w, time, rests, failed) },
    private val listens: (Graph) -> Listen = { Listen(it) }) {
    val now = MutableStateFlow<Now?>(null)
    val lasting get() = shelf.lasting
    /** Plays them. */
    val listen by lazy { listens(graph) }
    private val scope = graph.scope
    private val e: Engine get() = graph.engine
    /** What the person chose with the key in the call: counts for this call, over the settings. */
    private val byHand = HashMap<String, Boolean>()
    private val hidden = HashMap<String, Boolean>()
    /** Began and failed, or was full: not tried again in the same call unless the person asks. */
    private val refused = HashSet<String>()
    @Volatile private var row: Recording? = null
    /** Recordings this running app has made: they are not what an ended one left behind. */
    private val mine = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private var starting: String? = null
    private val one = Mutex()
    @Volatile private var taping: Taping? = null

    // ---- while a call runs

    /** By the thread that brings the sound: nobody's sound is looked at when nothing is recorded. */
    fun own(x: ByteArray, rate: Int, channels: Int) { taping?.voice(ME, x, x.size, rate, channels) }
    fun other(who: String, x: ByteBuffer, n: Int, rate: Int, channels: Int) { taping?.voice(who, x, n, rate, channels) }

    /** The call has changed, or some time has gone by: begins, rests, goes on or ends as the choices and the call want it. */
    fun look(c: Call) {
        if (c.stage == Stage.OVER || c.since == 0L) return
        val locked = hidden[c.id]
        if (locked == null) { hidden[c.id] = false; scope.launch { hidden[c.id] = runCatching { e.tx { chat(c.chat) }?.locked }.getOrNull() == true; ready += c.id; look(c) }; return }
        if (c.id !in ready) return
        val t = now.value; val s = e.settings.value
        // A voice call that becomes a video call goes on being recorded, its picture only when video calls are recorded.
        val on = byHand[c.id] ?: (s.recordTold && c.id !in refused && (s.records(c.chat, c.video, locked) || t?.call == c.id && s.records(c.chat, false, locked)))
        when {
            on && t == null && starting == null -> begin(c)
            !on && t?.call == c.id -> finish()
            t?.call == c.id -> {
                c.seats.forEach { if (it.place == Place.ON) t.taping.person(it.who, it.name) }; t.taping.rest(c.held)
                if (!t.filmed && c.video && !c.held && (byHand[c.id] == true || s.records(c.chat, true, locked))) film(c, t)
                t.film?.show(shown(c))
            }
        }
    }

    private fun film(c: Call, t: Now) {
        t.filmed = true; val w = writer ?: return
        t.film = runCatching { films(w, { t.taping.long() }, { t.taping.resting }) { scope.launch { if (now.value === t) { val f = t.film; t.film = null; t.picture = false; launch(Dispatchers.IO) { f?.stop() }; c.note = "The picture is no longer recorded. The voices still are." } } } }.getOrNull()
        t.picture = t.film != null
        if (t.film == null) c.note = "Only the voices are recorded: this phone cannot make a second video beside the call."
    }

    private class Portrait(val face: Bitmap, val cloth: Int, val light: Int)
    private val portraits = HashMap<String, Portrait?>()
    /** Who stands in the picture now. Whose face is still being fetched comes a moment later. */
    private fun shown(c: Call): List<Shown> {
        val me = e.me.value
        fun one(who: String, id: String, name: String, ref: String?, track: Any?, speaks: Boolean): Shown? {
            if (who !in portraits) { portraits[who] = null; scope.launch { val dye = Day.dyes[Looks.of(e.dao.looksFlow().first()).dye(id)]; portraits[who] = Portrait(graph.notifier.portrait(e, ref, id, side = 384), dye.cloth.toArgb(), dye.tint.toArgb()) } }
            return portraits[who]?.let { Shown(who, name, who == ME, track, speaks, it.face, it.cloth, it.light) }
        }
        val room = graph.calls.room
        return c.seats.filter { it.place == Place.ON || it.place == Place.LOST }.mapNotNull { one(it.who, it.who, it.name, it.avatar, if (it.camera) it.picture else null, it.voice.speaks) } +
            listOfNotNull(one(ME, me?.id ?: ME, me?.name.orEmpty().ifEmpty { "You" }, me?.picture, if (c.camera) room?.self else null, c.voice.speaks))
    }
    private val ready = HashSet<String>()

    /** The key in the call. */
    fun hand(c: Call, on: Boolean) { byHand[c.id] = on; refused -= c.id; look(c) }

    private fun begin(c: Call) {
        starting = c.id
        scope.launch {
            val made = withContext(Dispatchers.IO) { runCatching { if (shelf.free() < Taping.START) null else make(c) } }
            starting = null
            val t = made.getOrNull()
            if (t == null) {
                refused += c.id; byHand -= c.id
                made.exceptionOrNull()?.let { Log.w("record", "begin: ${it.javaClass.simpleName}"); Diary.note(Diary.Kind.BACKGROUND_FAILED, it) }
                c.note = if (made.isSuccess) "Not recorded: less than 500 MB are free on this phone." else "This call cannot be recorded: the file could not be made."
                return@launch
            }
            now.value = Now(c.id, t); taping = t
            if (c.stage == Stage.OVER) finish() else look(c)
        }
    }

    private suspend fun make(c: Call): Taping {
        val key = Reel.newKey(); val id = Reel.newId(); val at = e.now(); val me = e.me.value
        val recovery = e.account.recoveryKey(); val name = fileName(at)
        val meta = Meta(c.id, c.chat, c.title, c.many, c.mine, at)
        // The key is in the list before the file is: an app that ends right now leaves no file that nobody can open.
        var r = Recording(id.hex(), c.id, c.chat, c.title, c.many, "", name, Base64.getEncoder().encodeToString(key), at, sealedFor = mark(recovery))
        mine += r.id; e.tx { put(r) }
        val spot = try { shelf.make(name) } catch (x: Exception) { e.tx { dropRecording(r.id) }; throw x }
        r = r.copy(uri = spot.uri); e.tx { put(r) }; row = r
        val w = try { ReelWriter(spot.disk, key, recovery, meta, id) } catch (x: Exception) { spot.disk.close(); shelf.delete(spot.uri); e.tx { dropRecording(r.id) }; throw x }
        writer = w; disk = spot.disk
        return Taping(w, coder(), free = shelf::free) { why -> scope.launch { if (now.value?.call == c.id) { refused += c.id; byHand -= c.id; finish(); c.note = if (why == "full") "The recording was closed: this phone is almost full. The call goes on." else "The recording was closed: the file could not be written. The call goes on." } } }
            .apply { person(ME, me?.name.orEmpty().ifEmpty { "You" }); start() }
    }
    private var writer: ReelWriter? = null
    private var disk: Disk? = null

    /** Closes the running recording. The list has it as soon as the file is closed. */
    private fun finish(): Job? {
        val t = now.value ?: return null; val r = row; val w = writer; val d = disk
        now.value = null; taping = null; row = null; writer = null; disk = null; portraits.clear()
        val f = t.film; t.film = null
        return scope.launch(Dispatchers.IO) {
            one.withLock {
                runCatching { f?.stop() }
                val good = t.taping.stop()
                if (r == null || w == null) return@withLock
                if (good) runCatching { Reel.open(d!!, Base64.getDecoder().decode(r.secret))!!.let { e.tx { put(r.of(it)) } } }.onFailure { Diary.note(Diary.Kind.BACKGROUND_FAILED, it) }
                runCatching { d?.close() }
                if (!good) runCatching { closeOne(e, r) { emptyList() } }
            }
            runCatching { clear() }
        }
    }

    /** The call is over. */
    fun end(c: Call): Job? { byHand -= c.id; hidden -= c.id; ready -= c.id; refused -= c.id; return if (now.value?.call == c.id) finish() else null }

    // ---- the list and the files

    fun start(e: Engine) {
        scope.launch(Dispatchers.IO) { runCatching { closeOpen(e) }.onFailure { Diary.note(Diary.Kind.BACKGROUND_FAILED, it) }; runCatching { reseal(e) }; runCatching { clear() } }
        // Somebody who keeps the app open for weeks also wants the old ones gone after 30 days.
        scope.launch { graph.visible.collect { if (it) withContext(Dispatchers.IO) { runCatching { clear() }; runCatching { reseal(e) } } } }
        scope.launch { e.settings.map { it.recordKeep }.distinctUntilChanged().collect { delay(1_000); withContext(Dispatchers.IO) { runCatching { clear() } } } }
    }

    /** What an app that was ended left open is closed: everything that reached the memory can be played. */
    internal suspend fun closeOpen(e: Engine) {
        val open = e.tx { recordings() }.filter { it.state == RecordingState.RUNNING && it.id !in mine }
        val there by lazy { runCatching { shelf.list() }.getOrDefault(emptyList()) }
        for (r in open) one.withLock { closeOne(e, r) { there } }
    }

    private suspend fun closeOne(e: Engine, r: Recording, there: () -> List<Pair<String, String>>) {
        val uri = r.uri.ifEmpty { there().firstOrNull { it.second == r.file }?.first.orEmpty() }
        val d = try { if (uri.isEmpty()) throw FileNotFoundException() else shelf.open(uri, true) } catch (_: FileNotFoundException) { e.tx { dropRecording(r.id) }; return } catch (_: Exception) { return }
        val whole = d.use { x -> Reel.mend(x, r.key)?.let { r.copy(uri = uri).of(it) } }
        if (whole == null) { shelf.delete(uri); e.tx { dropRecording(r.id) } } else e.tx { put(whole) }
    }

    /** A recovery key that was made or changed after a recording opens it too. */
    internal suspend fun reseal(e: Engine) {
        val key = e.account.recoveryKey() ?: return; val m = mark(key)
        for (r in e.tx { recordings() }) if (r.sealedFor != m && r.state == RecordingState.DONE) one.withLock {
            runCatching { shelf.open(r.uri, true).use { d -> val x = Reel.open(d, r.key) ?: return@use; x.add(recovery = key); e.tx { recording(r.id)?.let { put(it.copy(sealedFor = m)) } } } }
        }
    }

    /** What the person wanted cleared after 30 or 90 days goes, file and line. */
    internal suspend fun clear() { val s = e.settings.value; if (s.recordKeep == 0) return; e.tx { recordings() }.filter { it.state != RecordingState.RUNNING && s.clears(it.startedAt, it.star, e.now()) }.forEach { delete(it) } }

    suspend fun delete(r: Recording) = withContext(Dispatchers.IO) { withContext(Dispatchers.Main.immediate) { listen.stop(r.id) }; one.withLock { if (r.uri.isNotEmpty()) shelf.delete(r.uri); e.tx { dropRecording(r.id) } } }

    /** Star, name and note: into the list at once, and into the file, so that a new installation has them too. */
    suspend fun change(id: String, f: (Recording) -> Recording) = withContext(Dispatchers.IO) {
        val r = e.tx { recording(id)?.let(f)?.also { put(it) } } ?: return@withContext
        one.withLock { runCatching { shelf.open(r.uri, true).use { d -> Reel.open(d, r.key)?.let { x -> x.add(x.meta!!.copy(star = r.star, name = r.name, note = r.note)); e.tx { recording(id)?.let { put(it.copy(bytes = d.size())) } } } } } }
        Unit
    }

    /** Opens a recording to read it. Null: the file is there but does not open with its key; throws when it is gone. */
    fun open(r: Recording): Reel? { val d = shelf.open(r.uri); return try { Reel.open(d, r.key) ?: null.also { d.close() } } catch (x: Exception) { d.close(); throw x } }

    fun free() = shelf.free()

    class Found(val new: Int, val closed: Int, /** Files that this recovery key does not open. */ val shut: Int)

    /** Finds recordings of an earlier installation in [folder] and takes them into the list. [recovery]: another key than the one this app has. */
    suspend fun find(folder: String, recovery: String? = null): Found = withContext(Dispatchers.IO) {
        val key = recovery ?: e.account.recoveryKey(); var new = 0; var closed = 0; var shut = 0
        val known = e.tx { recordings() }.associateBy { it.id }
        for ((uri, name) in shelf.list(folder)) one.withLock {
            val d = try { shelf.open(uri, true) } catch (_: Exception) { shut++; return@withLock }
            d.use {
                val id = Reel.nameOf(d)?.hex() ?: return@use
                known[id]?.let { k -> if (k.state == RecordingState.GONE || k.uri.isEmpty()) { e.tx { put(k.copy(uri = uri, state = RecordingState.DONE)) }; new++ }; return@use }
                val fk = key?.let { Reel.keyOf(d, it) }
                if (fk == null) { shut++; return@use }
                val open = Reel.open(d, fk); val x = open ?: Reel.mend(d, fk) ?: return@use
                if (open == null) closed++
                val m = x.meta!!
                e.tx { put(Recording(id, m.call, m.chat, m.title, m.group, uri, name, Base64.getEncoder().encodeToString(fk), m.startedAt, sealedFor = mark(key)).of(x)) }
                new++
            }
        }
        Found(new, closed, shut)
    }

    /** The file is no longer there: the list says so instead of failing at every touch. */
    suspend fun gone(r: Recording) = e.tx { recording(r.id)?.let { put(it.copy(state = RecordingState.GONE)) } }

    companion object {
        /** This person, inside a recording. */
        const val ME = "me"
        fun mark(recovery: String?): String = if (recovery == null) "" else MessageDigest.getInstance("SHA-256").digest("which recovery key: $recovery".encodeToByteArray()).copyOf(8).hex()
    }
}

internal fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
val Recording.key: ByteArray get() = Base64.getDecoder().decode(secret)
val Recording.who: List<Who> get() = runCatching { Reel.json.decodeFromString(ListSerializer(Who.serializer()), people) }.getOrDefault(emptyList())

/** What the list shows of a recording, taken from its file. */
fun Recording.of(x: Reel): Recording {
    val m = x.meta!!
    return copy(state = RecordingState.DONE, millis = m.millis, video = x.tracks.any { it.kind == Track.PICTURE }, people = Reel.json.encodeToString(ListSerializer(Who.serializer()), m.people), bytes = x.bytes, wave = wave(x), torn = m.torn, star = m.star, name = m.name, note = m.note, title = m.title)
}

/** The whole recording in [WAVE] steps, for each a digit for this person and one for the loudest of the others. */
const val WAVE = 64
internal fun wave(x: Reel): String {
    val slots = x.pieces.maxOfOrNull { p -> p.slot + (p.loud.firstOrNull()?.second?.size ?: 0) } ?: 0
    if (slots == 0) return ""
    val sum = Array(2) { IntArray(WAVE) }; val n = IntArray(WAVE)
    x.pieces.forEach { p -> val k = p.loud.firstOrNull()?.second?.size ?: 0; for (i in 0 until k) { val at = ((p.slot + i).toLong() * WAVE / slots).toInt(); n[at]++; sum[0][at] += p.loud.firstOrNull { it.first == 0 }?.second?.get(i)?.toInt() ?: 0; sum[1][at] += p.loud.maxOfOrNull { if (it.first == 0) 0 else it.second[i].toInt() } ?: 0 } }
    return buildString { for (i in 0 until WAVE) for (k in 0..1) { val from = if (n[i] > 0) i else (i downTo 0).firstOrNull { n[it] > 0 } ?: 0; append(if (n[from] == 0) 0 else (sum[k][from] * 9 / n[from] / 110).coerceIn(0, 9)) } }
}
