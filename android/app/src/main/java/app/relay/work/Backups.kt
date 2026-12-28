package app.relay.work

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.relay.core.Attic
import app.relay.core.Engine
import app.relay.core.Settings
import app.relay.core.Trouble
import app.relay.graph
import app.relay.ui.backupTrouble
import app.relay.ui.whole
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/** An encrypted backup file in a folder the person chose: on the phone, a card, or any cloud app that offers folders. */
object Backups {
    private const val KEEP = 3

    /** Where the folder chooser opens: Android refuses the top folder itself, and offers it first. */
    val start: Uri = android.provider.DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Documents")

    fun plan(c: Context) = WorkManager.getInstance(c).enqueueUniquePeriodicWork("backup", ExistingPeriodicWorkPolicy.KEEP,
        PeriodicWorkRequestBuilder<Daily>(1, TimeUnit.DAYS).setConstraints(Constraints(requiresBatteryNotLow = true, requiresStorageNotLow = true)).build())

    fun name(now: Long): String = "backup-" + DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm").withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(now)) + "." + app.relay.BuildConfig.SCHEME

    /** Writes a new file first and removes old ones only when it is complete. */
    suspend fun run(c: Context, e: Engine) {
        val s = e.settings.value
        val tree = Uri.parse(s.backupFolder)
        try {
            keep(Folder(c, tree), name(System.currentTimeMillis())) { out -> e.account.backup(out, s.backupMedia) }
            e.save { it.copy(backupLast = System.currentTimeMillis(), backupError = "") }
        } catch (x: Exception) {
            if (x is kotlinx.coroutines.CancellationException) throw x
            app.relay.core.Diary.note(app.relay.core.Diary.Kind.BACKUP_FAILED, x)
            e.save { it.copy(backupError = if (x is SecurityException || x is IllegalArgumentException) "folder" else if (Trouble.of(x) == Trouble.FULL) "full" else "write") }
            throw IOException(x)
        }
    }

    /** What is wrong with the backups of a person who has a recovery key. Null: they run. */
    enum class Health { NONE, FOLDER, LATE, /** In the person's Drive: they must allow it again, it is full, or somebody tried too many codes. */ ASK, FULL, CODE }

    fun health(s: Settings, keyed: Boolean, now: Long): Health? = when {
        s.attic -> when { // a copy in the cloud is enough; a folder beside it only speaks up when it refuses
            s.atticError == Attic.ASK -> Health.ASK
            s.atticError == Attic.FULL -> Health.FULL
            s.atticError == Attic.CODE -> Health.CODE
            if (s.atticLast == 0L) s.atticError.isNotEmpty() else older(s.atticLast, now, LATE) -> Health.LATE
            else -> if (s.backupError == "folder") Health.FOLDER else null
        }
        !keyed -> null // "Make a recovery key" is its own reminder
        s.backupFolder.isEmpty() || s.backupLast == 0L -> if (s.backupError == "folder") Health.FOLDER else Health.NONE // until the first file exists
        s.backupError == "folder" -> Health.FOLDER
        older(s.backupLast, now, LATE) -> Health.LATE
        else -> null
    }

    const val LATE = 3 * Engine.DAY

    /** Blomp may close a free account nobody has signed in to for a year, and does not say whether this app counts. Ten months after the last time the person is told. */
    fun closes(s: Settings, now: Long) = s.attic && s.atticPlace == Way.BLOMP && s.atticSeen > 0 && older(s.atticSeen, now, 304 * Engine.DAY)

    /** One quiet notification about it, and the next one not before two weeks are over. */
    suspend fun closing(c: Context, e: Engine) {
        val now = System.currentTimeMillis(); val s = e.settings.value
        if (!closes(s, now) || !older(s.atticNudged, now, 14 * Engine.DAY)) return
        c.graph.notifier.let { it.show("closing", it.closing()) }
        e.save { it.copy(atticNudged = now) }
    }

    /** Longer ago than [than]. A time still to come was written while this phone's clock was wrong: it says nothing, and must not keep every warning quiet until that day. */
    fun older(last: Long, now: Long, than: Long) = now - last !in -Engine.DAY..than

    /** When the last copy was made that somebody relies on. */
    fun last(s: Settings) = if (s.attic) s.atticLast else s.backupLast

    /** One quiet notification when backups have stopped: once, until a backup works again. */
    suspend fun warn(c: Context, e: Engine) {
        val s = e.settings.value
        val h = health(s, e.account.recoveryKey() != null, System.currentTimeMillis()) ?: return
        if (h == Health.NONE || s.backupWarned > last(s)) return
        val (title, text) = backupTrouble(h, last(s), s.atticPlace)
        c.graph.notifier.let { it.show("backup", it.backup(title, text)) }
        e.save { it.copy(backupWarned = System.currentTimeMillis()) }
    }

    /** One copy in a file the person chose: when it fails half-way, the cut file goes again, so it is never taken for a whole one. */
    suspend fun single(c: Context, u: Uri, write: suspend (java.io.OutputStream) -> Unit) = whole(c, u, write)

    /** The folder of the backups, as far as they need it. A stand-in in the tests. */
    interface Shelf {
        /** Name to the file's own id. */
        fun list(): Map<String, String>
        /** The id of a new empty file, or null. */
        fun create(name: String): String?
        fun write(id: String): java.io.OutputStream?
        /** The id under the new name, or null where the folder cannot rename. */
        fun rename(id: String, name: String): String?
        fun delete(id: String)
    }

    private class Folder(private val c: Context, private val tree: Uri) : Shelf {
        private val r = c.contentResolver
        private fun uri(id: String) = DocumentsContract.buildDocumentUriUsingTree(tree, id)
        override fun list(): Map<String, String> {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val all = HashMap<String, String>()
            r.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { while (it.moveToNext()) all[it.getString(1).orEmpty()] = it.getString(0) }
            return all
        }
        override fun create(name: String) = DocumentsContract.createDocument(r, uri(DocumentsContract.getTreeDocumentId(tree)), "application/octet-stream", name)?.let(DocumentsContract::getDocumentId)
        override fun write(id: String) = r.openOutputStream(uri(id), "w")
        override fun rename(id: String, name: String) = runCatching { DocumentsContract.renameDocument(r, uri(id), name) }.getOrNull()?.let(DocumentsContract::getDocumentId)
        override fun delete(id: String) { runCatching { DocumentsContract.deleteDocument(r, uri(id)) } }
    }

    private val DONE = Regex("""backup-\d{4}-\d\d-\d\d-\d{4}\.(${Regex.escape(app.relay.BuildConfig.SCHEME)}|relaybackup)(\.bin)?""")
    private val UNFINISHED = Regex("""backup-\d{4}-\d\d-\d\d-\d{4}\.${Regex.escape(app.relay.BuildConfig.SCHEME)}\.part.*""")

    /**
     * A backup is written under a name that marks it unfinished and gets its own name only when whole: one that Android ended
     * half-way never counts among the [KEEP] kept and goes at the next run. Older ones go only after a new one is complete.
     */
    internal suspend fun keep(shelf: Shelf, name: String, write: suspend (java.io.OutputStream) -> Unit) {
        shelf.list().filterKeys { UNFINISHED.matches(it) }.values.forEach(shelf::delete)
        val id = shelf.create("$name.part") ?: throw IOException("no file")
        val done = try {
            (shelf.write(id) ?: throw IOException("no file")).use { write(it) }
            shelf.rename(id, name) ?: run { // a folder that cannot rename: the same once more under the final name
                shelf.delete(id)
                val again = shelf.create(name) ?: throw IOException("no file")
                try { (shelf.write(again) ?: throw IOException("no file")).use { write(it) } } catch (x: Exception) { shelf.delete(again); throw x }
                again
            }
        } catch (x: Exception) {
            shelf.delete(id)
            throw x
        }
        shelf.list().filterKeys { DONE.matches(it) }.toSortedMap(compareByDescending { it }).values.filter { it != done }.drop(KEEP - 1).forEach(shelf::delete)
    }

    class Daily(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
        override suspend fun doWork(): Result {
            val e = applicationContext.graph.ready()
            if (e.me.value == null || e.settings.value.backupFolder.isEmpty() || e.account.recoveryKey() == null) return Result.success()
            return try { run(applicationContext, e); Result.success() } catch (_: IOException) { if (runAttemptCount < 3) Result.retry() else Result.failure() } finally { warn(applicationContext, e) }
        }
    }
}
