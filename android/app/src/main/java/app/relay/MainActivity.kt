package app.relay

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.relay.core.Theme
import app.relay.ui.AppTheme
import app.relay.ui.Root
import app.relay.ui.Signs
import app.relay.calls.tableSecret
import app.relay.ui.foreign
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** Something from outside that the interface should act on, once. */
sealed interface Door {
    /** Rings [chat] again, see [app.relay.calls.CallBack]. */
    data class Call(val chat: String, val video: Boolean) : Door
    data class Link(val text: String) : Door
    data class Open(val target: String) : Door {
        /** The game table it leads to, if it is one. */
        val room get() = target.takeIf { it.startsWith("game/") }?.removePrefix("game/")
    }
    /** [left]: so many files were too many and were not taken. */
    data class Share(val text: String, val files: List<Uri>, val chat: String? = null, val left: Int = 0) : Door
}

class MainActivity : FragmentActivity() {
    val door = MutableStateFlow<Door?>(null)
    /** Where the person is; tests go straight to a page with it. */
    internal var nav: app.relay.ui.Nav? = null
    internal var acts: app.relay.ui.Acts? = null
    /** The pages are on the screen: not the lock, and not the first steps. */
    internal var paged = false
    /** The window draws nothing new for a moment, see [holdFor]. */
    internal var held = false
        private set
    /** Which pages want white signs on the system bars, and which dark ones. */
    internal val signs = Signs()
    /** Pages with something very private on them; no screenshots while any is open. */
    private var private = 0

    /** The pages that were open come back only in the version that kept them: in another one a page may be gone, and Android would end the app over it. */
    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); outState.putLong(KEPT_BY, version) }
    private val version by lazy { androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(packageManager.getPackageInfo(packageName, 0)) }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen().setKeepOnScreenCondition { graph.state.value == Graph.State.Opening }
        super.onCreate(savedInstanceState?.takeIf { it.getLong(KEPT_BY) == version })
        enableEdgeToEdge()
        if (savedInstanceState == null) take(intent)
        lifecycleScope.launch { graph.lock.shown.collect { if (it) { asking.value = null; if (!graph.code.on.value) askUnlock() } } } // with an own code the lock screen itself asks
        setContent {
            val state by graph.state.collectAsStateWithLifecycle()
            val open = state as? Graph.State.Open
            val s = open?.engine?.settings?.collectAsStateWithLifecycle()?.value
            val dark = when (s?.theme) { Theme.LIGHT -> false; Theme.DARK, Theme.BLACK -> true; else -> androidx.compose.foundation.isSystemInDarkTheme() }
            DisposableEffect(dark) { // before the pages: one that stands on cloth or on black sets its own signs after this
                val style = if (dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0x66000000)
                enableEdgeToEdge(style, style)
                onDispose { }
            }
            LaunchedEffect(s?.hideScreen, s?.lock) { secure(); if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(s?.lock != true) }
            AppTheme(s?.theme ?: Theme.SYSTEM, s?.textScale ?: 1f, s?.reduceMotion ?: false) { app.relay.ui.PrivateKeys(s?.privateKeyboard != false) { Root(this, state) } } // every field: names, search, captions, notes
        }
    }

    /** What the camera gave back is here before this: without an answer the lock decides as after any absence. */
    override fun onResume() { super.onResume(); leaving = false; secure(); graph.lock.returned(false) }

    /**
     * Android 8 to 12 take the picture for the recent apps when the app leaves the front. With the app lock on, the window is
     * secure from that moment and ordinary again on return, so screenshots inside the app stay possible. Android 13 and later
     * are told not to take the picture at all.
     */
    private var leaving = false
    override fun onUserLeaveHint() { super.onUserLeaveHint(); taken?.invoke(); away(); if (!isInPictureInPictureMode && !covered()) { graph.lock.leaving(); lookAgain() } }
    /** What is only just coming over this page is not named yet: Android 10 still names this one. So it is asked until this page has gone, or is in front again. */
    private fun lookAgain() { window.decorView.postDelayed({ if (graph.lock.hinted) { if (covered()) graph.lock.stays() else lookAgain() } }, 100) }
    override fun onPictureInPictureModeChanged(on: Boolean, c: android.content.res.Configuration) { super.onPictureInPictureModeChanged(on, c); if (on) graph.lock.stays() }

    /**
     * Android speaks of leaving also when this app opens something over itself: the question for a permission, a picker.
     * Those stand in the app's own task, above this page; after Home this page is still the uppermost one.
     */
    internal var covered: () -> Boolean = {
        val mine = MainActivity::class.java.name
        runCatching { getSystemService(android.app.ActivityManager::class.java).appTasks.mapNotNull { it.taskInfo }.any { number(it) == taskId && it.topActivity?.className != mine } }.getOrDefault(true)
    }
    @Suppress("DEPRECATION") private fun number(t: android.app.ActivityManager.RecentTaskInfo) = if (Build.VERSION.SDK_INT >= 29) t.taskId else t.id
    override fun onPause() { sosKey.drop(); away(); super.onPause() }
    private val sosKey by lazy { app.relay.work.SosKey(this) }
    @android.annotation.SuppressLint("RestrictedApi") // the ordinary method of every page of Android
    override fun dispatchKeyEvent(event: android.view.KeyEvent) = sosKey.take(event) || super.dispatchKeyEvent(event)
    private fun away() { if (Build.VERSION.SDK_INT < 33 && (graph.state.value as? Graph.State.Open)?.engine?.settings?.value?.lock == true) { leaving = true; secure() } }

    /** Set while a film plays or a video call is at a game table: before Android 12, leaving the app takes it along in a small window from here. */
    internal var taken: (() -> Unit)? = null
    /** What the small window shows in place of the pages. */
    internal var cover by mutableStateOf<(@Composable () -> Unit)?>(null)

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); take(intent) }

    /**
     * To a game table ("Join" in a call, a notification) one goes at once: the pages that are there already lead to it before this window is
     * drawn again, and what stood here before (the list of chats, the page of games) is not seen on the way. True: it was done.
     */
    private fun toTable(room: String): Boolean {
        holdFor(room)
        val n = nav?.takeIf { paged && !graph.lock.shown.value } ?: return false // [Pages] begins with the table, after the lock too
        n.table(room, graph.tableSecret(room))
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        return true
    }

    /** The window keeps what is on the screen (the page of the call, another app) until the table is drawn in it, for [HOLD] at most. */
    private fun holdFor(room: String) {
        val v = window.decorView; val from = android.os.SystemClock.uptimeMillis(); var more = 2 // pictures: what stood here before goes one after the table has come
        held = true
        v.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                val open = graph.state.value as? Graph.State.Open
                val there = open == null || graph.lock.shown.value || open.engine.open.value == "game/$room" && (room in graph.tables.rooms.value || android.os.SystemClock.uptimeMillis() - from > HOLD / 2)
                if (android.os.SystemClock.uptimeMillis() - from < HOLD && !(there && more-- <= 0)) return false
                held = false
                v.viewTreeObserver.removeOnPreDrawListener(this)
                return true
            }
        })
    }

    private fun take(i: Intent) {
        val u = i.data
        if (i.action == Intent.ACTION_VIEW && u?.scheme == "open") Door.Open(u.schemeSpecificPart).room?.let { if (toTable(it)) return }
        door.value = app.relay.calls.CallBack.from(this, i) ?: when (i.action) {
            Intent.ACTION_VIEW if u != null -> when (u.scheme) {
                "open" -> Door.Open(u.schemeSpecificPart)
                BuildConfig.SCHEME -> Door.Link(u.toString())
                "content" -> if (foreign(u)) Door.Share("", listOf(u)) else null // a file of stickers, opened in another app
                "https" -> if (u.fragment.isNullOrEmpty()) null else Door.Link(u.toString()) // the web address of an invitation
                else -> null
            }
            Intent.ACTION_SEND -> Door.Share(i.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty(), listOfNotNull(IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java)).filter(::foreign), i.getStringExtra(ShortcutManagerCompat.EXTRA_SHORTCUT_ID))
            Intent.ACTION_SEND_MULTIPLE -> {
                val all = IntentCompat.getParcelableArrayListExtra(i, Intent.EXTRA_STREAM, Uri::class.java).orEmpty().filter(::foreign)
                Door.Share(i.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty(), all.take(MOST_SHARED), i.getStringExtra(ShortcutManagerCompat.EXTRA_SHORTCUT_ID), maxOf(0, all.size - MOST_SHARED))
            }
            else -> null
        } ?: door.value
    }

    /** Another app must not make this one send its own private files. */
    private fun foreign(u: Uri) = foreign(u, packageName)

    fun guard(on: Boolean) { private += if (on) 1 else -1; secure() }

    private fun secure() {
        val hide = private > 0 || leaving || (graph.state.value as? Graph.State.Open)?.engine?.settings?.value?.hideScreen == true
        if (hide) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    // ---- the lock of the whole app

    class Asking(val title: String, val onOk: () -> Unit)

    /** Something that needs the person's own code, shown by [app.relay.ui.AskCode]. */
    val asking = MutableStateFlow<Asking?>(null)

    fun askUnlock() = phoneLock("Unlock ${getString(R.string.app_name)}") { graph.lock.open() }

    /** Makes sure that it is the owner: with their own code for the app if there is one, or else with the phone's lock. */
    fun confirm(title: String, onOk: () -> Unit) { if (graph.code.on.value) asking.value = Asking(title, onOk) else phoneLock(title, onOk) }

    /** Android's own question for the finger or the PIN is open. */
    internal var locking = false
        private set

    /** Fingerprint, face, or the phone's own PIN. */
    fun phoneLock(title: String, onOk: () -> Unit) {
        val allowed = BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        locking = true
        BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { locking = false; onOk() }
            override fun onAuthenticationError(code: Int, words: CharSequence) { locking = false }
        }).authenticate(BiometricPrompt.PromptInfo.Builder().setTitle(title).setAllowedAuthenticators(allowed).build())
    }

    fun canLock() = graph.code.on.value || hasPhoneLock()
    fun hasPhoneLock() = BiometricManager.from(this).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL) == BiometricManager.BIOMETRIC_SUCCESS
}

/** The most files that are taken at once from another app. */
const val MOST_SHARED = 30

/** How long the window may keep back its first picture, in ms: from Android 14 on a window that has drawn nothing after a second is shown all the same, black. */
private const val HOLD = 800L

internal const val KEPT_BY = "keptBy"
