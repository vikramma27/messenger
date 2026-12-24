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
import app.relay.core.Engine
import app.relay.core.Settings
import app.relay.core.Trouble
import app.relay.graph
import app.relay.ui.backupTrouble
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
            val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val name = name(System.currentTimeMillis())
            val file = DocumentsContract.createDocument(c.contentResolver, folder, "application/octet-stream", name) ?: throw IOException("no file")
            try {
                (c.contentResolver.openOutputStream(file, "w") ?: throw IOException("no file")).use { e.account.backup(it, s.backupMedia) }
            } catch (x: Exception) {
                runCatching { DocumentsContract.deleteDocument(c.contentResolver, file) }
                throw x
            }
            old(c, tree).drop(KEEP).forEach { runCatching { DocumentsContract.deleteDocument(c.contentResolver, it) } }
            e.save { it.copy(backupLast = System.currentTimeMillis(), backupError = "") }
        } catch (x: Exception) {
            if (x is kotlinx.coroutines.CancellationException) throw x
            app.relay.core.Diary.note(app.relay.core.Diary.Kind.BACKUP_FAILED, x)
            e.save { it.copy(backupError = if (x is SecurityException || x is IllegalArgumentException) "folder" else if (Trouble.of(x) == Trouble.FULL) "full" else "write") }
            throw IOException(x)
        }
    }

    /** What is wrong with the backups of a person who has a recovery key. Null: they run. */
    enum class Health { NONE, FOLDER, LATE }

    fun health(s: Settings, keyed: Boolean, now: Long): Health? = when {
        !keyed -> null // "Make a recovery key" is its own reminder
        s.backupFolder.isEmpty() || s.backupLast == 0L -> if (s.backupError == "folder") Health.FOLDER else Health.NONE // until the first file exists
        s.backupError == "folder" -> Health.FOLDER
        now - s.backupLast > LATE -> Health.LATE
        else -> null
    }

    const val LATE = 3 * Engine.DAY

    /** One quiet notification when backups have stopped: once, until a backup works again. */
    suspend fun warn(c: Context, e: Engine) {
        val s = e.settings.value
        val h = health(s, e.account.recoveryKey() != null, System.currentTimeMillis()) ?: return
        if (h == Health.NONE || s.backupWarned > s.backupLast) return
        val (title, text) = backupTrouble(h, s.backupLast)
        c.graph.notifier.let { it.show("backup", it.base(app.relay.work.Notifier.QUIET, title, text)) }
        e.save { it.copy(backupWarned = System.currentTimeMillis()) }
    }

    /** This app's own backup files in the folder, newest first. */
    private fun old(c: Context, tree: Uri): List<Uri> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val all = ArrayList<Pair<String, String>>()
        c.contentResolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { while (it.moveToNext()) all += it.getString(0) to it.getString(1).orEmpty() }
        return all.filter { it.second.matches(Regex("""backup-\d{4}-\d\d-\d\d-\d{4}\.(${Regex.escape(app.relay.BuildConfig.SCHEME)}|relaybackup)(\.bin)?""")) }.sortedByDescending { it.second }.map { DocumentsContract.buildDocumentUriUsingTree(tree, it.first) }
    }

    class Daily(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
        override suspend fun doWork(): Result {
            val e = applicationContext.graph.ready()
            if (e.me.value == null || e.settings.value.backupFolder.isEmpty() || e.account.recoveryKey() == null) return Result.success()
            return try { run(applicationContext, e); Result.success() } catch (_: IOException) { if (runAttemptCount < 3) Result.retry() else Result.failure() } finally { warn(applicationContext, e) }
        }
    }
}
