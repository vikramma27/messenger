package app.relay.work

import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.net.ConnectivityManager
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.relay.R
import app.relay.core.Diary
import app.relay.core.Engine
import app.relay.core.Shelf
import app.relay.core.ShelfTrouble
import app.relay.core.Space
import app.relay.graph
import kotlinx.coroutines.flow.first
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** The way to Google's own page, where a person allows this app a folder of its own. A stand-in in the tests, and in builds without Google. */
interface Grant {
    /** False: this phone has no Google services, or this build knows none. Then nothing of it is offered. */
    val possible: Boolean
    /** Asks for a pass. [choose]: the person picks the account again. */
    suspend fun ask(choose: Boolean = false): Answer
    /** What Google's page said. */
    fun read(said: Intent?): Answer
    /** This pass is not taken any more: the next [ask] brings a new one. */
    suspend fun forget(pass: String)
    /** Takes the permission back at Google. */
    suspend fun giveBack(mail: String)

    sealed interface Answer {
        class Pass(val word: String) : Answer
        /** Google wants to ask the person first. */
        class Page(val go: IntentSender) : Answer
        data object No : Answer
    }
}

object NoGrant : Grant {
    override val possible = false
    override suspend fun ask(choose: Boolean) = Grant.Answer.No
    override fun read(said: Intent?) = Grant.Answer.No
    override suspend fun forget(pass: String) = Unit
    override suspend fun giveBack(mail: String) = Unit
}

/** When the copy in the person's Drive is brought up to date, and the way there. */
class Attics(private val app: Context, val grant: Grant, private val to: (suspend (String?) -> String) -> Shelf = { Drive(File(app.noBackupFilesDir, "drive"), app.getString(R.string.app_name), token = it) }) {
    /** The person's Drive. Whoever is not allowed there (any more) hears [ShelfTrouble.Why.ASK] at the first question. */
    val shelf: Shelf by lazy { to(::pass) }

    private suspend fun pass(old: String?): String {
        if (old != null) grant.forget(old)
        return (grant.ask() as? Grant.Answer.Pass)?.word ?: throw ShelfTrouble(ShelfTrouble.Why.ASK)
    }

    /** Photos and files may go up now: this network costs nothing, or the person said that it may. */
    fun free(e: Engine) = e.settings.value.atticMobile || !costs(app)

    /** The copy the person asks for on the page. It goes on when they leave the page; true: everything lies there. */
    suspend fun now(e: Engine): Boolean {
        val all = e.attic.save(shelf) { free(e) }
        if (!all) more(app, e.settings.value.atticMobile, ExistingWorkPolicy.REPLACE) // the person has just said anew over which network it may go
        clear(e); full(e)
        return all
    }

    /** What is old enough leaves this phone, if the person chose that and its copy there is whole. What cannot be asked now stays until the next time. */
    suspend fun clear(e: Engine, more: () -> Boolean = { true }): Space.Freed = try { e.space.byItself(shelf, more) } catch (x: IOException) { Diary.note(Diary.Kind.WILL_RETRY, x); Space.Freed(0, 0) }

    /** One quiet notification when the Drive is nearly full, and again only after there was more room in between. */
    suspend fun full(e: Engine) {
        val full = e.attic.cloud().first()?.let { Space.nearly(it.used, it.all) } == true
        if (full == e.settings.value.atticFull) return
        e.save { it.copy(atticFull = full) }
        val title = "Your Google Drive is nearly full"
        if (full) app.graph.notifier.let { it.show("drive", it.base(Notifier.QUIET, title, "Under Storage and data you see what takes the room, and can keep only what you sent.", shown = title, sign = R.drawable.ic_storage)) }
    }

    /** Whose Drive it is and how much room is left, when Google can be asked. */
    suspend fun owner(e: Engine): Drive.Owner? = try { (shelf as? Drive)?.owner()?.also { o -> if (o.mail != e.settings.value.atticMail) e.save { it.copy(atticMail = o.mail) } } } catch (_: IOException) { null }

    companion object {
        /** Every few hours, while the copy is switched on. The chats go over any network, but over mobile data once a day only; photos and files wait for Wi-Fi unless the person allowed more. */
        fun plan(c: Context, on: Boolean) {
            val m = WorkManager.getInstance(c)
            if (on) m.enqueueUniquePeriodicWork(ALWAYS, ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<Copy>(6, TimeUnit.HOURS).setConstraints(rules(NetworkType.CONNECTED)).build())
            else { m.cancelUniqueWork(ALWAYS); m.cancelUniqueWork(MORE) }
        }

        /** The photos and files that are still missing there, as soon as the network for them is there. One job waits, never a row of them: only the job itself puts its next turn behind it. */
        fun more(c: Context, mobile: Boolean, how: ExistingWorkPolicy) {
            WorkManager.getInstance(c).enqueueUniqueWork(MORE, how, OneTimeWorkRequestBuilder<Copy>().addTag(MORE).setConstraints(rules(if (mobile) NetworkType.CONNECTED else NetworkType.UNMETERED)).build())
        }

        /** Whether every byte of the present network may cost the person something. */
        fun costs(c: Context) = c.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered != false

        private fun rules(n: NetworkType) = Constraints(requiredNetworkType = n, requiresBatteryNotLow = true)
        private const val SPARE = 20 * 3_600_000L
        private const val ALWAYS = "attic"
        internal const val MORE = "attic-more"
        /** Android ends a job after ten minutes: before that it stops by itself and orders the next one. */
        private const val TURN = 7 * 60_000L
    }

    class Copy(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
        override suspend fun doWork(): Result {
            val g = applicationContext.graph
            val e = g.ready()
            if (e.me.value == null || !e.settings.value.attic || !e.attic.due()) return Result.success()
            val s = e.settings.value
            if (costs(applicationContext) && !s.atticMobile && !Backups.older(s.atticLast, System.currentTimeMillis(), SPARE)) return Result.success()
            val end = System.nanoTime() + TURN * 1_000_000
            return try {
                if (!e.attic.save(g.attics.shelf) { System.nanoTime() < end && g.attics.free(e) }) more(applicationContext, e.settings.value.atticMobile, if (MORE in tags) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP)
                g.attics.clear(e) { System.nanoTime() < end }
                g.attics.full(e)
                Result.success()
            } catch (x: IOException) {
                Diary.note(Diary.Kind.BACKUP_FAILED, x)
                // Only the person can help with these; the page and one notification say so.
                if ((x as? ShelfTrouble)?.why.let { it == ShelfTrouble.Why.ASK || it == ShelfTrouble.Why.FULL } || runAttemptCount >= 3) Result.failure() else Result.retry()
            } finally { Backups.warn(applicationContext, e) }
        }
    }
}
