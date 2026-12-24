package app.relay.work

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.relay.R
import app.relay.ai.Models
import app.relay.graph
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Downloads a language model. It goes on when the app is left, waits for the right connection, and starts again where it stopped. */
class ModelWork(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
    override suspend fun doWork(): Result {
        val r = fetchOnly { name, share -> front(name, share) }
        if (r == Result.success()) applicationContext.graph.ready().save { it.copy(aiEngine = inputData.getString(ID).orEmpty()) }
        return r
    }

    internal suspend fun fetchOnly(show: suspend (String, Int) -> Unit = { _, _ -> }): Result {
        val m = Models(applicationContext).find(inputData.getString(ID).orEmpty()) ?: return Result.failure()
        show(m.name, 0)
        return try {
            var last = -1
            Models(applicationContext).fetch(m) { share ->
                val now = (share * 100).toInt()
                if (now != last) { last = now; runBlocking { setProgress(Data.Builder().putFloat(SHARE, share).build()); show(m.name, now) } } // called on a thread of its own
            }
            Result.success()
        } catch (x: CancellationException) { throw x } catch (x: IOException) {
            // Only an answer that says the file is not there means gone; "too many requests" and the like pass.
            if (x.message in GONE) no("gone") else Result.retry()
        } catch (x: IllegalStateException) { no(x.message ?: "gone") }
    }

    private val GONE = setOf("http 401", "http 403", "http 404", "http 410")
    private fun no(why: String) = Result.failure(Data.Builder().putString(WHY, why).build())

    /** A quiet notification keeps the download alive. Android may refuse it in the background: then the work goes on in pieces of ten minutes. */
    private suspend fun front(name: String, share: Int) {
        val n = NotificationCompat.Builder(applicationContext, CHANNEL).setSmallIcon(R.drawable.mark).setColor(Notifier.COLOR).setContentTitle("Downloading the assistant's model").setContentText("$name, $share %")
            .setProgress(100, share, false).setOngoing(true).setOnlyAlertOnce(true).setSilent(true).setContentIntent(applicationContext.graph.notifier.open("home"))
            .addAction(0, "Stop", WorkManager.getInstance(applicationContext).createCancelPendingIntent(id)).build()
        try { setForeground(if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(Notifier.MODEL, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else ForegroundInfo(Notifier.MODEL, n)) }
        catch (x: CancellationException) { throw x } catch (_: IllegalStateException) { } catch (_: SecurityException) { }
    }

    /** How far it is. [share] is null while it does not run. */
    class State(val id: String, val share: Float?, val waits: Boolean, val over: Boolean, val why: String?)

    companion object {
        private const val NAME = "model"; private const val ID = "id"; private const val SHARE = "share"; private const val WHY = "why"; private const val CHANNEL = "downloads"

        fun start(c: Context, id: String, anyNet: Boolean) {
            c.getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW).apply { description = "The assistant's language model, when you download one"; setShowBadge(false) })
            WorkManager.getInstance(c).enqueueUniqueWork(NAME, ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<ModelWork>().setInputData(Data.Builder().putString(ID, id).build()).addTag("$ID:$id")
                .setConstraints(Constraints(requiredNetworkType = if (anyNet) NetworkType.CONNECTED else NetworkType.UNMETERED)).setBackoffCriteria(BackoffPolicy.LINEAR, 15, TimeUnit.SECONDS).build())
        }

        fun stop(c: Context) { runCatching { WorkManager.getInstance(c).cancelUniqueWork(NAME) } }

        fun follow(c: Context): Flow<State?> = (runCatching { WorkManager.getInstance(c) }.getOrNull() ?: return flowOf(null)).getWorkInfosForUniqueWorkFlow(NAME).map { all ->
            all.lastOrNull()?.let { w -> State(w.tags.firstOrNull { it.startsWith("$ID:") }?.substringAfter(':').orEmpty(), w.progress.getFloat(SHARE, -1f).takeIf { it >= 0 && w.state == WorkInfo.State.RUNNING }, w.state == WorkInfo.State.ENQUEUED, w.state.isFinished, w.outputData.getString(WHY)) }
        }
    }
}
