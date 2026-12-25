package app.relay.core

import android.os.SystemClock
import androidx.paging.PagingSource
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import com.google.crypto.tink.subtle.AesGcmJce
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

object VaultKind { const val NOTE = 0; const val PHOTO = 1; const val VIDEO = 2; const val DOCUMENT = 3 }

@Entity(indices = [Index("folder")])
data class VaultItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val kind: Int, val folder: Long = 0, val title: String = "", val body: String = "",
    val mime: String = "", val size: Long = 0, val path: String? = null, val key: String = "", val width: Int = 0, val height: Int = 0, val millis: Long = 0,
    val thumb: ByteArray? = null, val pinned: Boolean = false, val createdAt: Long, val changedAt: Long,
) {
    override fun equals(other: Any?) = other is VaultItem && other.id == id && other.changedAt == changedAt && other.folder == folder && other.pinned == pinned
    override fun hashCode() = id.hashCode()
}

@Entity data class VaultFolder(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String)

@androidx.room.Dao
interface VaultDao {
    @Query("SELECT * FROM VaultItem WHERE (:folder=0 OR folder=:folder) AND (:kind<0 OR kind=:kind) AND (:text='' OR title LIKE '%' || :text || '%' OR body LIKE '%' || :text || '%') ORDER BY pinned DESC, changedAt DESC")
    fun items(folder: Long, kind: Int, text: String): Flow<List<VaultItem>>
    /** The same a page at a time, rows before pictures. [top] leaves out what is in folders; for [kind] photos, videos come too. */
    @Query("SELECT * FROM VaultItem WHERE (:folder=0 OR folder=:folder) AND (:top=0 OR folder=0) AND (:kind<0 OR kind=:kind OR (:kind=1 AND kind=2)) AND (:text='' OR title LIKE '%' || :text || '%' OR body LIKE '%' || :text || '%') ORDER BY kind IN (1,2), pinned DESC, changedAt DESC, id DESC")
    fun paged(folder: Long, top: Boolean, kind: Int, text: String): PagingSource<Int, VaultItem>
    /** Says something after every change of the items. */
    @Query("SELECT COUNT(*) FROM VaultItem") fun changes(): Flow<Int>
    @Query("SELECT path FROM VaultItem WHERE path IS NOT NULL") suspend fun paths(): List<String>
    @Query("SELECT * FROM VaultItem WHERE id=:id") suspend fun item(id: Long): VaultItem?
    @Query("SELECT * FROM VaultItem WHERE id=:id") fun itemFlow(id: Long): Flow<VaultItem?>
    @Insert suspend fun add(x: VaultItem): Long
    @Update suspend fun update(x: VaultItem)
    @Query("DELETE FROM VaultItem WHERE id=:id") suspend fun drop(id: Long)
    @Query("SELECT * FROM VaultFolder ORDER BY name COLLATE NOCASE") fun folders(): Flow<List<VaultFolder>>
    @Insert suspend fun add(x: VaultFolder): Long
    @Update suspend fun update(x: VaultFolder)
    @Query("DELETE FROM VaultFolder WHERE id=:id") suspend fun dropFolder(id: Long)
    @Query("UPDATE VaultItem SET folder=0 WHERE folder=:id") suspend fun emptyFolder(id: Long)
}

@Database(version = 1, exportSchema = true, entities = [VaultItem::class, VaultFolder::class])
abstract class VaultDb : RoomDatabase() { abstract fun dao(): VaultDao }

/** Makes each guess of a PIN slow, and impossible away from this phone's security chip. */
internal fun stretch(secrets: Secrets, pin: String, salt: ByteArray): ByteArray {
    val spec = PBEKeySpec(pin.toCharArray(), salt, 210_000, 256)
    try { return secrets.mac(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded) } finally { spec.clearPassword() }
}

/**
 * Wrong tries: four are free, then each costs 30 seconds, doubling up to about an hour. Counted with the clock that runs since the
 * phone was switched on, which nobody can set. After a restart the wait runs from the start again, so that does not help either.
 */
@Serializable internal data class Tries(val fails: Int = 0, val at: Long = 0, val wait: Long = 0) {
    fun left(now: Long) = (if (now >= at) at + wait - now else wait - now).coerceIn(0, wait)
    fun another(now: Long) = Tries(fails + 1, now, if (fails < 4) 0L else 30_000L shl (fails - 4).coerceAtMost(7))
}

/**
 * A second, separately encrypted store behind its own PIN. Its key exists only while it is open:
 * it is made from the PIN and a secret inside the phone's security chip, so a copy of the
 * files is useless without this very phone, and guessing on the phone gets slower and slower.
 *
 * There are always two spaces. The second one is empty and its PIN unknown until the person sets one, so the
 * files do not tell whether it is in use. (Their size may: see SECURITY_ARCHITECTURE.md.)
 */
class Vault(private val dir: File, private val secrets: Secrets, private val build: (name: String, key: ByteArray) -> VaultDb,
    private val dropDb: (name: String) -> Unit, private val now: () -> Long = SystemClock::elapsedRealtime) {

    @Serializable private data class Slot(val salt: String, val box: String)
    @Serializable private data class Head(val slots: List<Slot>, val tries: Tries = Tries())

    enum class State { NONE, LOCKED, OPEN }

    class Space internal constructor(val dao: VaultDao, val files: Files, internal val db: VaultDb, internal val slot: Int, internal val key: ByteArray)

    private val lock = Mutex()
    private val importing = AtomicInteger()
    private val file = File(dir, "head")
    val state = MutableStateFlow(if (file.exists()) State.LOCKED else State.NONE)
    var space: Space? = null
        private set

    sealed interface Answer { data object Open : Answer; data class Wrong(val waitMillis: Long) : Answer }

    private fun head() = json.decodeFromString(Head.serializer(), file.readText())
    private fun save(h: Head) {
        val t = File(dir, "head.new")
        t.writeText(json.encodeToString(Head.serializer(), h))
        check(t.renameTo(file) || file.delete() && t.renameTo(file)) { "cannot save" }
    }

    suspend fun create(pin: String) = work {
        check(!file.exists()) { "exists" }
        require(good(pin)) { "short_pin" }
        dir.mkdirs()
        val mine = randomBytes(1)[0].toInt() and 1 // which of the two is in use is nobody's business
        save(Head(List(2) { if (it == mine) slot(pin, randomBytes(32)) else slot(randomBytes(24).b64(), randomBytes(32)) }))
        open(pin)
    }

    suspend fun unlock(pin: String): Answer = work {
        val h = head()
        h.tries.left(now()).let { if (it > 0) return@work Answer.Wrong(it) }
        // Counted before trying, so that switching the phone off does not give a free guess.
        val tries = h.tries.another(now())
        save(h.copy(tries = tries))
        if (open(pin)) { save(h.copy(tries = Tries())); Answer.Open } else Answer.Wrong(tries.wait)
    }

    /** With a key that only a fingerprint or face could release. */
    suspend fun unlock(slot: Int, key: ByteArray) = work { enter(slot, key) }

    /** For the fingerprint option; only while the vault is open. */
    fun key(): Pair<Int, ByteArray>? = space?.let { it.slot to it.key.copyOf() }

    suspend fun close() = work { shut() }

    suspend fun changePin(old: String, new: String): Boolean = work {
        val s = space ?: return@work false
        require(good(new)) { "short_pin" }
        val h = head()
        if (find(h, old)?.first != s.slot) return@work false
        check(find(h, new).let { it == null || it.first == s.slot }) { "pin_taken" }
        save(h.copy(slots = h.slots.mapIndexed { i, x -> if (i == s.slot) slot(new, s.key) else x }))
        true
    }

    /** Gives the other space a PIN. Whatever was in it is lost, because its old key is. */
    suspend fun setDecoy(pin: String) = work {
        val s = checkNotNull(space)
        require(good(pin)) { "short_pin" }
        val h = head()
        check(find(h, pin) == null) { "pin_taken" }
        val other = 1 - s.slot
        erase(other)
        save(h.copy(slots = h.slots.mapIndexed { i, x -> if (i == other) slot(pin, randomBytes(32)) else x }))
    }

    /** Deletes the keys first: from that moment the content is unreadable, whatever remains on the storage. */
    suspend fun destroy() = work {
        shut()
        file.delete()
        erase(0)
        erase(1)
        dir.deleteRecursively()
        state.value = State.NONE
    }

    // ---- content

    suspend fun addFile(kind: Int, title: String, mime: String, folder: Long = 0, width: Int = 0, height: Int = 0, millis: Long = 0, thumb: ByteArray? = null, write: (OutputStream) -> Unit): Long = withContext(Dispatchers.IO) {
        importing.incrementAndGet() // before the space is read: no sweep takes this import's .part
        try {
        val s = checkNotNull(space)
        val f = s.files.store(write)
        try {
            val day = System.currentTimeMillis()
            s.dao.add(VaultItem(kind = kind, folder = folder, title = title, mime = mime, size = f.size, path = f.path, key = f.key, width = width, height = height, millis = millis, thumb = thumb, createdAt = day, changedAt = day))
        } catch (x: Exception) {
            s.files.drop(f.path)
            throw x
        }
        } finally { importing.decrementAndGet() }
    }

    fun open(x: VaultItem): InputStream = checkNotNull(space).files.open(x.path!!, x.key)

    suspend fun delete(x: VaultItem) = withContext(Dispatchers.IO) {
        val s = checkNotNull(space)
        s.dao.drop(x.id) // the key goes with the row
        s.files.drop(x.path)
    }

    // ---- inside

    private suspend fun <T> work(block: suspend () -> T): T = withContext(Dispatchers.IO) { lock.withLock { block() } }

    private fun good(pin: String) = pin.length in 4..64

    private fun lockKey(pin: String, salt: ByteArray): AesGcmJce {
        return AesGcmJce(stretch(secrets, pin, salt))
    }

    private fun slot(pin: String, key: ByteArray): Slot { val salt = randomBytes(16); return Slot(salt.b64(), lockKey(pin, salt).encrypt(key, salt).b64()) }

    /** Always tries both, so the time taken says nothing either. */
    private fun find(h: Head, pin: String): Pair<Int, ByteArray>? =
        h.slots.mapIndexed { i, s -> val salt = s.salt.unb64(); runCatching { i to lockKey(pin, salt).decrypt(s.box.unb64(), salt) }.getOrNull() }.firstNotNullOfOrNull { it }

    private suspend fun open(pin: String): Boolean = find(head(), pin)?.let { (i, key) -> enter(i, key); true } ?: false

    private suspend fun enter(slot: Int, key: ByteArray) {
        shut()
        val db = build("vault$slot", key)
        db.openHelper.writableDatabase // a wrong key fails here
        val files = Files(File(dir, "files$slot"))
        runCatching { sweep(db.dao(), files.dir) } // tidying never keeps the vault shut
        space = Space(db.dao(), files, db, slot, key)
        state.value = State.OPEN
    }

    /**
     * Android can end the app between writing a file and adding its row; nothing would ever remove it. A file without a row
     * goes once it is ten minutes old, so an import running now is not hit. A half-written one goes at once if none runs.
     */
    private suspend fun sweep(dao: VaultDao, folder: File) {
        val used = dao.paths().toHashSet()
        // A list that is empty while files lie there was lost, not emptied: they are all that is left, and are not tidied away.
        val lost = used.isEmpty()
        val old = System.currentTimeMillis() - 10 * 60_000L
        folder.listFiles()?.forEach { f ->
            val left = if (f.name.endsWith(".part")) importing.get() == 0 || f.lastModified() < old else !lost && f.name !in used && f.lastModified() < old
            if (left) f.delete()
        }
    }

    private fun shut() {
        space?.let { it.db.close(); it.key.fill(0) }
        space = null
        if (file.exists()) state.value = State.LOCKED
    }

    private fun erase(slot: Int) {
        dropDb("vault$slot")
        File(dir, "files$slot").deleteRecursively()
    }

}
