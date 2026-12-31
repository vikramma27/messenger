package app.relay

import android.app.Application
import android.content.Context
import android.os.Build
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import app.relay.calls.Captions
import app.relay.work.Updates
import app.relay.work.Morning
import app.relay.ai.Assistant
import app.relay.ai.PhoneScribe
import app.relay.ai.Scribe
import app.relay.ai.Tongues
import app.relay.calls.Calls
import app.relay.calls.startTables
import app.relay.core.AppCode
import app.relay.core.Cables
import app.relay.core.Diary
import app.relay.core.Engine
import app.relay.core.Event
import app.relay.core.KeystoreSecrets
import app.relay.core.Online
import app.relay.core.Secrets
import app.relay.core.ServerRef
import app.relay.core.Store
import app.relay.core.Straight
import app.relay.core.Vault
import app.relay.games.Tables
import app.relay.record.Tape
import app.relay.ui.AssistantLock
import app.relay.ui.FreeSets
import app.relay.ui.OnTheWay
import app.relay.ui.Recorder
import app.relay.ui.Taken
import app.relay.ui.Talk
import app.relay.ui.Voice
import app.relay.ui.Walls
import app.relay.work.Attics
import app.relay.work.Backups
import app.relay.work.Copies
import app.relay.work.Delivery
import app.relay.work.DeviceRoomVoice
import app.relay.work.LinkService
import app.relay.work.ListenPlay
import app.relay.work.Net
import app.relay.work.Notifier
import app.relay.work.OtherCalls
import app.relay.work.Pusher
import app.relay.work.RoomVoice
import app.relay.work.RtcCables
import app.relay.work.StraightWork
import app.relay.work.Strides
import app.relay.work.Timers
import app.relay.work.googleGrant
import app.relay.work.googlePush
import app.relay.work.Sos
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch

open class App : Application() {
    lateinit var graph: Graph
        private set

    override fun onCreate() {
        super.onCreate()
        begin()
    }

    /** After a restart Android starts the app for a wake-up before the phone is unlocked for the first time. Nothing of the chats can be read then: they are opened as soon as somebody asks for them afterwards. */
    @Synchronized fun begin(): Boolean {
        if (::graph.isInitialized) return true
        if (!Morning.unlocked(this)) return false
        Diary.open(noBackupFilesDir)
        graph = createGraph()
        graph.start()
        return true
    }

    /** Tests put their own parts in here. */
    protected open fun createGraph() = Graph(this)
}

val Context.graph: Graph get() = (applicationContext as App).also { it.begin() }.graph

/** Outside the vault's own folder: the way to open it with a finger. And the models of the assistant, which know nothing of anybody. */
private val STAYS = setOf("vault.finger", "models")

/** All long-lived parts of the app, made once. */
open class Graph(val app: Application) {
    /** The one service this app speaks to. It is built in: nobody types an address or runs anything. */
    open var home = ServerRef(BuildConfig.SERVER, BuildConfig.SERVER_PIN.ifEmpty { null })
    /** What is written into a chat goes out in that order, also while the first message still waits for the picture of its link. */
    val turns = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()
    val going = OnTheWay()
    val net by lazy { Net(app) }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler { _, x -> fault(x) })

    /** Work beside the screen failed, as on a full phone: it is left out and noted, and the app goes on. */
    open fun fault(x: Throwable) { x.printStackTrace(); Diary.note(Diary.Kind.BACKGROUND_FAILED, x) }

    /** A connection is wanted and has been missing for four seconds. One clock for all pages: a page opened later has the line about it from its first picture, and nothing is pushed down under a finger. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val cut: StateFlow<Boolean> by lazy {
        state.flatMapLatest { s -> (s as? State.Open)?.engine?.let { e -> combine(e.wanted, e.online) { w, on -> w && on != Online.ON } } ?: flowOf(false) }
            .distinctUntilChanged().transformLatest { if (it) delay(4_000); emit(it) }.stateIn(scope, SharingStarted.Eagerly, false)
    }

    /** Sentences from parts of the app that have no page of their own; the page in front shows them. */
    val words = MutableSharedFlow<String>(extraBufferCapacity = 8)
    /** What is about to go to another app; the page in front asks to which one. */
    val passing = MutableStateFlow<app.relay.ui.Passing?>(null)

    sealed interface State {
        data object Opening : State
        class Open(val engine: Engine) : State
        /** The key to the data is gone with a reset of the phone's security chip. */
        data object Locked : State
        /** The chats could not be opened: a damaged database, or a full phone. [why] says which, see [app.relay.core.Trouble]. */
        class Broken(val why: Throwable) : State
    }

    /** Where the first page starts: "link" after this phone was signed out and the person wants to link it again. */
    var begin: String? = null
    /** The person chose to read the chats of a signed-out phone. */
    val reading = MutableStateFlow(false)

    val state = MutableStateFlow<State>(State.Opening)
    open val secrets: Secrets by lazy { KeystoreSecrets() }
    open val deviceName: String get() = Build.MODEL.take(40)
    val engine: Engine get() = (state.value as State.Open).engine
    val vault: Vault by lazy { openVault() }
    val notifier by lazy { Notifier(this) }
    open val calls by lazy { Calls(this) }
    /** The way for files that are too large for the service. */
    open val cables: Cables? by lazy { RtcCables(app) }
    /** Records calls on this phone, if the person wants it. */
    open val tape by lazy { Tape(this) }
    /** What the other person says in a call, as words on this phone. */
    open val captions by lazy { Captions(this) }
    open val assistant by lazy { Assistant(this) }
    /** The two free sets of stickers; tests give them a website of their own. */
    open val freeSets by lazy { FreeSets(app) }
    val voice by lazy { Voice(app, scope) }
    /** The listening room this phone is in; tests put a player without a loudspeaker in. */
    val room by lazy { ListenPlay(this) }
    open fun roomVoice(c: Context): RoomVoice = DeviceRoomVoice(c)
    val tables by lazy { Tables(this) }
    /** Google's wake-up signal; tests put a stand-in here. */
    open val pusher: Pusher by lazy { googlePush(app) }
    val delivery by lazy { Delivery(this) }
    /** Looks at the phone's step counter, if the person wants it. */
    val strides by lazy { Strides(this) }
    private val otherCalls by lazy { OtherCalls(this) }
    /** New versions of the app itself. */
    val updates by lazy { Updates(this) }
    /** The copy in the person's own cloud; tests put a folder here. */
    open val attics by lazy { Attics(app, googleGrant(app), secrets) }
    /** How many bytes recordings of calls take. They lie outside the files of the chats: the page about room only counts them. */
    @Volatile var recorded: suspend () -> Long = { 0L }

    val lock = AppLock(this)
    val assistantLock = AssistantLock()
    /** The person's own code for the app, if they do not want the phone's lock to open it. */
    val tongues by lazy { Tongues(app, scope) }
    /** Voice messages and what is dictated, into text; tests put a pretended one here. */
    open val scribe: Scribe by lazy { PhoneScribe(tongues) }
    val code by lazy { AppCode(java.io.File(app.noBackupFilesDir, "app.code"), secrets) }

    /** Set right before the vault opens Android's own file picker, which would otherwise lock it at once. */
    @Volatile var vaultStays = false

    /** The app is on screen. */
    val visible = MutableStateFlow(false)
    /** Nothing of it is in front: only a small window of a call is left, or something of Android lies over it. */
    val aside = MutableStateFlow(false)
    /** Somebody looks at a page of the app. In the small window nothing can be read or answered: what asks for an answer then comes as a notification. */
    val looked get() = visible.value && !aside.value

    protected open fun openEngine(): Engine = Store.engine(app, secrets, deviceName)
    protected open fun openVault(): Vault = Store.vault(app, secrets)

    suspend fun ready(): Engine = state.combine(MutableStateFlow(0)) { s, _ -> (s as? State.Open)?.engine }.filterNotNull().first().also { e -> e.ready.first { it } }

    fun start() {
        open()
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) { lock.back(); visible.value = true }
            override fun onResume(owner: LifecycleOwner) { aside.value = false }
            override fun onPause(owner: LifecycleOwner) { aside.value = true }
            override fun onStop(owner: LifecycleOwner) { visible.value = false; scope.launch { if (vaultStays) { vaultStays = false; delay(120_000); if (visible.value) return@launch }; vault.close() } }
        })
        app.registerActivityLifecycleCallbacks(lock.pages)
    }

    private fun open() {
        scope.launch(Dispatchers.IO) {
            var made: Engine? = null
            val e = try { openEngine().also { made = it; it.start() } } catch (_: Store.Locked) { state.value = State.Locked; return@launch } catch (x: Exception) {
                // A damaged file or a full phone: a page with a way out, never an app that ends at every start.
                made?.let { runCatching { it.stop(); it.db.close() } }
                Diary.note(Diary.Kind.CHATS_NOT_OPENED, x)
                state.value = State.Broken(x)
                return@launch
            }
            lock.begin(e)
            attics.place = { e.settings.value.atticPlace }
            if (e.settings.value.atticPlace.isEmpty()) attics.clean()
            if (attics.coming.now == null && e.settings.value.atticComing != 0L) e.save { it.copy(atticComing = 0) } // it has waited too long
            e.attic.shelf = { attics.shelf }
            e.attic.second = { attics.beyond(e.settings.value) }
            state.value = State.Open(e)
            launch(Dispatchers.Main) { run(e) }
        }
    }

    /** "Try again" on the page of chats that could not be opened. */
    fun openAgain() { if (state.value is State.Broken) { state.value = State.Opening; open() } }

    private fun run(e: Engine) {
        e.media.metered = { net.metered }
        e.media.roaming = { net.roaming }
        e.straight.cables = cables
        net.listen { e.kick(); e.straight.look() } // do not wait for the next attempt
        scope.launch { e.straight.now.map { all -> all.values.any { it.step == Straight.Step.WIFI } }.distinctUntilChanged().collect { StraightWork.plan(app, it) } }
        scope.launch(Dispatchers.IO) {
            Taken.tidy(app)
            Recorder.sweep(app)
        }
        notifier.start(e)
        calls.start(e)
        room.start(e)
        tape.start(e)
        tables.start(e)
        startTables()
        scope.launch { e.events.collect { if (it is Event.Emptied) { // a voice draft goes with the chat, and its wallpaper when it is gone altogether
            voice.drafts.drop(it.chat)
            if (e.tx { chat(it.chat) } == null) Walls.of(app).clear(it.chat)
        } } }
        scope.launch { e.dao.seenFlow().collect { all ->
            val open = all.filter { !it.hidden }.mapTo(HashSet()) { it.id }
            Talk.forget { it !in open }
            if (assistant.scope.value?.first?.let { it !in open } == true) assistant.scope.value = null
        } }
        delivery.start(e)
        strides.start(e)
        Sos.start(app, e)
        updates.start(e)
        otherCalls.start(e)
        // Connected while the app is on screen (and a moment after), during calls, uploads, live location and after a wake-up.
        // In the background only when Google does not wake this phone and the person wants messages at once: the own line.
        @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
        val lately = visible.transformLatest { v -> emit(true); if (!v) { delay(Delivery.LINGER); emit(false) } }
        val reasons = combine(delivery.viaGoogle, delivery.holding, calls.busy, room.busy) { google, held, busy, hears -> Triple(google, held, busy || hears) }
        scope.launch {
            combine(e.me, e.settings, lately, reasons) { me, s, v, (google, held, busy) -> Triple(me != null, !google && s.stayConnected && s.introDone, v || busy || held) }.distinctUntilChanged().collect { (joined, always, now) ->
                e.wanted.value = joined && (always || now)
                if (joined && now) e.kick()
                if (joined && always) LinkService.start(app) else LinkService.stop(app)
                if (joined) Backups.plan(app)
            }
        }
        scope.launch { combine(e.me, e.settings) { me, s -> me != null && s.attic }.distinctUntilChanged().collect { Attics.plan(app, it) } }
        Copies.start(app, e, scope)
        scope.launch { runCatching { if (e.me.value != null) { Backups.warn(app, e); Backups.closing(app, e) } } } // the daily job may not have run for days
        // Android drops an app's alarms when it is stopped by force, and a backup or a linked phone brings reminders that never had one here.
        scope.launch { e.me.map { it != null }.distinctUntilChanged().collect { if (it) Timers.plan(app, e) } }
        // For itself, not through "lately" above: who comes back within the moment for which the line stays open changes nothing there.
        scope.launch { visible.collect { e.look(it) } }
        scope.launch {
            var was = false
            visible.collect { v ->
                // Leaving the screen is said as well: "online" ends when the person has gone, not minutes later.
                if (v || was) e.chats.hereIAm(e.tx { friends().map { it.id } }, online = v)
                was = v
            }
        }
    }

    /** Leaves nothing behind and starts again as after installing. [keepVault]: only the vault stays, see [Store.wipe]. */
    open fun reset(keepVault: Boolean = false) {
        LinkService.stop(app)
        (state.value as? State.Open)?.engine?.let { it.stop(); it.db.close() }
        Store.wipe(app, secrets, keepVault)
        val system = app.getSystemService(android.app.ActivityManager::class.java)
        if (!keepVault) { system.clearApplicationUserData(); return }
        // Android can only clear everything. So what it would take with it goes one by one: names in the share sheet, notifications, choices.
        app.getSystemService(android.app.NotificationManager::class.java).cancelAll()
        runCatching { androidx.core.content.pm.ShortcutManagerCompat.removeAllDynamicShortcuts(app) }
        app.noBackupFilesDir.listFiles().orEmpty().forEach { if (it.name !in STAYS && !it.name.startsWith("androidx")) it.deleteRecursively() }
        java.io.File(app.applicationInfo.dataDir, "shared_prefs").list().orEmpty().filter { it.endsWith(".xml") && !it.startsWith("androidx") }.forEach { app.deleteSharedPreferences(it.removeSuffix(".xml")) }
        system.appTasks.forEach { it.finishAndRemoveTask() }
        end()
    }
    /** Nothing in memory may write back what was erased. */
    protected open fun end() = android.os.Process.killProcess(android.os.Process.myPid())
}

/** Hides the app after some time away. The phone's own lock opens it, or the person's own code ([Graph.code]). */
class AppLock(private val graph: Graph) {
    val shown = MutableStateFlow(false)
    private var leftAt = 0L
    /** Known only from the press on Home: a page of this app may still be on the screen. */
    internal var hinted = false
        private set

    internal fun begin(e: Engine) { shown.value = e.settings.value.lock && e.me.value != null }
    /** The app is away. It counts from the first sign of that. */
    internal fun left() { hinted = false; if (leftAt == 0L) leftAt = android.os.SystemClock.elapsedRealtime() }
    /** Home was pressed, or the list of the recent apps. The page itself goes a moment later, and whoever comes back before that has been away as well. */
    internal fun leaving() { if (leftAt == 0L && trip == 0L) { left(); hinted = true } }
    /** The app was not left after all: its call has a page of its own, or a film goes on in the small window. */
    internal fun stays() { if (hinted) { hinted = false; leftAt = 0 } }

    /** The pages of this app that Android shows: when the last one goes, the app is away. */
    internal val pages = object : android.app.Application.ActivityLifecycleCallbacks {
        private var many = 0
        override fun onActivityStarted(activity: android.app.Activity) { many++; if (activity !is MainActivity) stays() }
        override fun onActivityStopped(activity: android.app.Activity) { many = (many - 1).coerceAtLeast(0); if (many == 0 && !activity.isChangingConfigurations) { left(); graph.assistantLock.shut() } }
        override fun onActivityCreated(activity: android.app.Activity, savedInstanceState: android.os.Bundle?) = Unit
        override fun onActivityResumed(activity: android.app.Activity) = Unit
        override fun onActivityPaused(activity: android.app.Activity) = Unit
        override fun onActivitySaveInstanceState(activity: android.app.Activity, outState: android.os.Bundle) = Unit
        override fun onActivityDestroyed(activity: android.app.Activity) = Unit
    }

    private var trip = 0L
    /** Gone to the camera or a picker of this app, to come back with something. */
    val tripping get() = trip > 0

    /** The person goes to the phone's camera from here, to come back with a picture. */
    fun trip() { trip = android.os.SystemClock.elapsedRealtime() }
    /** The camera did not open after all. */
    fun stayed() { trip = 0 }
    /** Back from the camera. With a picture, and soon, it is the same person: nothing to ask. Otherwise as after any absence. */
    fun returned(done: Boolean) {
        val t = trip; trip = 0
        if (!(t > 0 && done && android.os.SystemClock.elapsedRealtime() - t < TRIP)) back()
        leftAt = 0; hinted = false
    }

    internal fun back() {
        if (trip > 0) return // the answer of the camera comes next, see [returned]
        val s = (graph.state.value as? Graph.State.Open)?.engine?.settings?.value ?: return
        val t = leftAt; leftAt = 0; hinted = false
        if (s.lock && t > 0 && android.os.SystemClock.elapsedRealtime() - t >= s.lockAfter * 1000L) shown.value = true
    }
    /** Opened with the code or the phone's own lock. On older phones that one has a page of its own, and coming back from it is no return. */
    fun open() { shown.value = false; leftAt = 0; hinted = false }

    private companion object { const val TRIP = 5 * 60_000L }
}
