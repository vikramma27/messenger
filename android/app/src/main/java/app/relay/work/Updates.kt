package app.relay.work

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.IntentCompat
import androidx.core.content.pm.PackageInfoCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.relay.BuildConfig
import app.relay.Graph
import app.relay.R
import app.relay.ai.bring
import app.relay.core.Engine
import app.relay.core.json
import app.relay.graph
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** The newest version, as the small file beside its installer describes it (tools of the release write it). [least]: the oldest Android it runs on. */
@Serializable
data class NewVersion(val version: String, val code: Long, val size: Long, val sha256: String, val least: Int = 26, val news: List<String> = emptyList()) {
    fun sane() = VERSION.matches(version) && code > 0 && size in 1..LARGEST && SHA.matches(sha256) && news.size <= 20
    companion object { private val VERSION = Regex("[0-9]{1,4}(\\.[0-9]{1,4}){1,3}"); private val SHA = Regex("[0-9a-f]{64}"); private const val LARGEST = 200L * 1024 * 1024 }
}

/**
 * The app renews itself from its own releases. It asks for one small public file, which tells it nothing about the person; brings the installer; and
 * hands it to Android, which puts it over the app only if it carries the same signature. Chats and settings are not touched by that.
 */
class Updates(private val g: Graph) {
    enum class Why { NETWORK, DAMAGED, SPACE, REFUSED, ANDROID }
    sealed interface State {
        data object Unknown : State
        data object Looking : State
        /** Nothing newer is there. */ data object Newest : State
        data class Found(val v: NewVersion) : State
        data class Coming(val v: NewVersion, val share: Float) : State
        data class Ready(val v: NewVersion) : State
        data class Going(val v: NewVersion) : State
        data class Failed(val why: Why, val v: NewVersion?) : State
    }
    val state = MutableStateFlow<State>(State.Unknown)
    private val app get() = g.app
    private val dir get() = File(app.noBackupFilesDir, "update").apply { mkdirs() }
    private val about get() = File(dir, "about.json")
    private fun whole(v: NewVersion) = File(dir, "${v.code}-${v.sha256.take(12)}.apk")
    private fun part(v: NewVersion) = File(dir, "${v.code}-${v.sha256.take(12)}.part")
    /** The version Android has already asked the person about: it is not asked for again by itself. */
    private val asked get() = File(dir, "asked")
    /** The version the person was told of. That is no question of Android's: once it is allowed, or fetched, it is installed by itself all the same. */
    private val told get() = File(dir, "told")
    private fun File.names(v: NewVersion) = runCatching { readText() }.getOrNull() == "${v.code}"
    private val one = Mutex()
    private val now: Long get() = PackageInfoCompat.getLongVersionCode(app.packageManager.getPackageInfo(app.packageName, 0))

    fun start(e: Engine) {
        g.scope.launch(Dispatchers.IO) { one.withLock { remember() } }
        g.scope.launch { combine(e.me, e.settings) { me, s -> me != null && s.updateCheck }.distinctUntilChanged().collect { plan(app, it) } }
        // Whoever has just left the app does not notice that it is renewed. Android keeps the time for that: newer ones stop an app a few seconds after it was left, and its own clock with it.
        g.scope.launch { var open = false; g.visible.collect { v -> if (v || open) soon(app, !v && known() && e.me.value != null && e.settings.value.updateCheck); open = v } }
    }

    /** What an earlier look found, after a new start of the app. */
    private fun remember() {
        if (state.value != State.Unknown) return
        val v = runCatching { json.decodeFromString(NewVersion.serializer(), about.readText()) }.getOrNull()?.takeIf { it.sane() }
        if (v == null || v.code <= now) return tidy()
        state.value = if (whole(v).length() == v.size) State.Ready(v) else State.Found(v)
    }
    private fun known() = state.value.let { it is State.Found || it is State.Ready }
    private fun tidy() { dir.listFiles()?.forEach { it.delete() } }

    /** Asks whether there is something newer. */
    suspend fun look(): Unit = withContext(Dispatchers.IO) {
        one.withLock {
            remember()
            val before = state.value
            if (before is State.Going) return@withLock
            state.value = State.Looking
            try {
                val v = json.decodeFromString(NewVersion.serializer(), read())
                if (!v.sane()) throw IllegalStateException("not a version")
                if (v.code <= now || v.least > Build.VERSION.SDK_INT) { tidy(); state.value = State.Newest; return@withLock }
                dir.listFiles()?.filter { it != whole(v) && it != part(v) && it != asked && it != told }?.forEach { it.delete() }
                about.writeText(json.encodeToString(NewVersion.serializer(), v))
                state.value = if (whole(v).length() == v.size) State.Ready(v) else State.Found(v)
            } catch (x: CancellationException) { state.value = before; throw x } catch (_: Exception) {
                // A version that is known already stays known without a network.
                state.value = if (before is State.Found || before is State.Ready) before else State.Failed(Why.NETWORK, null)
            }
        }
    }

    /** Brings the installer. What came already is not fetched twice, and only a whole and right file is kept. */
    suspend fun load(): Unit = withContext(Dispatchers.IO) {
        one.withLock {
            val v = when (val s = state.value) { is State.Found -> s.v; is State.Failed -> s.v; else -> null } ?: return@withLock
            if (dir.usableSpace < v.size * 3 + part(v).length()) { state.value = State.Failed(Why.SPACE, v); return@withLock } // it lies here once, and Android keeps it twice for a moment
            state.value = State.Coming(v, 0f)
            try {
                fetch(part(v), v.sha256) { share -> state.value = State.Coming(v, share.coerceIn(0f, 1f)) }
                if (part(v).length() != v.size || !fits(app, part(v), v.code)) { part(v).delete(); throw IllegalStateException("another app") }
                check(part(v).renameTo(whole(v)))
                state.value = State.Ready(v)
            } catch (x: CancellationException) { state.value = State.Found(v); throw x } catch (_: IllegalStateException) { state.value = State.Failed(Why.DAMAGED, v) } catch (_: IOException) { state.value = State.Failed(Why.NETWORK, v) }
        }
    }

    /** Hands the installer to Android. Where Android wants to ask first, [UpdateReceiver] shows its question. */
    suspend fun install(): Unit = withContext(Dispatchers.IO) {
        one.withLock {
            val v = when (val s = state.value) { is State.Ready -> s.v; is State.Going -> s.v; is State.Failed -> s.v; else -> null } ?: return@withLock
            if (whole(v).length() != v.size) { state.value = State.Found(v); return@withLock }
            state.value = State.Going(v)
            try { put(app, whole(v)) } catch (x: Exception) { if (x is CancellationException) throw x; state.value = State.Failed(if (x is IOException) Why.SPACE else Why.ANDROID, v) }
        }
    }

    /** From Android: the person said no, or it did not work. */
    fun ended(why: Why?) { val v = (state.value as? State.Going)?.v; state.value = if (why != null) State.Failed(why, v) else if (v != null) State.Ready(v) else State.Unknown }
    fun waits() { (state.value as? State.Going)?.let { asked.writeText("${it.v.code}"); state.value = State.Ready(it.v) } }

    fun allowed() = Build.VERSION.SDK_INT < 26 || app.packageManager.canRequestPackageInstalls()

    /** Nobody is disturbed by the few seconds in which the app is away: it is not on screen, nobody speaks, and no wake-up is near. */
    fun quiet() = !g.visible.value && g.calls.now.value == null && Morning.now.value == null && Morning.Known(app).next.let { it == 0L || it - Morning.clock() !in -NEAR..NEAR }

    /** The round of every few hours, and the look after the app was left: only what the person has switched on. */
    suspend fun byItself(e: Engine) {
        val s = e.settings.value
        if (e.me.value == null || !s.updateCheck) return
        val at = state.value
        if (at is State.Found && s.updateLoad && (s.updateMobile || !g.net.metered)) load()
        val v = when (val x = state.value) { is State.Ready -> x.v; is State.Found -> x.v; else -> return }
        val had = asked.names(v)
        if (state.value is State.Ready && s.updateInstall && allowed() && !had) { if (quiet()) install(); return } // not quiet now: at the next look
        if (had || told.names(v) || !s.notify) return
        told.writeText("${v.code}") // told once, not at every look
        g.notifier.run { show(NOTE, base(Notifier.QUIET, "Version ${v.version} is there", if (state.value is State.Ready) "Touch to install it. Your chats stay." else "Touch to see what is new.", open = "update", shown = "A new version", sign = R.drawable.ic_download)) }
    }

    /** Android has put the new version over the old one, and starts it. */
    fun renewed() { tidy(); state.value = State.Newest; g.notifier.cancel(NOTE) }

    companion object {
        const val NOTE = "update"
        private const val ROUND = "update"
        internal const val SOON = "update-soon"
        private const val LEFT = 90L
        private const val NEAR = 45 * 60_000L
        private val http by lazy { OkHttpClient.Builder().readTimeout(60, TimeUnit.SECONDS).build() }

        // Tests put their own in here.
        @Volatile internal var read: suspend () -> String = {
            http.newCall(Request.Builder().url(BuildConfig.UPDATES).header("Cache-Control", "no-cache").build()).execute().use { r -> if (!r.isSuccessful) throw IOException("http ${r.code}"); r.body.source().run { request(MOST); if (buffer.size >= MOST) throw IOException("too long"); buffer.readUtf8() } }
        }
        private const val MOST = 64L * 1024
        @Volatile internal var fetch: suspend (File, String, (Float) -> Unit) -> Unit = { part, sha, share -> http.bring(BuildConfig.UPDATES.substringBeforeLast('/') + "/" + BuildConfig.INSTALLER, part, sha, share) }
        @Volatile internal var fits: (Context, File, Long) -> Boolean = ::same
        @Volatile internal var put: (Context, File) -> Unit = ::session

        fun plan(c: Context, on: Boolean) {
            val m = WorkManager.getInstance(c)
            if (on) m.enqueueUniquePeriodicWork(ROUND, ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<Round>(6, TimeUnit.HOURS).setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED)).build())
            else m.cancelUniqueWork(ROUND)
        }

        /** Once, a moment after the app was left with a newer version known; not at all when the person is back before. */
        private fun soon(c: Context, on: Boolean) {
            val m = WorkManager.getInstance(c)
            if (on) m.enqueueUniqueWork(SOON, ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<Round>().setInitialDelay(LEFT, TimeUnit.SECONDS).setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED)).build())
            else m.cancelUniqueWork(SOON)
        }

        /** This app, the version that was promised, and signed with the same key. Android looks at the key again itself. */
        private fun same(c: Context, f: File, code: Long): Boolean {
            val m = c.packageManager
            val x = m.getPackageArchiveInfo(f.path, FILE_KEYS) ?: return false
            val own = keys(m.getPackageInfo(c.packageName, KEYS))
            return x.packageName == c.packageName && PackageInfoCompat.getLongVersionCode(x) == code && own.isNotEmpty() && keys(x) == own
        }
        @Suppress("DEPRECATION") private val KEYS = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        /** Android 9 and 10 look at the signature of a file only when they are asked in the old way too; else they say that nobody signed it. */
        @Suppress("DEPRECATION") internal val FILE_KEYS = KEYS or PackageManager.GET_SIGNATURES
        @Suppress("DEPRECATION") internal fun keys(p: PackageInfo): Set<String> = ((if (Build.VERSION.SDK_INT >= 28) p.signingInfo?.apkContentsSigners else null) ?: p.signatures).orEmpty().mapTo(HashSet()) { it.toCharsString() }

        /**
         * Calls over the locked screen, for the new version: allowed stays allowed. Android's own installer switches it off with everything that is
         * installed by hand (InstallStaging: "Disable full screen intent usage for sideloads"), which an app cannot undo; this one hands it on.
         */
        @androidx.annotation.RequiresApi(34) internal fun lockScreen(allowed: Boolean) = if (allowed) PackageInstaller.SessionParams.PERMISSION_STATE_GRANTED else PackageInstaller.SessionParams.PERMISSION_STATE_DEFAULT

        @SuppressLint("RequestInstallPackagesPolicy") // the app is not in a shop: this is how it stays up to date
        private fun session(c: Context, f: File) {
            val all = c.packageManager.packageInstaller
            all.mySessions.forEach { runCatching { all.abandonSession(it.sessionId) } } // one that was begun and never answered
            val p = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(c.packageName); setSize(f.length())
                if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                if (Build.VERSION.SDK_INT >= 34) setPermissionState(android.Manifest.permission.USE_FULL_SCREEN_INTENT, lockScreen(c.getSystemService(android.app.NotificationManager::class.java).canUseFullScreenIntent()))
            }
            val id = all.createSession(p)
            all.openSession(id).use { s ->
                s.openWrite("app", 0, f.length()).use { out -> f.inputStream().use { it.copyTo(out, 1 shl 17) }; s.fsync(out) }
                val back = PendingIntent.getBroadcast(c, id, Intent(c, UpdateReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0) // Android writes its answer into it
                s.commit(back.intentSender)
            }
        }

        /** Android's page on which the person allows this app to install its new versions. */
        fun allow(c: Context) = Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${c.packageName}"))
    }

    class Round(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
        override suspend fun doWork(): Result { val g = applicationContext.graph; val e = g.ready(); g.updates.look(); g.updates.byItself(e); return Result.success() }
    }
}

/** Android's answer to an installer that was handed over. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val g = c.graph; val u = g.updates
        when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val ask = IntentCompat.getParcelableExtra(i, Intent.EXTRA_INTENT, Intent::class.java) ?: return u.ended(Updates.Why.ANDROID)
                ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); u.waits()
                if (g.visible.value) runCatching { c.startActivity(ask) }.onFailure { u.ended(Updates.Why.ANDROID) }
                else g.notifier.run {
                    show(Updates.NOTE, base(Notifier.QUIET, "A new version is ready", "Touch to install it. Your chats stay.", shown = "A new version", sign = R.drawable.ic_download)
                        .setContentIntent(PendingIntent.getActivity(c, 0, ask, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)))
                }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit // the app is ended with it; the new one begins with [Updates.renewed]
            PackageInstaller.STATUS_FAILURE_ABORTED -> u.ended(Updates.Why.REFUSED)
            PackageInstaller.STATUS_FAILURE_STORAGE -> u.ended(Updates.Why.SPACE)
            else -> u.ended(Updates.Why.ANDROID)
        }
    }
}
