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
import app.relay.core.Attic
import app.relay.core.Engine
import app.relay.core.Secrets
import app.relay.core.Settings
import app.relay.core.Shelf
import app.relay.core.ShelfTrouble
import app.relay.core.Space
import app.relay.graph
import app.relay.ui.cloudName
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import java.io.File
import java.io.IOException
import java.security.MessageDigest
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

/** When the copy in the person's cloud is brought up to date, and the way there: Blomp, their Google Drive, or a place that speaks WebDAV. */
class Attics(
    private val app: Context, val grant: Grant, secrets: Secrets,
    private val to: (suspend (String?) -> String) -> Shelf = { Drive(File(app.noBackupFilesDir, "drive"), app.getString(R.string.app_name), token = it) },
    private val blomp: (Way, File) -> Blomp = { w, seen -> Blomp(seen, w.user, w.word, app.getString(R.string.app_name)) },
    private val dav: (Way, File) -> Dav = { w, seen -> Dav(seen, w.address, w.user, w.word, app.getString(R.string.app_name), w.place) },
) {
    private val ways = Ways(File(app.noBackupFilesDir, "cloud.way"), secrets)
    /** The account at Blomp that is being opened. */
    val coming = Comings(File(app.noBackupFilesDir, "blomp.new"), secrets)
    private val google: Shelf by lazy { to(::pass) }
    /** Which place it is, by the settings of the engine that is open. */
    @Volatile var place: () -> String = { "" }

    /** The place the copy lies at. Whoever is not allowed there (any more) hears [ShelfTrouble.Why.ASK] at the first question. */
    val shelf: Shelf get() {
        val p = place()
        if (p.isEmpty()) return google
        return ways.now?.takeIf { it.place == p }?.let(::open) ?: next?.shelf?.takeIf { it.place == p } ?: Shut(p)
    }

    // One for each way, so that what it has read back there is known everywhere.
    private val opened = HashMap<Way, PieceShelf>()
    private val memory = File(app.noBackupFilesDir, "dav")
    private fun seen(w: Way) = File(memory, MessageDigest.getInstance("SHA-256").digest("${w.address}\n${w.user}".toByteArray()).take(12).joinToString("") { "%02x".format(it) })
    private fun open(w: Way): PieceShelf = synchronized(opened) { opened.getOrPut(w) { memory.mkdirs(); if (w.place == Way.BLOMP) blomp(w, seen(w)) else dav(w, seen(w)) } }

    /** A place the person is about to choose. Nothing is kept of it before the copy has begun there. */
    class Next internal constructor(val shelf: Shelf, internal val way: Way?)
    @Volatile var next: Next? = null
        private set
    /** Where the copy will lie when the person goes on, or lies. */
    val goal: Shelf get() = next?.shelf ?: shelf

    /** The place chosen is another one than the copy lies at now. */
    val moves: Boolean get() = next.let { n -> n != null && (n.shelf.place != place() || n.way.let { w -> w != null && ways.now.let { it == null || it.address != w.address || it.user != w.user } }) }
    /** The name and the address the person typed for the place, without the password. */
    val typed: Way? get() = ways.now?.copy(word = "")
    /** Right before the copy begins at another place: what this phone knows of the place of before says nothing about it. */
    suspend fun turn(e: Engine) { if (moves) e.attic.forget() }

    fun chooseGoogle() { next = if (place().isEmpty()) null else Next(google, null) }
    fun choose(w: Way) { next = Next(open(w), w) }
    fun chooseNothing() { next = null }

    /** Whether this place does what is needed, asked with a small file. Nothing is kept. Throws what is wrong; [IllegalArgumentException]: not a safe address. */
    suspend fun trial(w: Way): Shelf.Room? = open(w).trial(app.cacheDir)

    /** The copy has begun at the place the person chose: from now on this phone gets in there by itself. How it got in at the place of before is forgotten. */
    suspend fun settle(e: Engine) {
        val n = next ?: return
        if (n.way != null) ways.keep(n.way) else ways.forget()
        tidy(n.way)
        next = null
        if (n.way?.place == Way.BLOMP) { coming.forget(); e.save { it.copy(atticComing = 0) }; seen(e) }
        else e.save { it.copy(atticBeside = false, atticBesideAsked = false, atticBesideLast = 0, atticBesideError = "") } // only beside Blomp are the chats kept twice
        if (n.way?.place != Way.BLOMP) e.attic.forgetSecond()
    }

    /** The person goes to Blomp's page now, to open an account with this address and this password. */
    suspend fun begin(mail: String, word: String) { coming.begin(mail, word); app.graph.ready().save { it.copy(atticComing = System.currentTimeMillis(), atticComingSeen = false) } }

    /** The person has an account already, or wants none. */
    suspend fun forgetComing() { coming.forget(); app.graph.ready().save { it.copy(atticComing = 0) } }

    /** How long a second is; in the tests a short one. */
    internal var tick = 1_000L

    /**
     * Whether Blomp lets the new account in by now. It goes on when the page is left in the middle, so that nothing half done stays there. Before the letter is
     * answered Blomp says no in one way or another, and only "locked" and a lost connection are something else.
     */
    suspend fun knock(): Knock = app.graph.scope.async {
        val c = coming.now ?: return@async Knock.WAIT
        coming.asked()
        try { trial(c.way); Knock.OPEN } catch (x: ShelfTrouble) {
            if (x.why != ShelfTrouble.Why.ASK) return@async Knock.LOST
            val locked = x.detail == Blomp.LOCKED; coming.no(locked); if (locked) Knock.LOCKED else Knock.WAIT
        } catch (_: IOException) { Knock.LOST }
    }.await()

    /** The password of the place, for the person to see: they need it on a computer, or on a new phone. */
    fun word(): Way? = ways.now

    /** The person has signed in at Blomp, or says so: the next reminder comes in ten months. */
    suspend fun seen(e: Engine) = e.save { it.copy(atticSeen = System.currentTimeMillis(), atticNudged = 0) }

    // ---- the chats in the Google Drive, too

    /** Whether the person can keep the chats at two places: the copy lies at Blomp, and this phone has Google. */
    fun second(s: Settings) = s.attic && s.atticPlace == Way.BLOMP && grant.possible

    /** Where photos and files go on when Blomp is full, and where those lie that went there. Whoever is not allowed there hears it at the first question. */
    fun beyond(s: Settings): Shelf? = if (s.atticPlace == Way.BLOMP && grant.possible) google else null

    /** From now on the chats go to Google as well; the person allowed it. What another phone or account keeps there is not touched unless [take]: then it is said here, and nothing has changed. */
    suspend fun beside(e: Engine, take: Boolean = false): Attic.Found? {
        val there = e.attic.look(google)
        if (!take && (there == Attic.Found.OTHER_PHONE || there == Attic.Found.OTHER_ACCOUNT)) return there
        e.save { it.copy(atticBeside = true, atticBesideAsked = true, atticBesideError = "") }
        twice(e, take)
        return null
    }

    /** Google allowed this app its folder before: then the person is not asked again. True: it is arranged. */
    suspend fun besideAtOnce(e: Engine): Boolean = try { grant.ask() is Grant.Answer.Pass && beside(e) == null } catch (_: IOException) { false }

    /** The chats at the second place. Whatever happens there is kept in the settings, and the first place never hears of it. */
    private suspend fun twice(e: Engine, take: Boolean = false) { try { e.attic.saveBeside(google, take) } catch (x: IOException) { Diary.note(Diary.Kind.BACKUP_FAILED, x) } }

    suspend fun besideNow(e: Engine) = twice(e)

    /**
     * The person does not want the chats at Google any more. When Google does not let the app in, there is nothing it could take away: then only
     * nothing new goes there. Throws [Attic.OnlyThere] when photos or files lie nowhere else, unless they are [lost] with the knowledge of the person.
     */
    suspend fun stopBeside(e: Engine, lost: Boolean = false) {
        try { endBeside(e, lost) } catch (x: ShelfTrouble) { if (x.why != ShelfTrouble.Why.ASK) throw x }
        e.save { it.copy(atticBeside = false, atticBesideAsked = true, atticBesideLast = 0, atticBesideError = "") }
    }

    /** Takes the chats away there and gives Google its permission back. */
    suspend fun endBeside(e: Engine, lost: Boolean = false) {
        val s = e.settings.value
        if (s.atticPlace.isEmpty() || !s.atticBeside && (e.attic.cloud().first()?.over ?: 0) == 0) return
        e.attic.endBeside(google, lost)
        val mail = try { (google as? Drive)?.owner()?.mail } catch (_: IOException) { null }
        if (!mail.isNullOrEmpty()) try { grant.giveBack(mail) } catch (_: IOException) { /* it opens an empty folder */ }
    }
    private fun tidy(but: Way?) { memory.listFiles().orEmpty().forEach { if (but == null || it != seen(but)) it.delete() }; synchronized(opened) { opened.keys.retainAll { it == but } } }

    /** No copy lies at a place other than Google's: nothing that would lead there is needed any more. */
    fun clean() { ways.forget(); tidy(null); next = null }

    /** The copy is switched off and stays where it is. The password for the place is forgotten, unless files lie nowhere but there: nobody could open them here any more. */
    suspend fun leave(e: Engine) {
        e.attic.end(null, erase = false)
        if (e.settings.value.atticPlace.isNotEmpty() && e.attic.onlyThere().isEmpty()) part(e)
    }

    /** Nothing that leads to a cloud other than Google's stays on this phone. */
    suspend fun part(e: Engine) {
        if (e.settings.value.atticPlace.isEmpty()) return
        ways.forget(); tidy(null)
        e.attic.forget(); e.attic.forgetSecond()
        e.save { it.copy(atticPlace = "", atticMail = "", atticBeside = false, atticBesideAsked = false, atticBesideLast = 0, atticBesideError = "") }
    }

    private suspend fun pass(old: String?): String {
        if (old != null) grant.forget(old)
        return (grant.ask() as? Grant.Answer.Pass)?.word ?: throw ShelfTrouble(ShelfTrouble.Why.ASK)
    }

    /** Photos and files may go up now: this network costs nothing, or the person said that it may. */
    fun free(e: Engine) = e.settings.value.atticMobile || !costs(app)

    /** The copy the person asks for on the page. It goes on when they leave the page; true: everything lies there. */
    suspend fun now(e: Engine): Boolean {
        twice(e) // first, for it is small, and photos can take their time
        val all = e.attic.save(shelf) { free(e) }
        if (!all) more(app, e.settings.value.atticMobile, ExistingWorkPolicy.REPLACE) // the person has just said anew over which network it may go
        clear(e); full(e)
        return all
    }

    /** What is old enough leaves this phone, if the person chose that and its copy there is whole. What cannot be asked now stays until the next time. */
    suspend fun clear(e: Engine, more: () -> Boolean = { true }): Space.Freed = try { e.space.byItself(shelf, more) } catch (x: IOException) { Diary.note(Diary.Kind.WILL_RETRY, x); Space.Freed(0, 0) }

    /** One quiet notification when the Drive is nearly full and nothing goes on elsewhere, and again only after there was more room in between. */
    suspend fun full(e: Engine) {
        val full = e.attic.cloud().first()?.let { Space.nearly(it.used, it.all) && (it.full || !e.settings.value.atticBeside) } == true
        if (full == e.settings.value.atticFull) return
        e.save { it.copy(atticFull = full) }
        if (full) app.graph.notifier.let { it.show("drive", it.drive(cloudName(e.settings.value.atticPlace))) }
    }

    /** Whose place it is and how much room is left, when it can be asked. */
    suspend fun owner(e: Engine): Drive.Owner? = try {
        when (val s = shelf) {
            is Drive -> s.owner()
            is PieceShelf -> s.room().let { r -> Drive.Owner(s.user, r?.used ?: 0, r?.all?.let { (it - r.used).coerceAtLeast(0) }) }
            else -> null
        }?.also { o -> if (o.mail != e.settings.value.atticMail) e.save { it.copy(atticMail = o.mail) } }
    } catch (_: IOException) { null }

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
            if (e.me.value == null || !e.settings.value.attic) return Result.success()
            Backups.closing(applicationContext, e)
            val s = e.settings.value
            fun may(last: Long) = !costs(applicationContext) || s.atticMobile || Backups.older(last, System.currentTimeMillis(), SPARE)
            if (e.attic.besideDue() && may(s.atticBesideLast)) g.attics.twice(e) // for itself: trouble at one place never stops the other
            if (!e.attic.due() || !may(s.atticLast)) return Result.success()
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
