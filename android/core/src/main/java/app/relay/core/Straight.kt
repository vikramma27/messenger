package app.relay.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ChannelResult
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong

/** A line that goes from this phone to one other phone and nowhere in between. What is sent arrives whole and in order, or the line is gone. */
interface Cable {
    /** This phone begins: its half of the agreement, with every way to it that was found. */
    suspend fun offer(): String
    /** The other phone began: this phone's half. */
    suspend fun answer(offer: String): String
    suspend fun accept(answer: String)
    /** Whether the two phones reach each other within [ms]. */
    suspend fun open(ms: Long): Boolean
    /** What comes; closed once the line is gone. */
    val got: ReceiveChannel<ByteArray>
    /** False: the line is gone. */
    fun send(b: ByteArray): Boolean
    fun close()
}

/**
 * What came through a line and was not taken yet. The two phones agree on a few megabytes at most ([Straight] sends no more before it
 * hears that they were written down). Whoever sends more does not keep to that, and it all lies in this phone's memory: above [most]
 * bytes the line is at its end, and what waited is thrown away.
 */
class Basket(private val most: Long = 16L shl 20) {
    private val line = Channel<ByteArray>(Channel.UNLIMITED)
    private val waits = AtomicLong()
    private fun taken(r: ChannelResult<ByteArray>) { r.getOrNull()?.let { waits.addAndGet(-weight(it)) } }
    private fun weight(b: ByteArray) = b.size + 64L // an empty one takes room, too
    /** To be taken with these two only: they count. */
    val got: ReceiveChannel<ByteArray> = object : ReceiveChannel<ByteArray> by line {
        override suspend fun receiveCatching() = line.receiveCatching().also(::taken)
        override fun tryReceive() = line.tryReceive().also(::taken)
    }
    /** False: the line is at its end. */
    fun put(b: ByteArray): Boolean {
        if (waits.addAndGet(weight(b)) > most) { line.cancel(); return false }
        return line.trySend(b).isSuccess
    }
    /** What came before can still be taken. */
    fun close() { line.close() }
}

/** Set by the app: makes lines. Null where there are none; then a large file waits. */
fun interface Cables { fun cable(): Cable }

/**
 * Files that are too large for the service go straight from phone to phone. The service carries only the few words with which two
 * phones find each other ([Hand]), end-to-end encrypted like every message; the file itself is the same encrypted file as everywhere.
 *
 * The phone that misses the file asks, a phone that has it says "here", and then the first one opens a line and draws the file through
 * it. What came stays, so a break costs nothing: it goes on there. The question waits at the service, so the two need not be online at
 * the moment the message is written, only at the same time at some point.
 */
class Straight internal constructor(private val e: Engine) {
    @Volatile var cables: Cables? = null
    /** How much room this phone has. */
    @Volatile var room: () -> Long = { e.files.dir.usableSpace }

    /** Larger than this, a file does not fit through the service. Tests make it small. */
    @Volatile var over = MOST_BY_SERVICE
    fun far(size: Long) = size > over

    enum class Step {
        /** Nobody who has the file has answered yet: their phone is off or without a network. */ WAITS,
        /** This phone is on mobile data, or abroad. */ WIFI, /** The other phone is. */ THEIR_WIFI,
        /** The person hides their internet address in calls, and this way would show it. */ ADDRESS, /** The other person does. */ THEIR_ADDRESS,
        /** The person holds the file back for now. */ HELD, /** The other person does. */ THEIR_HOLD,
        /** No room on this phone. */ FULL,
        /** The other phone sends something else at the moment, or this one gets something else. */ TURN,
        /** The phones look for a way to each other. */ MEETS, /** There is none from network to network at the moment. */ NO_WAY,
        GETS, GIVES, /** All came; it is compared with what the sender described. */ CHECKS,
    }
    /** [who]: the account at the other end, when it is known. [speed]: bytes a second. */
    data class Now(val step: Step, val who: String = "", val done: Long = 0, val size: Long = 0, val speed: Long = 0) {
        /** Seconds that are left at this speed; null while nobody can say. */
        val left: Long? get() = if (speed <= 0 || done <= 0) null else (size - done) / speed
    }
    /** What happens to each file that goes straight, by row id: on the phone that gets it and on the one that gives it. */
    val now = MutableStateFlow<Map<Long, Now>>(emptyMap())
    private fun say(id: Long, n: Now?) = now.update { if (n == null) it - id else it + (id to n) }

    /** Who has a file of an own message by now, by their account. */
    fun has(message: String, hash: String): Flow<Set<String>> = e.dao.kvStartingFlow(GOT + message + "/" + hash + "/").map { all -> all.map { it.k.substringAfterLast('/') }.toSet() }

    // ---- the phone that misses a file

    private val jobs = HashMap<Long, Job>()
    private val news = HashMap<Long, Channel<News>>()
    private val answers = java.util.concurrent.ConcurrentHashMap<String, CompletableDeferred<String?>>()
    /** One large file after the other: two at once only take each other's room on the line. */
    private val slot = Semaphore(1)

    private class News(val what: String, val who: String = "", val why: String = "")
    /** A line for a file that is wanted. [reply]: the other phone's half of the agreement. [waits]: it is open, and more has to come; [at]: when the last came. */
    private class Line(val who: String, val cable: Cable, val reply: CompletableDeferred<String?>) { @Volatile var at = 0L; @Volatile var waits = false }
    private val lines = java.util.concurrent.ConcurrentHashMap<Long, Line>()
    /** How much of a file this phone has written down since the app was opened: there it goes on at the very byte. */
    private val sure = java.util.concurrent.ConcurrentHashMap<Long, Long>()

    // Tests make these shorter.
    internal var patience = 25_000L
    internal var stall = 30_000L
    internal var firstPause = 2_000L
    internal var askAgain = 10 * 60_000L

    /** Called by [Media]: the file is wanted. It comes by itself, whenever the other phone is there. */
    internal suspend fun want(id: Long): Int {
        var again = false
        val ok = e.tx {
            val f = file(id)
            if (f == null || f.once || f.opened || f.size !in 1..MOST || with(e.finder) { near(f, true) }.isEmpty()) false
            else { if (kv(WISH + id) == null) put(Kv(WISH + id, ByteArray(0))) else again = true; if (f.state != FileState.LOADING) fileState(id, FileState.ASKED); true }
        }
        if (!ok) return FileState.GONE.also { e.tx { fileState(id, it) } }
        run(id)
        if (again) tell(id, News(NOW)) // touched once more, or allowed over this network: not only at the next turn
        return FileState.ASKED
    }

    /** Over mobile data, or although the other side sees this phone's address: the person said yes for this file. */
    suspend fun allow(id: Long) {
        e.tx { put(Kv(YES + id, ByteArray(0))) }
        if (e.tx { file(id) }?.state != FileState.READY) want(id) else look(true)
    }

    /** The person does not want it now. What came stays, and it goes on there when they touch it again. */
    suspend fun stop(id: Long) {
        synchronized(jobs) { jobs.remove(id) }?.let { it.cancel(); it.join() } // first: it would only ask once more
        e.tx { file(id)?.let { f -> dropKv(WISH + id); dropKv(YES + id); unask(f); if (f.state != FileState.READY) { fileState(id, FileState.REMOTE); put(Kv(Space.CLEARED + f.hash, ByteArray(0))) } } }
        say(id, null)
    }

    /** What came of a file that does not come any more goes, too. A later wish begins anew. */
    suspend fun discard(id: Long) {
        stop(id)
        e.tx { file(id)?.takeIf { it.state != FileState.READY && it.path != null }?.let { f -> update(f.copy(path = null)); after { e.files.drop(f.path) } } }
    }
    /** How much of a file lies here that has not come whole. */
    fun came(f: FileRow): Long = if (f.state == FileState.READY) 0 else f.path?.let { e.files.part(it).length() } ?: 0

    /** The person who sent it holds it back: nobody gets it from this phone until [release]. Who gets it at this moment keeps what came. */
    suspend fun hold(id: Long) {
        e.tx { if (file(id) != null) put(Kv(HOLD + id, ByteArray(0))) }
        synchronized(giving) { giving.values.filter { it.file == id } }.forEach { it.job.cancel(); it.job.join() }
        announce(true)
    }
    suspend fun release(id: Long) { e.tx { dropKv(HOLD + id) }; say(id, null); announce(true) }

    /** Takes the last question back: out of the outbox, or with a word when it has gone already. */
    private fun Tx.unask(f: FileRow) {
        val old = questions(f.id); dropKv(LAST + f.id)
        val gone = old.count { stillWaits(it) == 0 }; old.forEach { dropOutboxOf(it) }
        if (gone > 0) tellAll(f, BYE, false)
    }
    private fun Tx.questions(id: Long) = kv(LAST + id)?.decodeToString()?.split(' ')?.drop(1).orEmpty()

    /** Says it to everybody who may have the file, by a way that waits for them; the marks of these words. */
    private fun Tx.tellAll(f: FileRow, what: String, wide: Boolean): List<String> {
        val chat = message(f.message)?.chat ?: return emptyList()
        val me = e.need().id; val to = with(e.finder) { near(f, wide) }; val group = chat.takeIf { chat(it)?.kind == ChatKind.GROUP }
        val marks = ArrayList<String>()
        fun say(who: List<String>, group: String?) { if (who.isNotEmpty()) newId().let { g -> marks += g; with(e) { post(Hand(what, f.message, f.hash), who, guid = g, group = group, ttl = WAIT) } } }
        say(to - me, group); say(to.filter { it == me }, null)
        return marks
    }

    /** A new network, a new line to the service, or a person's yes: what waited looks again. */
    fun look(now: Boolean = false) { e.scope.launch {
        e.tx { kvStarting(WISH) }.forEach { w ->
            val id = w.k.removePrefix(WISH).toLong(); val f = e.tx { file(id) }
            if (f == null || f.state == FileState.READY) e.tx { dropKv(w.k) }
            else { if (f.state == FileState.REMOTE || f.state == FileState.FAILED) e.tx { fileState(id, FileState.ASKED) }; run(id); tell(id, News(if (now) NOW else NET)) }
        }
        announce(now)
    } }

    private fun run(id: Long) = synchronized(jobs) {
        if (jobs[id]?.isActive == true) return@synchronized
        news[id] = Channel(Channel.UNLIMITED)
        val job = e.scope.launch(start = CoroutineStart.LAZY) {
            // The message is deleted, or the file came on another way: whoever waits for it stops at once.
            val watch = launch { e.dao.fileFlow(id).first { it == null || it.opened || it.state == FileState.READY }; tell(id, News(NET)) }
            try { bring(id) } finally { watch.cancel(); say(id, null); e.media.progress.update { it - id } }
        }
        jobs[id] = job; job.start()
    }
    private fun tell(id: Long, n: News) { synchronized(jobs) { news[id] }?.trySend(n); lines[id]?.let { doubt(it, n) } }

    /**
     * A phone does not hear that the other end of a line was closed, or that the network under it is gone: it only gets nothing more, and
     * would sit before it until [stall] is over. The words that come through the service say it sooner.
     */
    private fun doubt(l: Line, n: News) {
        // They have stopped, or do not begin. While the two phones are still agreeing nobody but that work itself may close the line.
        if (n.what == LATER && n.who == l.who && n.why != WHY_TURN) { if (l.waits) l.cable.close() else l.reply.complete(null) }
        else if (n.what == NET || n.what == NOW || n.what == HERE && n.who == l.who) e.scope.launch {
            val was = l.at; delay(QUIET); if (l.waits && l.at == was) l.cable.close()
        }
    }

    /** What keeps this phone from getting or giving [f] at the moment. */
    private suspend fun kept(f: FileRow, giving: Boolean): Step? {
        if (!giving && room() < f.size - (f.path?.let { e.files.part(it).length() } ?: 0) + SPARE) return Step.FULL
        if (giving && e.tx { kv(HOLD + f.id) } != null) return Step.HELD
        if (e.tx { kv(YES + f.id) } != null) return null
        if (e.media.metered() || e.media.roaming()) return Step.WIFI
        return if (e.settings.value.relayCalls) Step.ADDRESS else null
    }

    private suspend fun bring(id: Long) {
        val inbox = synchronized(jobs) { news.getValue(id) }
        var pause = firstPause
        // The last question may still lie at the service for a phone that is away: asked anew only after a while, or once that phone was there.
        var asked = e.tx { kv(LAST + id) }?.decodeToString()?.substringBefore(' ')?.toLongOrNull()?.takeIf { e.now() - it in 0..Engine.HOUR } ?: 0L
        var wide = false; var held = false; var later = false
        var next: News? = null
        val no = HashSet<String>()
        var soon = 0L // the question to somebody has not left yet: whether nobody has the file is looked at again after so long
        while (true) {
            val f = e.tx { if (kv(WISH + id) == null) null else file(id)?.takeIf { it.state != FileState.READY && !it.opened && message(it.message)?.deleted == false } } ?: return e.tx { dropKv(WISH + id) }
            val hold = if (cables == null) Step.WAITS else kept(f, false)
            if (hold != null) { say(id, Now(hold, size = f.size)); withTimeoutOrNull(60_000) { inbox.receive() }; held = true; continue }
            if (held) { held = false; asked = 0 } // whoever said "here" before has long gone on
            if (now.value[id]?.step != Step.NO_WAY) say(id, now.value[id]?.takeIf { it.step == Step.THEIR_WIFI || it.step == Step.THEIR_ADDRESS || it.step == Step.THEIR_HOLD || it.step == Step.TURN } ?: Now(Step.WAITS, size = f.size))
            if (e.online.value != Online.ON) e.online.first { it == Online.ON }
            if (e.now() - asked > LONG) { asked = e.now(); later = false; no.clear(); soon = 0; ask(f, wide) }
            // Whoever has it says so; that can be in a second or in three days.
            val n = next?.also { next = null } ?: withTimeoutOrNull(if (soon > 0) soon else Engine.HOUR) { inbox.receive() }
            when (n?.what) {
                HERE -> {
                    val r = if (!slot.tryAcquire()) { say(id, Now(Step.TURN, size = f.size)); slot.withPermit { draw(id, f, n.who) } } else try { draw(id, f, n.who) } finally { slot.release() }
                    if (r == End.DONE) return
                    if (r == End.MOVED) pause = firstPause else pause = (pause * 2).coerceAtMost(LONGEST_PAUSE)
                    if (r == End.NO_WAY) say(id, Now(Step.NO_WAY, n.who.substringBeforeLast('.'), size = f.size))
                    e.tx { if (file(id)?.state == FileState.LOADING) fileState(id, FileState.ASKED) }
                    // Another try, or at once when something changes. Several phones may have said "here": those words are old by then. But what
                    // this one said since the line began still holds: that it goes on, or what it waits for.
                    withTimeoutOrNull(pause) { while (true) {
                        val x = inbox.receive()
                        if (x.what == NET || x.what == NOW) break
                        if (x.who == n.who && (x.what == HERE || x.what == LATER)) { next = x; break }
                    } }
                    if (next == null) asked = 0
                }
                LATER -> { later = true; say(id, Now(when (n.why) { WHY_WIFI -> Step.THEIR_WIFI; WHY_ADDRESS -> Step.THEIR_ADDRESS; WHY_HELD -> Step.THEIR_HOLD; else -> Step.TURN }, n.who.substringBeforeLast('.'), size = f.size)) }
                NONE -> { no += n.who; soon = SOON }
                NOW -> asked = 0
                NET -> if (later && e.now() - asked > askAgain) asked = 0 // that it goes on may have been said while this phone was away
                null -> if (e.now() - asked > LONG) { wide = true; soon = 0 } else soon = (soon * 2).coerceAtMost(Engine.HOUR)
                else -> Unit
            }
            if (soon > 0 && (n == null || n.what == NONE)) when (e.tx { nobody(f, wide, no) }) {
                true -> {
                    if (!wide) { wide = true; asked = 0; continue }
                    e.tx { dropKv(WISH + id); fileState(id, FileState.GONE); put(Kv(LoadTrouble.KEY + id, LoadTrouble.GONE.encodeToByteArray())) }
                    return
                }
                false -> soon = 0
                null -> Unit
            }
        }
    }

    /**
     * Whether every phone that was asked for [f] has said [no]. Null: nobody knows yet. A phone of somebody becomes known when something goes to
     * them, so before the question has left they have not answered; when it has left and there is still none, their account is gone.
     */
    private fun Tx.nobody(f: FileRow, wide: Boolean, no: Set<String>): Boolean? {
        val me = e.need(); val waits = questions(f.id).any { stillWaits(it) > 0 }; var open = false
        for (who in with(e.finder) { near(f, wide) }) {
            val phones = devices(who).filter { who != me.id || it.device != me.device }
            if (phones.isEmpty() && waits) open = true else if (phones.any { "$who.${it.device}" !in no }) return false
        }
        return if (open) null else true
    }

    private suspend fun ask(f: FileRow, wide: Boolean) = e.tx {
        questions(f.id).forEach { dropOutboxOf(it) } // the question of before that still waits here would only be asked twice
        put(Kv(LAST + f.id, (listOf(e.now().toString()) + tellAll(f, ASK, wide)).joinToString(" ").encodeToByteArray()))
    }

    private enum class End { DONE, /** Broke off, but something came. */ MOVED, STOPPED, NO_WAY }

    private suspend fun signal(who: String, h: Hand, chat: String, ttl: Long = 60) {
        val account = who.substringBeforeLast('.')
        val group = e.tx { chat(chat)?.kind == ChatKind.GROUP } && account != e.need().id
        e.express(listOf(account), h.copy(device = who.substringAfterLast('.').toInt()), chat.takeIf { group }, ttl)
    }

    /** Opens a line to [who] and draws the file through it. */
    private suspend fun draw(id: Long, was: FileRow, who: String): End {
        val chat = e.tx { message(was.message)?.chat } ?: return End.STOPPED
        val account = who.substringBeforeLast('.')
        say(id, Now(Step.MEETS, account, size = was.size))
        val line = newId(); val reply = CompletableDeferred<String?>(); answers[line] = reply
        val cable = cables?.cable() ?: return End.STOPPED
        val l = Line(who, cable, reply); lines[id] = l
        try {
            val offer = withTimeoutOrNull(patience) { cable.offer() } ?: return End.NO_WAY
            signal(who, Hand(OFFER, was.message, was.hash, line = line, sdp = offer), chat)
            val answer = withTimeoutOrNull(patience) { reply.await() } ?: return End.STOPPED // went away again meanwhile
            cable.accept(answer)
            if (!cable.open(patience)) return End.NO_WAY
            return withContext(Dispatchers.IO) { fill(id, account, l) }
        } catch (x: IOException) { return if (Trouble.storage(x)) End.STOPPED else End.MOVED }
        catch (x: IllegalStateException) { if (x is CancellationException) throw x; return End.NO_WAY }
        finally { answers -= line; lines -= id; cable.close(); e.media.progress.update { it - id } }
    }

    private suspend fun fill(id: Long, account: String, l: Line): End {
        val cable = l.cable
        val f = e.tx { file(id)?.takeIf { kv(WISH + id) != null && it.state != FileState.READY }?.let { f -> f.copy(path = f.path ?: e.files.newPath(), state = FileState.LOADING).also { update(it) } } } ?: return End.STOPPED
        val part = e.files.part(f.path!!)
        val pace = Pace(id, Step.GETS, account, f.size)
        var moved = false
        suspend fun piece(out: RandomAccessFile, from: Long, to: Long): Boolean {
            var at = from; var told = from; var safe = from; var looked = mono()
            out.seek(from)
            cable.send(word(Word(GET, from, to)))
            pace.show(at)
            l.at = mono(); l.waits = true
            try { while (at < to) {
                val b = withTimeoutOrNull(stall) { cable.got.receiveCatching().getOrNull() } ?: return false
                l.at = mono()
                if (b.isEmpty() || b[0] != BYTES) { if (words(b)?.w == BYE) return false; continue }
                if (b.size - 1 > to - at) throw IOException("more than asked for")
                out.write(b, 1, b.size - 1); at += b.size - 1; moved = true
                if (at - told >= TOLD || at == to) { cable.send(word(Word(OK, at))); told = at }
                if (at - safe >= SAFE) { out.fd.sync(); safe = at }
                pace.show(at)
                if (mono() - looked > 2_000) { looked = mono(); if (e.tx { kv(WISH + id) == null || file(id) == null } || kept(f, false) != null) { cable.send(word(Word(BYE))); return false } }
            } } finally { l.waits = false; sure[id] = at }
            return true
        }
        val whole = RandomAccessFile(part, "rw").use { out ->
            // The very last bytes may not have reached the phone's memory when it went off: the last piece is fetched again. When all of it
            // had come, only the comparing is missing; that finds a wrong byte as well.
            val here = out.length()
            val from = if (here > f.size) 0L.also { out.setLength(0) } else if (here == f.size || sure[id] == here) here else here / PIECE * PIECE
            if (from < f.size && !piece(out, from, f.size)) return if (moved) End.MOVED else End.STOPPED
            out.fd.sync()
            say(id, Now(Step.CHECKS, account, f.size, f.size))
            if (print(part) == f.hash) true else {
                // Something is not as the sender described it. The other phone names the print of each piece, and only what differs is fetched again.
                cable.send(word(Word(PRINTS)))
                val list = java.io.ByteArrayOutputStream(); val all = ((f.size + PIECE - 1) / PIECE * 32).toInt()
                l.waits = true
                try { while (list.size() < all) {
                    val b = withTimeoutOrNull(CHECKING) { cable.got.receiveCatching().getOrNull() } ?: return End.MOVED
                    if (b.isNotEmpty() && b[0] == BYTES) list.write(b, 1, b.size - 1) else if (words(b)?.w == BYE) return End.MOVED
                } } finally { l.waits = false }
                val good = list.toByteArray(); val buf = ByteArray(PIECE.toInt())
                for (i in 0 until all / 32) {
                    val a = i * PIECE; val n = minOf(PIECE, f.size - a).toInt()
                    out.seek(a); out.readFully(buf, 0, n)
                    if (!MessageDigest.getInstance("SHA-256").apply { update(buf, 0, n) }.digest().contentEquals(good.copyOfRange(i * 32, i * 32 + 32))) if (!piece(out, a, a + n)) return End.MOVED
                }
                out.fd.sync()
                print(part) == f.hash
            }
        }
        cable.send(word(Word(BYE)))
        val done = whole && e.files.take(f.path)
        return e.tx {
            val row = file(id)
            dropKv(WISH + id); dropKv(YES + id); dropKv(LAST + id); sure -= id
            if (row == null || row.opened) after { e.files.drop(f.path) }
            else if (done) {
                update(row.copy(path = f.path, state = FileState.READY)); dropKv(LoadTrouble.KEY + id); dropKv(Space.CLEARED + f.hash)
                val m = message(f.message)
                if (m != null) with(e) { post(Hand(GOTTEN, f.message, f.hash), listOf(account), group = m.chat.takeIf { account != need().id && chat(it)?.kind == ChatKind.GROUP }) }
            } else { // The other phone's own copy is not what it once described.
                after { e.files.drop(f.path) }; update(row.copy(path = null, state = FileState.FAILED)); put(Kv(LoadTrouble.KEY + id, LoadTrouble.DAMAGED.encodeToByteArray()))
            }
            End.DONE
        }
    }

    /** How far and how fast, told a few times a second. */
    private inner class Pace(val id: Long, val step: Step, val who: String, val size: Long) {
        private var last = 0L; private val marks = ArrayDeque<Pair<Long, Long>>()
        fun show(at: Long) {
            val t = mono(); if (t - last < 250 && at < size) return
            last = t; marks += t to at; while (marks.size > 2 && t - marks.first().first > 6_000) marks.removeFirst()
            val (t0, a0) = marks.first()
            say(id, Now(step, who, at, size, if (t > t0 && at > a0) (at - a0) * 1000 / (t - t0) else 0))
            e.media.progress.update { it + (id to (at.toFloat() / size)) }
        }
    }

    // ---- the phone that has it

    private class Giving(val file: Long, val job: Job)
    /** Running at the moment, by the phone it goes to. One at a time; the others are told when it is their turn. */
    private val giving = LinkedHashMap<String, Giving>()
    private val given = HashMap<String, MutableList<Pair<Long, Long>>>()

    internal fun Tx.heard(from: String, device: Int, chat: String?, group: String?, h: Hand) {
        val me = e.need()
        if (device == 0 || h.device != 0 && h.device != me.device) return
        val who = "$from.$device"
        when (h.what) {
            // ---- said by a phone that misses the file
            ASK, OFFER -> {
                val f = with(e.finder) { held(h.target, h.hash) }?.takeIf { chat == null || message(h.target)?.chat == chat }
                val ok = f != null && with(e.finder) { may(from, group) }
                if (h.what == ASK && !ok) return with(e) { post(Hand(NONE, h.target, h.hash, device), listOf(from), group = group, ttl = DAY_S) }
                if (!ok) return
                if (h.what == ASK) { put(Kv(key(h, who), "0".encodeToByteArray())); after { e.scope.launch { announce(false) } } }
                else after { give(f, who, h) }
            }
            BYE -> dropKv(key(h, who))
            GOTTEN -> { dropKv(key(h, who)); if (message(h.target)?.let { it.mine && (chat == null || it.chat == chat) } == true && files(h.target).any { it.hash == h.hash }) put(Kv(GOT + h.target + "/" + h.hash + "/" + from, ByteArray(0))) }
            // ---- said by a phone that has it
            HERE, LATER, NONE -> files(h.target).firstOrNull { it.hash == h.hash && (chat == null || message(h.target)?.chat == chat) && from in with(e.finder) { near(it, true) } }?.let { f ->
                val wanted = kv(WISH + f.id) != null
                after { if (wanted) { run(f.id); tell(f.id, News(h.what, who, h.why)) } }
            }
            ANSWER -> after { answers[h.line]?.complete(h.sdp) }
        }
    }
    private fun key(h: Hand, who: String) = "$ASKED${h.target}/${h.hash}/$who"

    private val announcing = kotlinx.coroutines.sync.Mutex()
    /** Tells those who asked that this phone is there, or what it waits for. [now]: also those who were told a short while ago. */
    private suspend fun announce(now: Boolean) = announcing.withLock {
        if (cables == null || e.me.value == null) return@withLock
        // What is held back says so also after the app was closed; a deleted file is held back no more.
        for (k in e.tx { kvStarting(HOLD) }) k.k.removePrefix(HOLD).toLong().let { id -> if (e.tx { file(id).also { if (it == null) dropKv(k.k) } } != null) say(id, Now(Step.HELD)) }
        for (k in e.tx { kvStarting(ASKED) }) {
            val (target, hash, who) = k.k.removePrefix(ASKED).split('/').takeIf { it.size == 3 } ?: continue
            val said = k.v.decodeToString().split(' '); val t = e.now()
            val f = e.tx { with(e.finder) { held(target, hash) } }
            val m = f?.let { e.tx { message(target) } }
            if (f == null || m == null) { e.tx { dropKv(k.k) }; continue }
            val busy = synchronized(giving) { giving.isNotEmpty() && who !in giving }
            val why = when (kept(f, true)) { Step.WIFI -> WHY_WIFI; Step.ADDRESS -> WHY_ADDRESS; Step.HELD -> WHY_HELD; else -> if (busy) WHY_TURN else "" }
            if (synchronized(giving) { giving.values.none { it.file == f.id } }) say(f.id, when (why) { WHY_WIFI -> Now(Step.WIFI, who.substringBeforeLast('.'), size = f.size); WHY_ADDRESS -> Now(Step.ADDRESS, who.substringBeforeLast('.'), size = f.size); WHY_HELD -> Now(Step.HELD, size = f.size); else -> null })
            // The same again only after a while: each of these words can wake the other phone.
            if (!now && said.getOrNull(1) == why.ifEmpty { HERE } && t - (said[0].toLongOrNull() ?: 0) < askAgain) continue
            val h = if (why.isEmpty()) Hand(HERE, target, hash) else Hand(LATER, target, hash, why = why)
            try { signal(who, h, m.chat, if (why.isEmpty()) 600 else DAY_S) } catch (_: IOException) { return@withLock }
            e.tx { if (kv(k.k) != null) put(Kv(k.k, "$t ${why.ifEmpty { HERE }}".encodeToByteArray())) }
        }
    }

    private fun give(f: FileRow, who: String, h: Hand) {
        val job = e.scope.launch(Dispatchers.IO, CoroutineStart.LAZY) {
            val mine = coroutineContext[Job]
            try { serve(f, who, h) } catch (x: IOException) { Diary.note(Diary.Kind.WILL_RETRY, x) } catch (x: IllegalStateException) { if (x is CancellationException) throw x }
            finally {
                if (synchronized(giving) { (giving[who]?.job === mine).also { if (it) giving.remove(who) } }) { say(f.id, null); e.media.progress.update { it - f.id } }
                e.scope.launch { announce(false) } // whoever waited for their turn
            }
        }
        // The same phone comes again after a break: the line of before is dead. Another one has to wait.
        val old = synchronized(giving) { if (giving.keys.any { it != who }) null.also { job.cancel() } else giving.put(who, Giving(f.id, job)) }
        old?.job?.cancel(); job.start()
    }

    private suspend fun serve(f: FileRow, who: String, h: Hand) {
        val chat = e.tx { message(f.message)?.chat } ?: return
        if (kept(f, true) != null) return announce(true)
        val account = who.substringBeforeLast('.')
        val cable = cables?.cable() ?: return
        try {
            say(f.id, Now(Step.MEETS, account, size = f.size))
            val answer = withTimeoutOrNull(patience) { cable.answer(h.sdp) } ?: return
            signal(who, Hand(ANSWER, f.message, f.hash, line = h.line, sdp = answer), chat)
            if (!cable.open(patience)) return
            val pace = Pace(f.id, Step.GIVES, account, f.size)
            RandomAccessFile(e.files.file(f.path!!), "r").use { file ->
                while (true) {
                    val w = words(withTimeoutOrNull(CHECKING) { cable.got.receiveCatching().getOrNull() } ?: return) ?: continue
                    when (w.w) {
                        GET -> if (!hand(cable, file, w.a.coerceIn(0, f.size), w.b.coerceIn(0, f.size), account, pace, f)) return
                        PRINTS -> {
                            val buf = ByteArray(PIECE.toInt()); var a = 0L; val list = java.io.ByteArrayOutputStream(); file.seek(0)
                            while (a < f.size) { val n = minOf(PIECE, f.size - a).toInt(); file.readFully(buf, 0, n); list.write(MessageDigest.getInstance("SHA-256").apply { update(buf, 0, n) }.digest()); a += n }
                            list.toByteArray().toList().chunked(CHUNK).forEach { if (!cable.send(byteArrayOf(BYTES) + it.toByteArray())) return }
                        }
                        BYE -> return
                    }
                }
            }
        } finally { cable.send(word(Word(BYE))); cable.close() }
    }

    /** Sends the bytes from [from] to [to]; never more than [WINDOW] ahead of what the other phone has written down, so neither needs much memory. */
    private suspend fun hand(cable: Cable, file: RandomAccessFile, from: Long, to: Long, account: String, pace: Pace, f: FileRow): Boolean {
        if (to <= from || !fair(account, f.size)) return false
        var at = from; var ok = from; var looked = mono()
        file.seek(from); val buf = ByteArray(CHUNK + 1); buf[0] = BYTES
        try { while (ok < to) {
            while (true) {
                val b = if (at - ok >= WINDOW || at == to) withTimeoutOrNull(stall) { cable.got.receiveCatching().getOrNull() } ?: return false else cable.got.tryReceive().getOrNull() ?: break
                val w = words(b); if (w?.w == OK) { ok = maxOf(ok, minOf(w.a, at)); pace.show(ok); if (ok >= to) return true } else if (w?.w == BYE) return false
            }
            if (at < to) { val n = minOf(CHUNK.toLong(), to - at).toInt(); file.readFully(buf, 1, n); if (!cable.send(buf.copyOf(n + 1))) return false; at += n }
            if (mono() - looked > 2_000) {
                looked = mono()
                // Deleted, blocked, or suddenly on mobile data: it ends here.
                val fine = e.tx { message(f.message)?.let { m -> !m.deleted && with(e.finder) { may(account, m.chat.takeIf { chat(it)?.kind == ChatKind.GROUP && account != e.need().id }) } } == true }
                if (!fine || kept(f, true) != null) { cable.send(word(Word(BYE))); return false }
            }
        } } finally { gave(account, minOf(at, ok + LOST) - from, f.size) }
        return true
    }

    /**
     * Nobody can keep this phone busy for ever: each file goes to each account a few times a day at most. What counts is what went, never
     * what was asked for: a weak line breaks many times, and each time the whole rest is asked for. Of what the other phone has not
     * confirmed only a little counts, for on such a line most of it is lost.
     */
    private fun fair(who: String, size: Long): Boolean = synchronized(given) {
        val t = e.now(); val list = given["$who/$size"] ?: return true
        list.removeAll { t - it.first > Engine.DAY }; list.sumOf { it.second } < 5 * size
    }
    private fun gave(who: String, bytes: Long, size: Long) { if (bytes > 0) synchronized(given) { given.getOrPut("$who/$size") { ArrayList() }.add(e.now() to bytes) } }

    private fun print(f: File): String {
        val sha = MessageDigest.getInstance("SHA-256"); val b = ByteArray(1 shl 18)
        f.inputStream().use { s -> while (true) { val n = s.read(b); if (n < 0) break; sha.update(b, 0, n) } }
        return sha.digest().b64()
    }
    private fun mono() = System.nanoTime() / 1_000_000

    /** What the two phones say on the line, between the bytes of the file. */
    @Serializable private class Word(val w: String, val a: Long = 0, val b: Long = 0)
    private fun word(w: Word) = byteArrayOf(WORDS) + json.encodeToString(Word.serializer(), w).encodeToByteArray()
    private fun words(b: ByteArray): Word? = if (b.isEmpty() || b[0] != WORDS || b.size > 1000) null else runCatching { json.decodeFromString(Word.serializer(), b.decodeToString(1)) }.getOrNull()

    companion object {
        /** While one of these is true, the phone has to stay awake. */
        val BUSY = setOf(Step.MEETS, Step.GETS, Step.GIVES, Step.CHECKS)
        /** The service takes files up to this size. */
        const val MOST_BY_SERVICE = 100L shl 20
        /** The largest file that goes at all: the size the tests cover (TwoGigabytesTest). Not to be raised without a test of that size. */
        const val LARGEST = 2_000_000_000L
        /** What this phone takes: a little more than anybody sends, for what the encryption adds. The tests go to the end of it, past the place where small numbers run over. */
        internal const val MOST = 2_200_000_000L
        private const val SPARE = 200L shl 20
        private const val MARK = "far:"
        /** Stands where otherwise the place at the service stands. */
        internal fun mark(account: String, device: Int) = "$MARK$account.$device"
        internal fun marked(blob: String) = blob.startsWith(MARK)

        // Names in the small store: wanted by this person; allowed over any network; asked by another phone; who has it; the last question.
        internal const val WISH = "far/"; private const val YES = "farYes/"; private const val ASKED = "farAsked/"; internal const val GOT = "farGot/"; private const val LAST = "farLast/"; private const val HOLD = "farHold/"

        internal const val ASK = "ask"; internal const val HERE = "here"; private const val LATER = "later"; internal const val NONE = "none"; private const val OFFER = "offer"; private const val ANSWER = "answer"; private const val GOTTEN = "got"
        private const val NET = "net"; private const val NOW = "now"
        private const val WHY_WIFI = "wifi"; private const val WHY_ADDRESS = "address"; private const val WHY_TURN = "turn"; private const val WHY_HELD = "held"
        private const val GET = "get"; private const val OK = "ok"; private const val PRINTS = "prints"; private const val BYE = "bye"
        private const val WORDS: Byte = 0; private const val BYTES: Byte = 1

        internal const val PIECE = 1L shl 20
        private const val CHUNK = 60 * 1024
        private const val WINDOW = 4L shl 20
        private const val TOLD = 512L shl 10
        /** So much of what was not confirmed counts as given. */
        private const val LOST = 1L shl 20
        /** A line through which nothing came for so long, in milliseconds, is left when there is a reason to doubt it. */
        private const val QUIET = 3_000L
        private const val SOON = 2_000L
        private const val SAFE = 64L shl 20
        private const val CHECKING = 5 * 60_000L
        private const val WAIT = 14 * 86_400L
        private const val DAY_S = 86_400L
        private const val LONGEST_PAUSE = 20 * 60_000L
        /** So long the service may still hold the last question. */
        private const val LONG = 12 * Engine.HOUR
    }
}
