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
import app.relay.graph
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/** An encrypted backup file in a folder the person chose: on the phone, a card, or any cloud app that offers folders. */
object Backups {
    private const val KEEP = 3

    fun plan(c: Context) = WorkManager.getInstance(c).enqueueUniquePeriodicWork("backup", ExistingPeriodicWorkPolicy.KEEP,
        PeriodicWorkRequestBuilder<Daily>(1, TimeUnit.DAYS).setConstraints(Constraints(requiresBatteryNotLow = true, requiresStorageNotLow = true)).build())

    fun name(now: Long): String = "backup-" + DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm").withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(now)) + ".relaybackup"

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
            e.save { it.copy(backupError = if (x is SecurityException) "folder" else "write") }
            throw IOException(x)
        }
    }

    /** This app's own backup files in the folder, newest first. */
    private fun old(c: Context, tree: Uri): List<Uri> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val all = ArrayList<Pair<String, String>>()
        c.contentResolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { while (it.moveToNext()) all += it.getString(0) to it.getString(1).orEmpty() }
        return all.filter { it.second.matches(Regex("""backup-\d{4}-\d\d-\d\d-\d{4}\.relaybackup(\.bin)?""")) }.sortedByDescending { it.second }.map { DocumentsContract.buildDocumentUriUsingTree(tree, it.first) }
    }

    class Daily(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
        override suspend fun doWork(): Result {
            val e = applicationContext.graph.ready()
            if (e.me.value == null || e.settings.value.backupFolder.isEmpty() || e.account.recoveryKey() == null) return Result.success()
            return try { run(applicationContext, e); Result.success() } catch (_: IOException) { if (runAttemptCount < 3) Result.retry() else Result.failure() }
        }
    }
}

/** "Remind me about this message." Kept in the encrypted database; the alarm itself knows nothing. */
object Reminders {
    suspend fun plan(c: Context, e: Engine) {
        val next = e.tx { nextReminder() }
        val w = WorkManager.getInstance(c)
        if (next == null) w.cancelUniqueWork("remind")
        else w.enqueueUniqueWork("remind", ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<Due>().setInitialDelay((next - System.currentTimeMillis()).coerceAtLeast(0), TimeUnit.MILLISECONDS).build())
    }

    class Due(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
        override suspend fun doWork(): Result {
            val g = applicationContext.graph
            val e = g.ready()
            val hide = e.settings.value.preview == app.relay.core.Preview.NOTHING
            val due = e.tx { dueReminders(System.currentTimeMillis()).onEach { put(it.copy(done = true)) } }
            due.forEach { r -> g.notifier.show("m-${r.id}", g.notifier.base(Notifier.REMIND, "Reminder", if (hide) "" else r.text, r.chat)) }
            // Planned again from outside this job, which would otherwise replace itself.
            e.tx { nextReminder() }?.let { next ->
                WorkManager.getInstance(applicationContext).enqueueUniqueWork("remind", ExistingWorkPolicy.APPEND_OR_REPLACE, OneTimeWorkRequestBuilder<Due>().setInitialDelay((next - System.currentTimeMillis()).coerceAtLeast(0), TimeUnit.MILLISECONDS).build())
            }
            return Result.success()
        }
    }
}
