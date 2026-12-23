package app.relay.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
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

/** Attachments: encrypt, upload, download, open, forget. Everything resumes where it stopped. */
class Media internal constructor(private val e: Engine) {
    /** Share of a transfer that is done, by row id. */
    val progress = MutableStateFlow<Map<Long, Float>>(emptyMap())

    /** Set by the app: true on mobile data or a metered network. */
    @Volatile var metered: () -> Boolean = { false }

    private val uploads = Channel<Unit>(Channel.CONFLATED)
    private val slots = Semaphore(3)

    internal fun start() { e.scope.launch { for (x in uploads) uploadAll() } }

    fun resume() { uploads.trySend(Unit) }

    // ---- sending

    /** Encrypts a new attachment. The row belongs to no message yet: pass it to [Chats.send]. */
    suspend fun prepare(
        kind: Int, mime: String, name: String = "", width: Int = 0, height: Int = 0, millis: Long = 0, wave: String = "",
        thumb: ByteArray? = null, once: Boolean = false, write: (OutputStream) -> Unit,
    ): FileRow = withContext(Dispatchers.IO) {
        val s = e.files.store(write)
        FileRow(message = "", kind = kind, mime = mime, size = s.size, name = name, width = width, height = height, millis = millis, wave = wave, thumb = thumb,
            key = s.key, hash = s.hash, path = s.path, once = once)
    }

    /** The same encrypted bytes under a new name, so that deleting one message leaves the other alone. */
    suspend fun copy(f: FileRow): FileRow = withContext(Dispatchers.IO) {
        val path = e.files.newPath()
        e.files.file(f.path!!).copyTo(e.files.file(path))
        f.copy(id = 0, message = "", path = path, blob = "")
    }

    private suspend fun uploadAll() {
        while (true) {
            val row = e.tx { nextUpload() } ?: return
            try {
                upload(row)
            } catch (x: CancellationException) {
                throw x
            } catch (x: Refused) {
                if (x.status == 401 || x.status == 403 || x.status >= 500 && x.status != 507) return // later
                e.tx { failed(row.guid); update(row.copy(nextAt = Outbox.NEVER)); message(row.guid)?.let { refresh(it.chat) } }
            } catch (x: IOException) {
                return // no network: the next connection continues
            }
        }
    }

    private suspend fun upload(row: Outbox) {
        for (f in e.tx { files(row.guid) }) {
            var blob = f.blob
            val file = e.files.file(f.path ?: continue)
            for (attempt in 0..1) {
                if (blob.isEmpty()) {
                    blob = e.net().createBlob(file.length())
                    e.tx { update(f.copy(blob = blob)) } // remembered first, so an interrupted upload goes on
                }
                try {
                    e.net().upload(blob, file) { n -> show(f.id, n, file.length()) }
                    break
                } catch (x: Refused) {
                    if (x.status != 404 || attempt == 1) throw x
                    blob = "" // the server has forgotten it meanwhile
                } finally {
                    progress.update { it - f.id }
                }
            }
        }
        e.tx {
            val refs = files(row.guid).associateBy { it.hash }
            fun FileRef.sent() = copy(blob = refs.getValue(hash).blob)
            val p = json.decodeFromString(Packet.serializer(), row.packet)
            val body = when (val b = p.body) {
                is Text -> b.copy(files = b.files.map { it.sent() })
                is StoryPost -> b.copy(file = b.file?.sent())
                is GroupState -> b.copy(avatar = b.avatar?.sent()).also { put(Kv("picture/${p.group}", json.encodeToString(FileRef.serializer(), it.avatar!!).encodeToByteArray())); forgetRows(row.guid) }
                is ProfileCard -> b.copy(avatar = b.avatar?.sent()).also { with(e) { saveMe(need().copy(avatar = it.avatar)) }; forgetRows(row.guid) }
                else -> b
            }
            outboxRow(row.id)?.let { update(it.copy(packet = json.encodeToString(Packet.serializer(), p.copy(body = body)), ready = true, nextAt = 0)) }
            after { e.wakeSender() }
        }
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
            if (f.kind in (if (metered()) s.autoMobile else s.autoWifi) && !f.once) fetch(id)
        }
    }

    /** True when the file is on this phone afterwards. */
    suspend fun fetch(id: Long): Boolean = slots.withPermit {
        val f = e.tx { file(id)?.takeIf { it.state != FileState.READY && it.state != FileState.GONE }?.also { fileState(id, FileState.LOADING) } }
            ?: return@withPermit e.tx { file(id)?.state == FileState.READY }
        val path = f.path ?: e.files.newPath().also { p -> e.tx { update(f.copy(path = p, state = FileState.LOADING)) } }
        val state = try {
            download(f.ref(), path) { n -> show(id, n, f.size) }
        } catch (x: CancellationException) {
            throw x
        } catch (x: IOException) {
            if (x is Refused && x.status == 404) FileState.GONE else FileState.FAILED
        } finally {
            progress.update { it - id }
        }
        e.tx { fileState(id, state) }
        state == FileState.READY
    }

    private suspend fun download(r: FileRef, path: String, progress: (Long) -> Unit = {}): Int {
        for (attempt in 0..1) {
            e.net().download(r.blob, e.files.part(path), progress)
            if (withContext(Dispatchers.IO) { e.files.accept(path, r.hash) }) return FileState.READY
        }
        return FileState.FAILED // twice the wrong bytes: not a transmission error
    }

    internal fun fetchAvatar(who: String?, r: FileRef?) = picture(r) { p ->
        if (who == null) with(e) { saveMe(need().copy(picture = p)) } else contact(who)?.let { put(it.copy(avatar = p)) }
        if (who == null) contact(e.need().id)?.let { put(it.copy(avatar = p)) }
    }

    internal fun fetchGroupPicture(id: String, r: FileRef?) = picture(r) { p ->
        chat(id)?.let { put(it.copy(avatar = p)) }
        if (r == null) dropKv("picture/$id") else put(Kv("picture/$id", json.encodeToString(FileRef.serializer(), r).encodeToByteArray()))
    }

    private fun picture(r: FileRef?, save: Tx.(String?) -> Unit) {
        e.scope.launch {
            if (r == null) { e.tx { save(null) }; return@launch }
            if (r.size > MAX_PICTURE || r.blob.isEmpty()) return@launch
            e.attempt {
                val path = e.files.newPath()
                if (download(r, path) == FileState.READY) e.tx { save("$path:${r.key}") }
            }
        }
    }

    // ---- opening

    fun open(f: FileRow): InputStream = e.files.open(f.path!!, f.key)
    fun seek(f: FileRow): SeekableByteChannel = e.files.seek(f.path!!, f.key)

    /** For pictures stored as "path:key". */
    fun open(picture: String): InputStream = e.files.open(picture.substringBefore(':'), picture.substringAfter(':'))

    /** A photo that may be looked at once: after this, only the note that it existed remains. */
    suspend fun burn(f: FileRow) = e.tx {
        update(f.copy(opened = true, path = null, state = FileState.GONE, thumb = null, key = ""))
        after { e.files.drop(f.path) }
    }

    /** Frees storage: the files go, the messages stay and can fetch them again while the server has them. */
    suspend fun free(all: List<FileRow>) = e.tx {
        all.filter { it.path != null }.forEach { f -> update(f.copy(path = null, state = if (f.blob.isEmpty()) FileState.GONE else FileState.REMOTE)); after { e.files.drop(f.path) } }
    }

    internal suspend fun sweep() {
        val known = e.tx { (filePaths() + pictures().map { it.substringBefore(':') } + listOfNotNull(e.me.value?.picture?.substringBefore(':'))).toSet() }
        withContext(Dispatchers.IO) { e.files.sweep(known, System.currentTimeMillis() - Engine.DAY) }
    }

    private companion object { const val MAX_PICTURE = 2L shl 20 }
}
