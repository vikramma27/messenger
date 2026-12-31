package app.relay.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.channels.SeekableByteChannel
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

/** Attachments: encrypt, upload, download, open, forget. Everything resumes where it stopped. */
class Media internal constructor(private val e: Engine) {
    /** Share of a transfer that is done, by row id. */
    val progress = MutableStateFlow<Map<Long, Float>>(emptyMap())

    /** Set by the app: true on mobile data or a metered network. */
    @Volatile var metered: () -> Boolean = { false }
    /** Set by the app: true abroad, on another company's network. */
    @Volatile var roaming: () -> Boolean = { false }

    private val uploads = Channel<Unit>(Channel.CONFLATED)
    private val repeats = Channel<Unit>(Channel.CONFLATED)
    private val slots = Semaphore(3)
    private val loads = HashMap<Long, Deferred<Int>>()

    internal fun start() {
        e.scope.launch { for (x in uploads) uploadAll(false) }
        e.scope.launch {
            var alarm: Job? = null
            for (x in repeats) {
                uploadAll(true)
                alarm?.cancel()
                val next = e.tx { againRows().minOfOrNull { it.nextAt } } ?: continue
                if (e.online.value == Online.ON) alarm = launch { delay((next - e.now()).coerceIn(5 * 60_000L, Engine.HOUR)); repeats.trySend(Unit) } // else the next connection continues
            }
        }
    }

    fun resume() { uploads.trySend(Unit); repeats.trySend(Unit) }

    // ---- sending

    /** Encrypts a new attachment. The row belongs to no message yet: pass it to [Chats.send]. */
    suspend fun prepare(
        kind: Int, mime: String, name: String = "", width: Int = 0, height: Int = 0, millis: Long = 0, wave: String = "",
        thumb: ByteArray? = null, once: Boolean = false, write: (OutputStream) -> Unit,
    ): FileRow = withContext(Dispatchers.IO) {
        val s = e.files.store(write)
        FileRow(message = "", kind = kind, mime = mime, size = s.size, name = name, width = width, height = height, millis = millis, wave = wave, thumb = thumb.takeUnless { once }, // of what is seen once there is no small picture, or it would outlive the look
            key = s.key, hash = s.hash, path = s.path, once = once)
    }

    /** The same encrypted bytes under a new name, so that deleting one message leaves the other alone. Of a copy that found no room nothing stays: it would take the last of it. */
    suspend fun copy(f: FileRow): FileRow = withContext(Dispatchers.IO) {
        val path = e.files.newPath()
        try { e.files.file(f.path!!).copyTo(e.files.file(path)) } catch (x: Throwable) { e.files.drop(path); throw x }
        f.copy(id = 0, message = "", path = path, blob = "")
    }

    private suspend fun uploadAll(again: Boolean) {
        while (true) {
            val row = e.tx { nextUpload(again, e.now()) } ?: run {
                if (!again) e.tx { nextUploadAt() }?.let { soon((it - e.now()).coerceAtLeast(1_000)) } // one that waits for its time
                return
            }
            try {
                if (again) uploadAgain(row) else { beforeUpload(); upload(row) }
            } catch (x: CancellationException) {
                throw x
            } catch (x: Refused) {
                if (x.status == 401 || x.status == 403) return // later
                if (x.status >= 500 && x.status != 507) { soon(); return } // the service has a problem now: it is asked again in a minute
                if (again) { e.tx { update(row.copy(nextAt = e.now() + Engine.HOUR)) }; continue }
                val what = e.tx { pictureOf(row) }
                if (what != null) {
                    // Not part of a chat, so no message can say it: the page of the picture does, and it is tried again after a while.
                    e.tx { update(row.copy(nextAt = e.now() + AGAIN)) } // first the row, so that a quick "Try again" is not undone
                    refused.update { it + (what to Refusal(row.id, x)) }
                    continue
                }
                e.tx {
                    // Over a limit of the service: it waits, says so, and goes by itself, as a text does.
                    if (e.limited(x)) { with(e) { because(row.guid, Engine.WHY_LIMIT) }; update(row.copy(nextAt = e.now() + if (x.status == 429) pause else 10 * pause)) }
                    else { failed(row.guid); with(e) { because(row.guid, if (x.status == 413 || x.code == "too_large") Engine.WHY_LARGE else Engine.WHY_UPLOAD) }; update(row.copy(nextAt = Outbox.NEVER)) }
                    message(row.guid)?.let { refresh(it.chat) }
                }
            } catch (x: IOException) {
                // No network: the next connection continues. If only this one broke and the line to the service is there, nobody would say so.
                if (e.online.value == Online.ON) soon(10_000)
                return
            }
        }
    }

    /** Called right before the files of a message go up. */
    internal var beforeUpload: suspend () -> Unit = {}
    /** How long files wait after "too many requests"; ten times as long when the day or the store is used up. */
    @Volatile internal var pause = 60_000L

    private var waking: Job? = null
    private var wakes = 0L
    /** Looks at what waits in [ms] again, or earlier when that was planned already. */
    @Synchronized private fun soon(ms: Long = 60_000) {
        val at = System.nanoTime() / 1_000_000 + ms
        if (waking?.isActive == true && wakes <= at) return
        waking?.cancel(); wakes = at
        waking = e.scope.launch { delay(ms); uploads.trySend(Unit) }
    }

    // ---- refused pictures of people, groups and status

    /** Why the service did not take [Refusal.row]. */
    class Refusal(val row: Long, val why: Refused)

    /** Uploads the service refused that belong to no message: "profile", "group:<id>" or "story:<guid>". */
    val refused = MutableStateFlow<Map<String, Refusal>>(emptyMap())

    private fun Tx.pictureOf(row: Outbox): String? {
        val p = runCatching { json.decodeFromString(Packet.serializer(), row.packet) }.getOrNull() ?: return null
        return when (p.body) { is ProfileCard -> "profile"; is GroupState -> "group:${p.group}"; is StoryPost -> "story:${row.guid}"; else -> null }
    }

    /** Tries a refused picture again now. */
    fun retry(what: String) {
        val r = refused.value[what] ?: return
        refused.update { it - what }
        e.scope.launch { e.tx { outboxRow(r.row)?.let { update(it.copy(nextAt = 0)) } }; uploads.trySend(Unit) }
    }

    // ---- attachments that are still being made

    /** What is known of an attachment before it is made: enough to show it in the chat at once. */
    class Part(val kind: Int, val mime: String, val name: String = "", val size: Long = 0, val width: Int = 0, val height: Int = 0, val millis: Long = 0, val thumb: ByteArray? = null, val once: Boolean = false)

    /** Stand-ins of attachments being made, by their mark; null until the work has started. */
    private val makers = HashMap<String, Job?>()
    private val makerOf = HashMap<String, Job>()

    /**
     * Sends a message at once with stand-ins for its attachments. [make] turns each into the real one in the background, also after the page that
     * asked has closed; its share shows on the picture like an upload. A failure takes the message back and goes to [onFail]; so does [cancel].
     */
    suspend fun sendMaking(chat: String, text: String, parts: List<Part>, reply: Message? = null, memory: Memory? = null, onFail: (Throwable) -> Unit = {}, make: suspend (Int, (Float) -> Unit) -> FileRow): String {
        val stand = parts.map { p -> FileRow(message = "", kind = p.kind, mime = p.mime, size = p.size, name = p.name, width = p.width, height = p.height, millis = p.millis, thumb = p.thumb.takeUnless { p.once }, key = "", hash = MAKING + newId(), once = p.once) }
        synchronized(makers) { stand.forEach { makers[it.hash] = null } }
        val guid = try { e.chats.send(chat, text, stand, reply, memory = memory) } catch (x: Exception) { synchronized(makers) { stand.forEach { makers -= it.hash } }; throw x }
        val job = e.scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            val made = ArrayList<FileRow>()
            try {
                stand.forEachIndexed { i, s ->
                    val id = e.tx { files(guid).firstOrNull { it.hash == s.hash }?.id } ?: throw CancellationException("taken back")
                    var real: FileRow? = null
                    try {
                        val r = make(i) { share -> progress.update { it + (id to share.coerceIn(0f, 1f)) } }
                        real = r
                        val kept = e.tx { if (file(id)?.hash == s.hash) { update(r.copy(id = id, message = guid, state = FileState.READY)); true } else false }
                        if (!kept) throw CancellationException("taken back")
                        made += r.copy(id = id)
                    } catch (x: Throwable) {
                        real?.path?.let(e.files::drop)
                        throw x
                    } finally {
                        progress.update { it - id }
                    }
                }
                val byMark = stand.zip(made).associate { (s, r) -> s.hash to r.ref() }
                e.tx {
                    val out = outboxOf(guid) ?: return@tx
                    val p = json.decodeFromString(Packet.serializer(), out.packet)
                    val body = (p.body as? Text)?.let { b -> b.copy(files = b.files.map { byMark[it.hash] ?: it }) } ?: p.body
                    update(out.copy(packet = json.encodeToString(Packet.serializer(), p.copy(body = body)), nextAt = 0))
                }
                synchronized(makers) { stand.forEach { makers -= it.hash }; makerOf -= guid } // made: the uploads may take it now
                resume()
            } catch (x: Throwable) {
                made.forEach { f -> e.files.drop(f.path) }
                withContext(kotlinx.coroutines.NonCancellable) { takeBack(guid) }
                if (x !is CancellationException) onFail(x)
            } finally {
                synchronized(makers) { stand.forEach { makers -= it.hash }; makerOf -= guid }
            }
        }
        synchronized(makers) { stand.forEach { makers[it.hash] = job }; makerOf[guid] = job }
        job.start()
        return guid
    }

    // ---- status parts that are still being made

    /** One part of a status: its words, and how its file is made. */
    class Piece(val text: String, val make: suspend ((Float) -> Unit) -> FileRow)

    /** Status posts being made, by their mark: how far, from 0 to 1, and how many parts are left. */
    data class Posting(val share: Float, val left: Int)
    val posting = MutableStateFlow<Map<String, Posting>>(emptyMap())
    private val posters = HashMap<String, Job>()

    /**
     * Makes the parts one after the other in the background, also after the page that asked has closed, and posts each when it is made, so
     * that they keep their order. A failure stops there and goes to [onFail] with a way to go on from the part that failed.
     */
    fun postMaking(pieces: List<Piece>, hours: Int, hideFrom: Set<String>, style: Int = 0, among: Set<String>? = null, only: String? = null, onGone: () -> Unit = {}, onPosted: (Int) -> Unit = {}, onFail: (Throwable, () -> Unit) -> Unit = { _, _ -> }): String {
        val mark = newId()
        fun from(k: Int) {
            val job = e.scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
                var i = k
                try {
                    while (i < pieces.size) {
                        posting.update { it + (mark to Posting(0f, pieces.size - i)) }
                        var made: FileRow? = null
                        try {
                            val f = pieces[i].make { share -> posting.update { m -> m + (mark to Posting(share.coerceIn(0f, 1f), pieces.size - i)) } }
                            made = f
                            e.chats.postStory(pieces[i].text, style, f, hours, hideFrom, among, only)
                        } catch (x: Throwable) { made?.path?.let(e.files::drop); throw x }
                        i++
                        onPosted(i)
                    }
                    onGone() // all posted: nothing waits any more
                } catch (x: CancellationException) {
                    onGone() // stopped by the person
                    throw x
                } catch (x: Throwable) {
                    val at = i
                    onFail(x) { from(at) }
                } finally {
                    posting.update { it - mark }
                    synchronized(posters) { posters -= mark }
                }
            }
            synchronized(posters) { posters[mark] = job }
            job.start()
        }
        from(0)
        return mark
    }

    /** Stops a status that is being made; the parts already posted stay. */
    fun stopPosting(mark: String) { synchronized(posters) { posters[mark] }?.cancel() }

    /** True while the message is still on this phone only, so that it can be taken back without a trace. */
    suspend fun cancellable(guid: String): Boolean = e.tx { outboxOf(guid)?.ready == false && message(guid)?.mine == true }

    /** Stops the work on a message that has not left yet and takes it back: no file and no message stay. */
    suspend fun cancel(guid: String): Boolean {
        if (!cancellable(guid)) return false
        synchronized(makers) { makerOf[guid] }?.let { it.cancel(); it.join() }
        takeBack(guid)
        return true
    }

    private suspend fun takeBack(guid: String) = e.tx {
        val m = message(guid) ?: return@tx
        if (outboxOf(guid)?.ready == true) return@tx // gone out meanwhile
        files(guid).forEach { f -> letGo(f.blob, true) }
        with(e.chats) { erase(guid) }
        refresh(m.chat)
    }

    private suspend fun upload(first: Outbox) {
        // Asked before the row is read again: once the work on it is over, the row read next has the real attachments.
        val busy = synchronized(makers) { first.guid in makerOf }
        val row = e.tx { outboxRow(first.id) } ?: return
        val stand = e.tx { files(row.guid) }.filter(::making)
        if (busy || stand.isNotEmpty()) {
            // Still being made: it goes when it is ready. Made by an app that was ended meanwhile: it cannot be finished any more.
            val alive = busy || synchronized(makers) { stand.any { it.hash in makers } }
            e.tx {
                outboxRow(row.id)?.takeIf { it.packet == row.packet }?.let { update(it.copy(nextAt = Outbox.NEVER)) } // unless it was finished just now
                if (!alive) { failed(row.guid); message(row.guid)?.let { refresh(it.chat) } }
            }
            return
        }
        val brought = ArrayList<String>()
        for (f in e.tx { files(row.guid) }) {
            val file = e.files.file(f.path ?: continue)
            // Stays here: the others get it from this phone. A status, or what is seen once, cannot be asked for later: the service says that it is too large.
            if (e.straight.far(file.length()) && !f.once && e.tx { message(row.guid) } != null) {
                e.tx { file(f.id)?.let { update(it.copy(blob = Straight.mark(e.need().id, e.need().device))) } }
                continue
            }
            try {
                brought += bring(file, f.blob, { n -> show(f.id, n, file.length()) }) { blob -> e.tx { update(f.copy(blob = blob)) } }
            } finally {
                progress.update { it - f.id }
            }
        }
        e.tx {
            val fresh = outboxRow(row.id) // its words may have been changed while the file was on its way
            if (fresh == null) { brought.forEach { letGo(it, true) }; return@tx } // taken back meanwhile: the service may forget it
            val refs = files(row.guid).associateBy { it.hash }
            fun FileRef.sent() = copy(blob = refs.getValue(hash).blob)
            val p = json.decodeFromString(Packet.serializer(), fresh.packet)
            val body = when (val b = p.body) {
                is Text -> b.copy(files = b.files.map { it.sent() })
                is StoryPost -> b.copy(file = b.file?.sent())
                is ThreadPart -> b.copy(file = b.file?.sent())
                is GroupState -> b.copy(avatar = b.avatar?.sent()).also {
                    // Unless another picture was chosen meanwhile, or none. What changed in the group since then went out without this one: once more, with it.
                    val c = chat(p.group!!)?.takeIf { x -> files(row.guid).any { f -> x.avatar == "${f.path}:${f.key}" } }
                    if (c != null) {
                        put(Kv("picture/${p.group}", json.encodeToString(FileRef.serializer(), it.avatar!!).encodeToByteArray()))
                        if (c.rev > b.rev && !c.left && member(c.id, e.need().id)?.admin == true) with(e.chats) { publish(c) }
                    }
                    forgetRows(row.guid)
                }
                is ProfileCard -> b.copy(avatar = b.avatar?.sent()).also { with(e) { saveMe(need().copy(avatar = it.avatar)) }; forgetRows(row.guid); with(e.chats) { sync(it) } }
                else -> b
            }
            outboxRow(row.id)?.let { update(it.copy(packet = json.encodeToString(Packet.serializer(), p.copy(body = body)), ready = true, nextAt = 0)) }
            after { e.wakeSender() }
        }
        if (refused.value.values.any { it.row == row.id }) refused.update { m -> m.filterValues { it.row != row.id } }
    }

    /** Brings a file to the service. [remember] keeps its place there before the first byte, so an interrupted upload goes on. */
    private suspend fun bring(file: File, known: String, show: (Long) -> Unit = {}, to: String = "", device: Int = 0, remember: suspend (String) -> Unit = {}): String {
        var blob = known
        for (attempt in 0..1) {
            if (blob.isEmpty()) blob = e.net().createBlob(file.length(), to, device).also { remember(it) }
            try {
                e.net().upload(blob, file, progress = show)
                break
            } catch (x: Refused) {
                if (x.status != 404 || attempt == 1) throw x
                blob = "" // the service has forgotten it meanwhile
            }
        }
        return blob
    }

    /** Another phone misses an old file that this one still has: the same encrypted bytes go up once more. */
    private suspend fun uploadAgain(row: Outbox) {
        val p = json.decodeFromString(Packet.serializer(), row.packet)
        val answer = p.body as Have
        fun packet(b: Have) = json.encodeToString(Packet.serializer(), p.copy(body = b))
        if (!e.tx { with(e.finder) { may(row.targets, p.group) } }) { e.tx { dropOutbox(row.id) }; return } // blocked or removed since
        val f = e.tx { with(e.finder) { held(answer.target, answer.hash) } }
        if (f != null && (roaming() || metered() && f.kind !in e.settings.value.autoMobile)) {
            e.tx { update(row.copy(nextAt = e.now() + 15 * 60_000)) } // big files for others do not cost this person's mobile data
            return
        }
        val blob = f?.let { bring(e.files.file(it.path!!), answer.blob, to = row.targets, device = answer.device) { b -> e.tx { update(row.copy(packet = packet(answer.copy(blob = b)))) } } }
        e.tx {
            outboxRow(row.id)?.let { update(it.copy(packet = packet(answer.copy(has = blob != null, blob = blob.orEmpty())), ready = true, again = false, nextAt = 0)) }
            after { e.wakeSender() }
        }
    }

    /** The service forgets every file after a while. Pictures of people and groups are also for those who come later, so they are put there anew. */
    internal suspend fun renew(picture: String?, r: FileRef?): FileRef? {
        val file = picture?.let { e.files.file(it.substringBefore(':')) }?.takeIf { it.exists() } ?: return null
        return r?.copy(blob = bring(file, ""))
    }

    /** Pictures of people and groups are not part of a chat; only the reference stays. */
    private fun Tx.forgetRows(guid: String) = dropFiles(guid)

    private fun show(id: Long, done: Long, all: Long) = progress.update { it + (id to (done.toFloat() / all.coerceAtLeast(1))) }

    // ---- receiving

    /** A new attachment arrived: fetch it now if the person's settings say so. */
    internal fun offer(id: Long) {
        e.scope.launch {
            val f = e.tx { file(id) } ?: return@launch
            val s = e.settings.value
            val wanted = if (metered() || roaming()) s.autoMobile else s.autoWifi
            // Abroad only what is small loads by itself; the rest waits for a touch, or for the next time at home.
            if (f.kind in wanted && !f.once && (!roaming() || f.kind == FileKind.VOICE)) fetch(id)
        }
    }

    /** What should have loaded by itself but did not: the network went away, or this phone is new. */
    internal suspend fun catchUp() = e.tx { missing(e.now() - 30 * Engine.DAY) }.forEach(::offer)

    /** The service may forget this file as far as this phone is concerned; with [everywhere] it has to. */
    internal fun Tx.letGo(blob: String, everywhere: Boolean = false) {
        if (!Api.BLOB.matches(blob)) return // none, or nonsense from another phone
        put(Held(blob, everywhere))
        after { tell() }
    }

    /** Says it, until the service confirms. */
    internal fun tell() { e.scope.launch { val h = e.tx { held() }; if (h.isNotEmpty()) e.api?.live?.got(h) } }

    /**
     * Gets a file and returns its state: [FileState.READY], or [FileState.ASKED] when the service has it no
     * longer and the other phones of the chat were asked; then it comes by itself. Goes on when the screen closes.
     */
    suspend fun fetch(id: Long): Int = synchronized(loads) {
        loads[id] ?: e.scope.async { try { get(id) } finally { synchronized(loads) { loads.remove(id) } } }.also { loads[id] = it }
    }.await()

    /** The account whose phone is about to send this file again, once one has said that it has it. */
    suspend fun source(id: Long): String? = e.tx { question(id)?.source?.substringBeforeLast('.')?.ifEmpty { null } }

    private suspend fun get(id: Long): Int {
        val f = e.tx { file(id) } ?: return FileState.GONE
        if (f.state == FileState.READY || f.once && f.state == FileState.GONE) return f.state
        // The person's own cloud has it: neither the service nor another phone needs to be asked.
        val up = try { e.attic.find(f.hash) } catch (x: IOException) {
            // It lies there, and there is no way to it now: that is what the person hears, not that nobody has it.
            if (f.blob.isEmpty()) return e.tx { fileState(id, FileState.FAILED); failedBecause(id, LoadTrouble.of(x)); FileState.FAILED }
            null
        }
        if (up != null) {
            val s = slots.withPermit { load(id, up) }
            if (s == FileState.READY || s == FileState.FAILED && f.blob.isEmpty() && whyNow(id) != LoadTrouble.DAMAGED) return s
            if (s == FileState.GONE) e.attic.missed()
        }
        if (e.straight.far(f.size)) return e.straight.want(id)
        if (f.blob.isNotEmpty()) {
            val s = slots.withPermit { load(id) }
            if (s != FileState.GONE) return s
        }
        return e.tx { if (file(id)?.opened != false) FileState.GONE else with(e.finder) { ask(id) }.also { if (it == FileState.GONE) failedBecause(id, LoadTrouble.GONE) } }
    }

    /** Why a file could not be loaded, one of [LoadTrouble]; null while nothing went wrong. */
    fun why(id: Long): kotlinx.coroutines.flow.Flow<String?> = e.dao.kvFlow(LoadTrouble.KEY + id).map { it?.decodeToString() }
    suspend fun whyNow(id: Long): String? = e.tx { kv(LoadTrouble.KEY + id) }?.decodeToString()

    private fun Tx.failedBecause(id: Long, why: String) = put(Kv(LoadTrouble.KEY + id, why.encodeToByteArray()))

    /** Tests: called with the file just downloaded, before it is checked. */
    internal var downloaded: (File) -> Unit = {}

    private suspend fun load(id: Long, up: Shelf.Item? = null): Int {
        val f = e.tx { file(id)?.let { f -> f.copy(path = f.path ?: e.files.newPath(), state = FileState.LOADING).also { update(it) } } } ?: return FileState.GONE
        val state = try {
            val bring: suspend (File) -> Unit = { part -> if (up != null) e.attic.load(up, part) { n -> show(id, n, f.size) } else e.net().download(f.blob, part) { n -> show(id, n, f.size) } }
            if (download(f.ref(), f.path!!, bring)) FileState.READY.also { e.tx { dropKv(LoadTrouble.KEY + id); dropKv(Space.CLEARED + f.hash) } }
            else FileState.FAILED.also { e.tx { failedBecause(id, LoadTrouble.DAMAGED) } }
        } catch (x: CancellationException) {
            throw x
        } catch (x: IOException) {
            if (x is Refused && x.status == 404 || x is ShelfTrouble && x.why == ShelfTrouble.Why.GONE) FileState.GONE else return e.tx {
                // Looked at on another phone of this person meanwhile, which took the half file away: that is no trouble.
                if (file(id)?.opened == true) FileState.GONE
                else { fileState(id, FileState.FAILED); failedBecause(id, LoadTrouble.of(x)); FileState.FAILED }
            }
        } finally {
            progress.update { it - id }
        }
        // Here, forgotten by the service, or not what the sender described: in every case its place there is of no use any more.
        val over = e.tx {
            val now = file(id)
            // The message was deleted meanwhile, or the photo was looked at on another phone of this person: it is not to be seen here either.
            val over = now == null || now.opened
            if (now == null || now.opened) { after { e.files.drop(f.path) }; dropKv(LoadTrouble.KEY + id) }
            else update(now.copy(path = f.path, blob = if (state == FileState.READY && message(f.message)?.mine == true || up != null && state != FileState.READY) f.blob else "", state = if (state == FileState.GONE) FileState.REMOTE else state))
            if (state != FileState.GONE && (up == null || state == FileState.READY)) letGo(f.blob) // not there in the person's own cloud: the service may still have it
            over
        }
        return if (over) FileState.GONE else state
    }

    /** False when the bytes are not those the sender described, twice. */
    private suspend fun download(r: FileRef, path: String, bring: suspend (File) -> Unit = { e.net().download(r.blob, it) {} }): Boolean {
        for (attempt in 0..1) {
            val part = e.files.part(path)
            var had = part.length()
            while (true) {
                try {
                    bring(part)
                    break
                } catch (x: IOException) {
                    // Broken off in the middle: it goes on there by itself, as long as something comes each time.
                    if (x is Refused || x is ShelfTrouble || part.length() <= had) throw x
                    had = part.length()
                    delay(1_000)
                }
            }
            downloaded(part)
            if (withContext(Dispatchers.IO) { e.files.accept(path, r.hash) }) return true
        }
        return false
    }

    /** The picture on the newest card of each person, by its hash; under "" this person's own. What an older card brought and comes late is not shown any more. */
    private val faces = java.util.concurrent.ConcurrentHashMap<String, String>()
    /** This person chose a picture here, or took it away: one that is still coming from another phone of theirs is older. */
    internal fun ownFace() { faces[""] = "here" }

    internal fun fetchAvatar(who: String?, r: FileRef?) { val face = r?.hash.orEmpty(); faces[who.orEmpty()] = face; picture(r) { p ->
        if (faces[who.orEmpty()] != face) { p?.let { after { e.files.drop(it.substringBefore(':')) } }; return@picture }
        with(e.faces) { if (who == null) was(e.need().id, e.need().picture, r?.hash) else was(who, contact(who)?.avatar, r?.hash) }
        if (who == null) with(e) { saveMe(need().copy(picture = p)) } else contact(who)?.let { put(it.copy(avatar = p)) }
        if (who == null) contact(e.need().id)?.let { put(it.copy(avatar = p)) }
    } }

    internal fun fetchGroupPicture(id: String, r: FileRef?) = picture(r) { p ->
        // Another one may have come while this one was on its way.
        val now = kv("picture/$id")?.let { json.decodeFromString(FileRef.serializer(), it.decodeToString()) }
        if (now?.hash == r?.hash) chat(id)?.let { put(it.copy(avatar = p)) }
    }

    private fun picture(r: FileRef?, save: Tx.(String?) -> Unit) {
        e.scope.launch {
            if (r == null) { e.tx { save(null) }; return@launch }
            if (r.size > MAX_PICTURE || r.blob.isEmpty()) return@launch
            repeat(5) {
                e.online.first { it == Online.ON }
                try {
                    val path = e.files.newPath()
                    if (download(r, path)) e.tx { save("$path:${r.key}") }
                    return@launch
                } catch (x: IOException) {
                    if (x is Refused && x.status == 404) return@launch
                    delay(3_000) // the network went away in the middle
                }
            }
        }
    }

    // ---- opening

    fun open(f: FileRow): InputStream = e.files.open(f.path!!, f.key)
    fun seek(f: FileRow): SeekableByteChannel = e.files.seek(f.path!!, f.key)

    /** For pictures stored as "path:key". */
    fun open(picture: String): InputStream = e.files.open(picture.substringBefore(':'), picture.substringAfter(':'))

    /**
     * A view-once photo or video is about to be shown: it is read into memory, then marked as seen, taken off storage and told to
     * the sender, all before the first frame. Ending the app, the lock or a crash after this never gives a second look.
     * Null when it was seen already, also on another phone, or cannot be read.
     */
    suspend fun lookOnce(f: FileRow): ByteArray? {
        val first = e.dao.file(f.id)?.takeIf { it.once && !it.opened && it.state == FileState.READY && it.path != null } ?: return null
        val bytes = withContext(Dispatchers.IO) { runCatching { open(first).use { it.readBytes() } }.getOrNull() } ?: return null
        return e.tx {
            val now = file(f.id)?.takeIf { !it.opened && it.path != null } ?: return@tx null
            update(now.copy(opened = true, path = null, state = FileState.GONE, thumb = null, key = ""))
            after { e.files.drop(now.path) }
            message(now.message)?.takeIf { !it.mine }?.let { m ->
                val group = chat(m.chat)?.takeIf { it.kind == ChatKind.GROUP }?.id
                // With the chat it belongs to: only so do this person's other phones hear it too, and take their copy away.
                with(e) { post(OnceOpened(m.guid), listOf(m.sender), group = group, chat = m.chat) }
            }
            bytes
        }
    }

    /** A photo that may be looked at once: after this, only the note that it existed remains. */
    suspend fun burn(f: FileRow) = e.tx {
        update(f.copy(opened = true, path = null, state = FileState.GONE, thumb = null, key = ""))
        after { e.files.drop(f.path) }
    }

    /** Frees storage: the files go, the messages stay and can get them again from another phone of the chat. */
    /** A file of an own message that has not gone yet, is planned or failed stays: nobody else has it, and it is still to be sent. */
    /** So does a note to oneself while this person has no other phone, and no copy of it in their own cloud: nothing could bring it back. */
    /** Returns how many bytes that gave. */
    /** What lies whole in this person's own cloud goes without any doubt; it is asked first. The rest only because the person said so for these files. */
    suspend fun free(all: List<FileRow>): Long { val sure = e.space.known(all); return sure + e.tx {
        val alone = e.me.value.let { it == null || devices(it.id).none { d -> d.device != it.device } } || with(e.account) { giving() }
        // Nor does a large file that goes only from phone to phone, while nobody of the chat has it yet: they could never get it.
        fun far(f: FileRow, m: Message) = m.mine && e.straight.far(f.size) && with(e.finder) { near(f, true) }.isNotEmpty() && kvStarting(Straight.GOT + m.guid + "/" + f.hash + "/").isEmpty()
        fun only(f: FileRow, m: Message) = m.mine && (m.state == SendState.WAITING || m.state == SendState.FAILED) || far(f, m) || alone && chat(m.chat)?.kind == ChatKind.SELF
        all.mapNotNull { file(it.id) }.filter { it.path != null && message(it.message)?.let { m -> only(it, m) } != true }.onEach { f ->
            update(f.copy(path = null, state = if (f.once) FileState.GONE else FileState.REMOTE)); if (!f.once) put(Kv(Space.CLEARED + f.hash, ByteArray(0))); after { e.files.drop(f.path) } }.sumOf { it.size }
    } }

    internal suspend fun sweep() {
        e.tx {
            dropCleared(); dropGotten(); dropErased(e.now() - Engine.DAY)
            // Versions before 1.3.0 kept what a friend wrote in a deleted chat, but did not bring the chat back.
            if (e.me.value != null) chatless().forEach { id -> with(e.chats) { again(id) }; refresh(id) }
            if (kv(LOOKS) == null) { // small pictures of what was to be seen once, which versions before 1.2.0 kept and put into answers
                put(Kv(LOOKS, ByteArray(0))); dropOnceLooks()
                picturedQuotes().forEach { m -> m.quoted()?.let { q -> if (files(q.id).any { f -> f.once }) update(m.copy(reply = q.copy(thumb = "").text())) } }
            }
        }
        val known = e.tx { (filePaths() + pictures().map { it.substringBefore(':') } + listOfNotNull(e.me.value?.picture?.substringBefore(':')) + Faces.paths(this)).toSet() } + links().values.map { it.substringBefore(':') }
        withContext(Dispatchers.IO) { e.files.sweep(known, System.currentTimeMillis() - Engine.DAY) }
    }

    // ---- pictures of link previews

    /** Encrypts the small picture of a link preview and puts it on the service, for those who get the message. */
    suspend fun linkPicture(width: Int, height: Int, thumb: ByteArray?, write: (OutputStream) -> Unit): FileRef {
        val f = prepare(FileKind.IMAGE, "image/jpeg", width = width, height = height, thumb = thumb, write = write)
        try {
            val blob = bring(e.files.file(f.path!!), "")
            keepLink(f.hash, "${f.path}:${f.key}")
            return f.copy(blob = blob).ref()
        } catch (x: Exception) { e.files.drop(f.path); throw x }
    }

    /** The picture of a link preview as "path:key": kept here, or fetched once. Null while it cannot be had. */
    suspend fun linkPicture(r: FileRef): String? {
        links()[r.hash]?.takeIf { e.files.file(it.substringBefore(':')).exists() }?.let { return it }
        if (r.blob.isEmpty() || r.size > MAX_PICTURE || !Api.BLOB.matches(r.blob)) return null
        val path = e.files.newPath()
        return try {
            if (download(r, path)) "$path:${r.key}".also { keepLink(r.hash, it) } else { e.files.drop(path); null }
        } catch (x: IOException) { e.files.drop(path); null }
    }

    private suspend fun links(): Map<String, String> = e.tx { kv(LINKS) }?.let { runCatching { json.decodeFromString(LINK_MAP, it.decodeToString()) }.getOrNull() }.orEmpty()

    /** The newest few hundred stay; older ones are fetched again when they are looked at. */
    private suspend fun keepLink(hash: String, picture: String) = linkLock.withPermit {
        val all = LinkedHashMap(links()); all.remove(hash); all[hash] = picture
        while (all.size > 300) { val old = all.keys.first(); e.files.drop(all.remove(old)!!.substringBefore(':')) }
        e.tx { put(Kv(LINKS, json.encodeToString(LINK_MAP, all.toMap()).encodeToByteArray())) }
    }
    private val linkLock = Semaphore(1)

    /** A stand-in for an attachment that is still being made. */
    fun making(f: FileRow) = f.hash.startsWith(MAKING)

    private companion object { const val MAX_PICTURE = 2L shl 20; const val MAKING = "making:"; const val AGAIN = 10 * 60_000L; const val LINKS = "links"; const val LOOKS = "onceLooks"
        val LINK_MAP = MapSerializer(String.serializer(), String.serializer()) }
}
