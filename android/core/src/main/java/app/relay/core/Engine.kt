package app.relay.core

import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import java.io.IOException
import java.util.concurrent.Callable
import kotlin.random.Random

/** This phone's account. */
@Serializable
data class Me(
    val id: String, val device: Int, val server: ServerRef, val handle: String, val name: String,
    val about: String = "", val avatar: FileRef? = null, val picture: String? = null, val discoverable: Boolean = false, val admin: Boolean = false,
    val mark: String = "",
)

sealed interface Event {
    data class Incoming(val message: Message, val mention: Boolean) : Event
    data class Reacted(val message: Message, val who: String, val emoji: String) : Event
    /** A reaction to an own message was taken back. */
    data class Unreacted(val message: Message, val who: String) : Event
    data class Asked(val who: Contact) : Event
    data class Friends(val who: Contact) : Event
    /** [until]: when it goes by itself. */
    data class Story(val who: String, val until: Long? = null) : Event
    data class Call(val from: String, val device: Int, val chat: String, val signal: CallSignal, val at: Long) : Event
    data class Table(val room: Room) : Event
    /** A fleeting signal from somebody at the table [room]: never stored. */
    data class Signal(val room: String, val seat: Int, val what: String, val value: Int) : Event
    /** Something in the chat was changed, taken back or erased: what stands of it is looked at again. [seen]: the chat was read, here or on another phone, and nothing of it needs to stand any more. */
    data class Quiet(val chat: String, val seen: Boolean = false) : Event
    /** The chat was emptied or deleted, here or on another phone: what waits for it on this phone goes too. */
    data class Emptied(val chat: String) : Event
    /** The next scheduled message changed. */
    data object Planned : Event
    /** Something came of the wake-up [id] that this person asked for, or it was agreed to or refused. */
    data class Woke(val id: String) : Event
    /** What became of reminder [id], which this person set, on the phones of [who]: one of [Told]. */
    data class Nudged(val id: String, val who: List<String>, val what: Int) : Event
    /** Somebody could use some support ([on]), or took it back. */
    data class Support(val chat: String, val on: Boolean) : Event
    /** "I am here": the answer to it. */
    data class Here(val chat: String) : Event
    /** A thank-you came. */
    data class Patched(val chat: String, val patch: Patch) : Event
    /** Something about the listening room of this chat: "asked", "joined", "came", "left", "no", "old", "closed", "gone". */
    data class Listen(val chat: String, val what: String) : Event
    /** A scheduled message could not go out; the reason is in it. */
    data class Stuck(val later: Later) : Event
    /** This phone was removed from the account. */
    data object Removed : Event
}

enum class Online { OFF, CONNECTING, ON }

/** What is known about somebody right now; never stored. Keys are account ids, or "group/account" for typing in groups. */
data class Live(
    val online: Boolean = false, val seen: Long = 0, val typingUntil: Long = 0, val voice: Boolean = false, /** The last sign while online. */ val heard: Long = 0,
    /** While writing: what is made, the pace 0 to 4, whether it is being taken back, and when the last signal came (this phone's time). */
    val kind: Writes = Writes.TEXT, val pace: Int = 0, val undo: Boolean = false, val stitched: Long = 0,
    /** The other phone's time of their last message here: a signal older than that came late and is left. */
    val done: Long = 0,
    /** Which of their phones have the app on the screen. */
    val phones: Set<Int> = emptySet(),
    /** They are in another call until then, by this phone's clock; it is said again while it lasts. */
    val callUntil: Long = 0,
)

/** One database transaction. Work given to [after] starts only when everything is safely stored. */
class Tx internal constructor(dao: Dao) : Dao by dao {
    internal val later = ArrayList<() -> Unit>()
    fun after(block: () -> Unit) { later += block }
}

/**
 * The heart of the app. All state changes run one after another on one thread, inside
 * transactions. The network is only ever told about things that are already stored.
 */
class Engine(
    val db: Db, val files: Files, internal val secrets: Secrets, val deviceName: String,
    private val clock: () -> Long = System::currentTimeMillis,
    /** Runs on evenly, also while the phone sleeps and when somebody changes its clock. */
    private val steady: () -> Long = SystemClock::elapsedRealtime,
) {
    val dao = db.dao()
    private val thread = Dispatchers.IO.limitedParallelism(1)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> Log.e(TAG, "background work failed: ${e.javaClass.simpleName}"); Diary.note(Diary.Kind.BACKGROUND_FAILED, e) })

    val me = MutableStateFlow<Me?>(null)
    val settings = MutableStateFlow(Settings())
    val online = MutableStateFlow(Online.OFF)
    /** Counts the connections made: a quick reconnect can go from ON to ON before [online]'s readers look, this one always moves. */
    val connects = MutableStateFlow(0)
    val live = MutableStateFlow<Map<String, Live>>(emptyMap())
    val events = MutableSharedFlow<Event>(extraBufferCapacity = 512)
    val ready = MutableStateFlow(false)

    /**
     * When this phone was signed out: it was removed from the account, or the service no longer knows the account. 0: signed in.
     * Stored, so that a signed-out phone never tries again by itself, also after a restart.
     */
    val signedOut = MutableStateFlow(0L)

    /** Connected while somebody wants it: the app is open, or the background service runs. */
    val wanted = MutableStateFlow(false)

    /** Somebody has the app on the screen: a lost line is looked for more eagerly, see [connectLoop]. */
    private val looked = MutableStateFlow(false)
    val watched: StateFlow<Boolean> = looked
    fun look(on: Boolean) { looked.value = on; if (on) kick() }

    /** What the service said when this line opened: it can wake this phone through Google. Null: not said yet. */
    val wakeKnown = MutableStateFlow<Boolean?>(null)

    /** Everything that waited for this phone has come over the open line ("idle"); false again with the next line. */
    val caughtUp = MutableStateFlow(false)

    /** This phone can keep nothing at the moment, most often because it is full: what comes waits with the service, and the app says so. */
    val noRoom = MutableStateFlow(false)

    /** The chat on screen, so its messages are read at once and raise no notification. */
    val open = MutableStateFlow<String?>(null)
    /** The chat shown in a sheet over what is [open], as at a game table. */
    val beside = MutableStateFlow<String?>(null)
    /** The person whose page is on screen: their "online" is kept fresh as in their chat. */
    val about = MutableStateFlow<String?>(null)
    /** Whether the person of this phone is in any call, as the app sees it. Never which one, or with whom: nobody here knows. */
    val calling = MutableStateFlow(false)
    /** Whether this chat is in front of the person: what comes is read at once. */
    fun shows(chat: String) = open.value == chat || beside.value == chat

    /** Set by the app: a call with this id runs here, so its signals count also from somebody who was added to it and is no contact. */
    @Volatile var callOpen: (String) -> Boolean = { false }

    internal val crypto = Crypto(dao, ::now) { who -> current?.newIdentity(who) }
    private var current: Tx? = null
    @Volatile private var offset = 0L
    private var set = 0L to 0L // this phone's clock and the steady one when the offset was found

    val chats = Chats(this)
    val media = Media(this)
    val account = Accounts(this)
    /** The copy in the person's own cloud. */
    val stickers = Stickers(this)
    val attic = Attic(this)
    /** The person's own steps, only on this phone. */
    val walks = Walks(this)
    /** What the app invites to by itself, and how often it did. */
    val offers = Offers(this)
    val space = Space(this)
    val straight = Straight(this)
    private val inbox = Inbox(this)
    internal val finder = Finder(this)
    internal val mirror = Mirror(this)
    val joins = Joins(this)
    internal val moves = Moves(this)
    val together = Together(this)
    val wakes = Wakes(this)
    val nears = Nears(this)
    /** Old profile pictures: one's own, and those of contacts who allow it. */
    val faces = Faces(this)
    val sos = Soses(this)
    /** The rooms in which two people hear the same music. */
    val listens = Listens(this)
    val plays = Plays(this)
    /** Countdowns with a knot for each day. */
    val threads = Threads(this)

    @Volatile internal var api: Api? = null
    private val senderWake = Channel<Unit>(Channel.CONFLATED)
    private val connectWake = Channel<Unit>(Channel.CONFLATED)
    private val upkeepWake = Channel<Unit>(Channel.CONFLATED)
    private val expressLock = Mutex()

    /** Goes up with every change to what a chat shows; see `pages` in the app. */
    val shown = MutableStateFlow(0L)

    /** The server's clock, so that every phone sorts messages the same way. */
    fun now() = clock() + offset
    /** Runs on evenly, whatever happens to the clocks. */
    internal fun even() = steady()

    internal fun setServerTime(t: Long) { set = clock() to steady(); offset = t - set.first; keepOffset() }

    /** Kept, so that after Android ended the app and before the service answers, planned messages still go at the right time. */
    private fun keepOffset() { val o = offset; scope.launch { runCatching { tx { put(Kv(OFFSET, o.toString().encodeToByteArray())) } } } }

    /**
     * The answer at sign-in was late by the time it took to travel, so the clock lags a little. It is never behind a time
     * the server has named already: what somebody writes next must not appear above what is there.
     */
    internal fun atLeast(t: Long) { val lag = t - now(); if (lag > 0) { offset += lag; if (lag > 60_000) keepOffset() } }

    /** Somebody changed the phone's clock while the app was running: the common time stays what it was. */
    fun clockMoved() {
        if (set.second == 0L) return
        val wall = clock(); val even = steady()
        offset += set.first + (even - set.second) - wall
        set = wall to even
        keepOffset()
    }

    suspend fun start() {
        val (m, s) = tx {
            resetLoading()
            kv(OFFSET)?.decodeToString()?.toLongOrNull()?.let { offset = it }
            kv(ME)?.let { json.decodeFromString<Me>(it.decodeToString()) } to kv(SETTINGS)?.let { json.decodeFromString<Settings>(it.decodeToString()) }
        }
        // Half a copy, left behind when the app was ended while it was made or read.
        files.dir.parentFile?.listFiles()?.forEach { if (it.name.endsWith(".tmp") && (it.name.startsWith(Accounts.HANDING) || it.name.startsWith(Archive.ASIDE))) it.delete() }
        s?.let { settings.value = it }
        // Before 1.5 every sign of a phone counted as its person, also what it did by itself: those times are wrong.
        tx { if (kv(SEEN_RIGHT) == null) { forgetSeen(); put(Kv(SEEN_RIGHT, ByteArray(0))) } }
        tx { dropKvStarting(Plays.GUESS) }
        signedOut.value = tx { kv(OUT) }?.decodeToString()?.toLongOrNull() ?: 0
        unsure.value = tx { outboxGroups() }.toSet()
        m?.let(::use)
        if (m != null) tx { with(chats) { tellReads() } } // what was read in a large group just before the app ended
        account.resumeGaps()
        ready.value = true
        scope.launch { db.invalidationTracker.createFlow("Message", "FileRow", "Reaction", "Ballot", emitInitialState = false).collect { shown.update { n -> n + 1 } } }
        scope.launch { sendLoop() }
        scope.launch { connectLoop() }
        scope.launch { upkeepLoop() }
        scope.launch { presenceLoop() }
        scope.launch { seenLoop() }
        scope.launch { var was = settings.value; settings.collect { s -> if (!s.sameSight(was)) chats.sightChanged(was, s); was = s } }
        scope.launch { callingLoop() }
        scope.launch { askCalls() }
        media.start()
        straight.look()
    }

    fun stop() = scope.cancel()

    internal fun use(m: Me) {
        crypto.ownAccount = m.id
        if (api?.server != m.server) api = Api(m.server, ::signIn)
        me.value = m
    }

    internal fun need(): Me = me.value ?: throw IllegalStateException("no account")
    fun net(): Api = api ?: throw IllegalStateException("no server")

    suspend fun <T> tx(block: Tx.() -> T): T = withContext(thread) {
        val t = Tx(dao)
        current = t
        try {
            db.runInTransaction(Callable { t.block() })
        } finally {
            current = null
        }.also { t.later.forEach { it() } }
    }

    suspend fun save(change: (Settings) -> Settings) {
        settings.update(change) // two changes at the same moment: neither is lost
        tx { put(Kv(SETTINGS, json.encodeToString(Settings.serializer(), settings.value).encodeToByteArray())) }
    }

    internal fun Tx.saveMe(m: Me) {
        put(Kv(ME, json.encodeToString(Me.serializer(), m).encodeToByteArray()))
        after { use(m) }
    }

    fun emit(e: Event) { events.tryEmit(e) }

    /** Logs what went wrong by its kind only: an error's text could quote a message. */
    internal fun fault(what: String, x: Throwable) { Log.e(TAG, "$what: ${x.javaClass.simpleName}"); Diary.note(Diary.kindOf(what), x); onFault(x) }
    var onFault: (Throwable) -> Unit = {} // tests look closer
    /** Tests stand in for a service that refuses. */
    internal var beforeSend: suspend (List<Envelope>) -> Unit = {}
    internal var beforeDial: suspend () -> Unit = {}

    // ---- connection

    internal suspend fun signIn(a: Api): String {
        val m = need()
        val nonce = a.nonce()
        val s = a.token(m.id, m.device, nonce, secrets.sign("relay-auth-v1|token|$nonce|${m.id}|${m.device}".encodeToByteArray()))
        setServerTime(s.serverTime)
        return s.token
    }

    /** Tells the service where Google can wake this phone, or (null) that it must not. Throws [Refused] or [IOException]. */
    suspend fun wakeAt(address: String?) {
        if (address == null) net().noWake() else net().wakeAt(address)
        wakeKnown.value = address != null // the service says it by itself only when a line opens
    }

    /** The line that is open, if one is. */
    private val line = MutableStateFlow<Api.Socket?>(null)
    private val proving = Mutex()

    /** Try again now: the network came back or the person opened the app. A line that looks open has to show that it lives. */
    fun kick() { connectWake.trySend(Unit); scope.launch { prove(LOOK) } }

    /**
     * Android freezes an app it has put away, or cuts its network while the phone sleeps, without a word: the line then looks open
     * for a minute or more and nothing comes. Asks for a sign of life; without one within [ms] the line is cut, and a new one opens at once.
     */
    suspend fun prove(ms: Long) = proving.withLock {
        val asked = mono()
        val s = line.value ?: return@withLock unstick(ms)
        if (s.answers(ms) || line.value !== s) return@withLock
        connectWake.trySend(Unit)
        s.cut(asked)
        withTimeoutOrNull(5_000) { line.first { it !== s } } // from here on "connected" and "caught up" speak of the new line
    }

    /** The attempt to open a line that is running: its number, and when it began by the clock on the wall, which goes on while the phone sleeps. */
    @Volatile private var dialled = 0L
    @Volatile private var dialledAt = 0L
    private val givenUp = MutableStateFlow(0L)

    /** An attempt can hang as well: begun before the phone slept or on the network before, it would wait out its time first. A young one is let be. */
    private suspend fun unstick(ms: Long) {
        val n = dialled
        if (online.value != Online.CONNECTING || withTimeoutOrNull(ms) { online.first { it != Online.CONNECTING } } != null || dialled != n) return
        if (kotlin.math.abs(now() - dialledAt) < HUNG) return
        connectWake.trySend(Unit)
        givenUp.value = n
    }

    /**
     * Opens a line; ends with an [IOException] when [unstick] gives this attempt up, or when it has taken too long while somebody
     * looks at the app: an attempt that hangs does so for forty seconds, and the next one mostly gets through at once. Each that hung
     * gives the next one more time, for a network that only crawls.
     */
    private suspend fun dial(api: Api): Api.Socket {
        dialledAt = now()
        val n = ++dialled
        var made: Api.Socket? = null
        try {
            return coroutineScope {
                val end = launch { givenUp.first { it == n }; throw IOException("given up") }
                val late = launch { delay(PATIENCE * (hung + 1)); looked.first { it }; hung++; throw IOException("no answer") }
                beforeDial()
                api.connect().also { made = it; end.cancel(); late.cancel() }
            }
        } catch (x: Throwable) { made?.close(); throw x }
    }

    /** How long the next attempt waits after one that failed: longer each time. */
    @Volatile internal var wait = 1_000L

    /** Attempts since the last open line that were given up because nothing came. */
    @Volatile private var hung = 0

    /** The service was there and said no, as when its free day is used up: asking every few seconds would only make that worse. */
    private var refused = false

    /**
     * Before the next attempt: [wait] and a little by chance, so that not all phones come back in the same moment, but [atLeast] so long.
     * Before somebody's eyes it takes seconds, never a minute. Who asks for a line, see [kick], has it tried at once, and from there on quickly again.
     */
    private suspend fun rest(atLeast: Long = 0) {
        val long = if (looked.value && !refused) wait.coerceAtMost(SEEN) else wait
        val asked = withTimeoutOrNull(maxOf(atLeast, long + Random.nextLong(long / 2 + 1))) { connectWake.receive() } != null
        wait = if (asked) 1_000 else (wait * 2).coerceAtMost(60_000)
    }

    private suspend fun connectLoop() {
        var full = 0L // how long the next look waits while this phone can keep nothing
        while (true) {
            combine(me, wanted, signedOut) { m, w, out -> m != null && w && out == 0L }.first { it }
            online.value = Online.CONNECTING
            // A linked phone listens only once its chats and people are here: it would not know whom a message is from. Until then the service keeps everything.
            try { account.handOver(wait = true) } catch (x: CancellationException) { throw x } catch (x: Exception) {
                if (x is IOException || Trouble.storage(x)) {
                    noRoom.value = Trouble.storage(x)
                    online.value = Online.OFF
                    rest()
                    continue
                }
                fault("chats of a linked phone", x)
            }
            if (full == 0L) noRoom.value = false
            var socket: Api.Socket? = null
            try {
                val server = net().server
                socket = dial(net())
                hung = 0
                refused = false
                caughtUp.value = false
                wakeKnown.value = null
                line.value = socket
                online.value = Online.ON
                connects.update { it + 1 }
                upkeep() // planned messages held while there was no connection
                wait = 1_000
                coroutineScope {
                    val chores = launch { afterConnect() }
                    val guard = launch { combine(me, wanted, signedOut) { m, w, out -> m?.server == server && w && out == 0L }.first { !it }; socket.close() }
                    try {
                        for (f in socket.frames) { inbox.take(f, socket); if (full > 0 && (f.type == "msgs" || f.type == "idle")) { full = 0; noRoom.value = false } }
                    } finally {
                        chores.cancel()
                        guard.cancel()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                refused = e is Refused
                if (e is Refused && e.code == "device_removed") {
                    online.value = Online.OFF
                    account.removed()
                    continue
                }
                if (Trouble.storage(e)) { fault("no room for messages", e); full = (full * 2).coerceIn(ROOM_WAIT, 15 * 60_000L); noRoom.value = true }
            } finally {
                socket?.close()
                account.known = false
                online.value = Online.OFF
                caughtUp.value = false
                live.value = emptyMap()
                line.value = null
            }
            if (!wanted.value) continue
            rest(full)
        }
    }

    private suspend fun afterConnect() {
        pausedUntil = 0
        tx { retryAll(); with(finder) { tick(now()) } }
        senderWake.trySend(Unit)
        chats.hereAgain()
        tx { with(faces) { settle() } }
        media.resume()
        media.tell()
        attempt { account.syncDevices() }
        straight.look()
        threads.catchUp()
        media.catchUp() // now that this person's other phones are known, which may have a file
        attempt { topUpKeys() }
        attempt { account.syncAccount() }
        attempt { account.renewPictures() }
        scope.launch { attempt { moves.settle() } } // contacts who opened a new account
        scope.launch { attempt { account.copyFiles() } } // a new phone goes on getting its files, after a break too
    }

    internal suspend fun topUpKeys() {
        val counts = net().keyCounts()
        val up = tx { crypto.topUp(counts) } ?: return
        try { net().putKeys(up) } catch (x: Refused) { if (x.status == 400) tx { crypto.refused() }; throw x }
        tx { crypto.accepted(up) }
    }

    internal suspend fun attempt(block: suspend () -> Unit) {
        try { block() } catch (e: CancellationException) { throw e } catch (e: IOException) { Log.i(TAG, "will retry later: ${e.javaClass.simpleName}"); Diary.note(Diary.Kind.WILL_RETRY, e) }
    }

    // ---- sending

    /** Queues [body] for people. It leaves the phone when it can, in order, even days later. */
    internal fun Tx.post(
        body: Content, to: Collection<String>, guid: String = newId(), group: String? = null, chat: String? = null,
        shows: Boolean = false, ttl: Long = 0, ready: Boolean = true, again: Boolean = false, wire: String = guid,
    ) {
        val p = Packet(guid, now(), body, group, shows = shows)
        val targets = to.filter { it != need().id || to.size == 1 }
        add(Outbox(guid = guid, wire = wire, packet = json.encodeToString(Packet.serializer(), p), targets = targets.joinToString(","), ttl = ttl, chat = chat, shows = shows, ready = ready, again = again))
        after { wakeSender() }
    }

    internal fun wakeSender() { senderWake.trySend(Unit) }

    private suspend fun sendLoop() {
        var alarm: Job? = null
        for (x in senderWake) {
            alarm?.cancel()
            try {
                drain()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fault("sending stopped", e)
            }
            val next = tx { nextOutboxAt() } ?: continue
            alarm = scope.launch { delay(maxOf(next - now(), pausedUntil - mono(), 1_000L)); wakeSender() }
        }
    }

    /** The message on its way at this moment: the others may have it before this phone hears so. */
    @Volatile private var leaving: String? = null
    private val begun = now()

    /** Whether nobody can have this message yet. In doubt it is no: then taking it back is told to the others as well. */
    internal fun Tx.stillHere(m: Message): Boolean {
        val row = outboxOf(m.guid) ?: return false
        return m.state != SendState.SENT && row.tries == 0 && (!row.ready || leaving != m.guid && m.at >= begun)
    }

    /** The service asked for a rest, or has a fault: until then nothing is sent, by the clock that only goes forward. */
    @Volatile private var pausedUntil = 0L
    /** The person asks for it now. */
    internal fun noPause() { pausedUntil = 0 }

    private suspend fun drain() {
        var after = 0L
        while (me.value != null && mono() >= pausedUntil) {
            val row = tx { nextOutbox(now(), after)?.also { leaving = it.guid } } ?: return
            after = row.id
            // Something of the same chat that was written before it still waits for its next try: it goes after that, never past it.
            if (tx { waitsBefore(row.id, row.targets, row.chat)?.also { update(row.copy(nextAt = it)) } } != null) { leaving = null; continue }
            try {
                deliver(row)
            } catch (e: Refused) {
                tx {
                    // Refused for what it is: kept, so that "Try again" sends this very message once the cause is gone.
                    if (e.status == 400 || e.status == 413) { if (row.shows) { update(row.copy(nextAt = Outbox.NEVER)); failed(row.guid); because(row.guid, if (e.status == 413) WHY_LARGE else WHY_REFUSED) } else dropOutbox(row.id) }
                    else { later(row); if (row.shows && limited(e)) because(row.guid, WHY_LIMIT) }
                }
                if (e.status == 401 || e.status == 403) return
                if (e.status == 429 || e.status >= 500 && e.status != 507) { // 507 may be about one person whose box is full: the others go on
                    pausedUntil = mono() + (5_000L shl row.tries.coerceAtMost(4))
                    return
                }
            } catch (x: BadKeys) {
                fault("keys of somebody", x)
                // What is for others goes on. The rest of a message that the others have is given up after a hundred tries; one for this person alone goes on waiting.
                tx { if (row.chat == null && row.tries >= BAD_TRIES) dropOutbox(row.id) else update(row.copy(tries = row.tries + 1, nextAt = now() + (5_000L shl row.tries.coerceAtMost(12)))) }
            } catch (_: IOException) {
                tx { later(row) }
                return // no network: everything else waits as well
            } finally {
                leaving = null
            }
        }
    }

    private fun Tx.later(row: Outbox) = update(row.copy(tries = row.tries + 1, nextAt = now() + (5_000L shl row.tries.coerceAtMost(7))))

    /** This phone's changes of groups that were sent, or may have been, without an answer from the service yet. */
    private val unsure = MutableStateFlow<Set<String>>(emptySet())

    /**
     * What others changed in a group can only be put in order with this phone's own changes once it is known when the service got those
     * (see [Groups]). Its answer may come after their news, or be lost with the connection: then it is asked for once more, before the news is read.
     */
    internal suspend fun settled() {
        val open = unsure.value.ifEmpty { return }
        tx { open.forEach { hurry(it) } }
        wakeSender()
        withTimeoutOrNull(8_000) { unsure.first { it.isEmpty() } }
        unsure.value = emptySet()
    }

    private suspend fun deliver(row: Outbox) {
        val packet = json.decodeFromString(Packet.serializer(), row.packet)
        if (packet.body !is GroupState) return deliver(row, packet)
        unsure.update { it + row.guid }
        try {
            deliver(row, packet)
        } catch (x: IOException) {
            if (x is Refused) unsure.update { it - row.guid } // the service does not have it
            throw x
        }
        unsure.update { it - row.guid }
    }

    private suspend fun deliver(row: Outbox, packet: Packet) {
        val to = row.targets.split(',').filter { it.isNotEmpty() }
        val files = if (row.wire != row.guid && !row.shows || tx { sent(row.wire) != null }) emptyList() else when (val b = packet.body) { // sent again, or to somebody who was held back
            is Text -> b.files.map { it.blob }
            is StoryPost -> listOfNotNull(b.file?.blob)
            is ThreadPart -> listOfNotNull(b.file?.blob)
            else -> emptyList()
        }.filter { it.isNotEmpty() }
        // Written before this phone heard that only admins write now: everybody would leave it aside, so it is said instead.
        fun Tx.late(at: Long) = row.shows && packet.body.new && packet.group?.let { chat(it) }?.let { with(chats) { silenced(it, need().id, at) } } == true
        fun Tx.leftAside() { message(row.guid)?.let { update(it.copy(state = SendState.FAILED)); because(row.guid, WHY_ADMINS); refresh(it.chat) } }
        if (tx { (sent(row.wire) == null && late(now())).also { if (it) { leftAside(); dropOutbox(row.id) } } }) return
        val pushed = push(to, packet, row.wire, row.chat, row.ttl, files)
        val ts = pushed.ts; val held = pushed.held
        atLeast(ts)
        tx {
            val first = sent(row.wire) == null
            put(Sent(row.wire, row.guid, row.packet, row.targets, row.chat, now()))
            if (packet.body is ThreadPart) after { upkeep() } // its day may have come while its photo was on the way
            if (row.chat != null || need().id in to) with(account) { missed(need().id, need().device, ts, row.wire, if (row.chat != null) packet.copy(chat = row.chat) else packet) }
            (packet.body as? GroupState)?.let { b -> packet.group?.let { with(chats) { reached(it, b, ts) } } }
            val lost = pushed.gone.filter { it != need().id }
            lost.forEach { accountGone(it) }
            (packet.body as? Want)?.takeIf { lost.isNotEmpty() }?.let { b -> with(finder) { gone(b, lost) } }
            if (row.shows) {
                dropKv(WHY + row.guid)
                if (packet.group == null && lost.isNotEmpty()) { failed(row.guid); because(row.guid, WHY_GONE) }
                else if (first && late(ts)) leftAside()
                else if (held.isEmpty() || packet.group != null) { sentAt(row.guid, ts, first); if (first) keepBelow(row.guid, ts) } else failed(row.guid)
                message(row.guid)?.let { refresh(it.chat); if (it.timer > 0) after { upkeep() } }
            }
            // Bad keys: tried again after pauses that grow to hours, see [drain].
            val bad = if (row.tries < BAD_TRIES) pushed.bad else emptySet()
            if (held.isEmpty() && bad.isEmpty()) dropOutbox(row.id)
            else update(row.copy(targets = (held + bad).joinToString(","), nextAt = if (bad.isEmpty()) Outbox.NEVER else now() + (5_000L shl row.tries.coerceAtMost(12)), tries = if (bad.isEmpty()) row.tries else row.tries + 1, chat = null))
        }
    }

    /** [gone]: accounts that the service no longer has; nothing can reach them. [bad]: whose keys are no good at the moment; they are tried again later. */
    private class Pushed(val ts: Long, val held: List<String>, val gone: List<String> = emptyList(), val bad: Set<String> = emptySet())

    /** What the service has as the keys of somebody does not fit together, so nothing can be encrypted for them. The others get their message. */
    internal class BadKeys(cause: Throwable) : Exception(cause)

    /** Why a message of this person did not go, or waits; see [WHY]. Gone once it went. */
    internal fun Tx.because(guid: String, why: String) = put(Kv(WHY + guid, why.encodeToByteArray()))

    internal fun limited(e: Refused) = e.status == 429 || e.status == 507 || e.code == "quota_exceeded" || e.code == "rate_limited"

    /** The service answered that this account no longer exists: the chat says so, and nothing more is written there. */
    private fun Tx.accountGone(who: String) {
        with(threads) { lost(who) }
        val c = contact(who) ?: return
        if (c.bond != Bond.FRIEND && c.bond != Bond.ASKING) return
        put(c.copy(bond = Bond.STRANGER))
        put(Kv(Moves.WAS + who, c.bond.toString().encodeToByteArray())) // should they open a new account with the same identity
        if (chat(who) != null) with(chats) { notice(who, Notice("gone", listOf(who))) }
    }

    /**
     * Encrypts for every device of every person and hands the copies to the server. The
     * server answers with corrections when somebody added or removed a phone meanwhile.
     */
    private suspend fun push(to: List<String>, packet: Packet, wire: String, chat: String?, ttl: Long, files: List<String> = emptyList()): Pushed {
        val m = need()
        val a = net()
        var people = to
        val gone = ArrayList<String>()
        val bad = LinkedHashSet<String>()
        // A phone that was just linked, or was away while another one was: that one gets its copy as well.
        if ((chat != null || m.id in to) && !account.known && tx { devices(m.id).none { it.device != m.device } }) account.knowDevices()
        repeat(6) {
            // Whom nothing can be sent to yet: several are asked for at a time, for a hundred one after the other would take ten seconds.
            val lacking = tx { people.filter { devices(it).isEmpty() && it != m.id || cold(it).isNotEmpty() } }
            val lost = lacking.chunked(8).flatMap { part ->
                coroutineScope { part.map { who -> async { try { who.takeUnless { reach(it) } } catch (x: BadKeys) { if (people.size == 1) throw x; fault("keys of somebody", x); synchronized(bad) { bad += who }; null } } }.awaitAll() }
            }.filterNotNull()
            gone += lost
            people = people - lost.toSet() - bad
            // Another phone of this person whose keys are no good does not hold the others up either.
            val mine = chat != null && m.id !in bad && try { reach(m.id) } catch (x: BadKeys) { fault("keys of an own phone", x); false }
            val all = if (mine) (people + m.id).distinct() else people
            var held = emptyList<String>()
            val envelopes = tx {
                if (all.any { cold(it).isNotEmpty() }) return@tx null // a session ended in this very moment
                held = people.filter { (contact(it)?.changedAt ?: 0) > 0 }
                val plain = packet.toBytes()
                fun copies(who: String, bytes: ByteArray) = devices(who).filter { who != m.id || it.device != m.device }.map {
                    val s = crypto.seal(m.id, m.device, who, it.device, bytes)
                    Envelope(wire, who, it.device, it.registration, s.kind, s.body.std(), ttl = ttl, wake = Wake.of(packet.body))
                }
                (people - held.toSet()).flatMap { copies(it, plain) } + if (!mine) emptyList() else copies(m.id, packet.copy(chat = chat).toBytes())
            } ?: return@repeat
            if (envelopes.isEmpty()) return Pushed(now(), held, gone, bad - m.id)
            try {
                beforeSend(envelopes)
                // While somebody is held back the service must not forget the files after the others: they stay their thirty days.
                return Pushed(a.send(envelopes, if (held.isEmpty() && bad.isEmpty()) files else emptyList()), held, gone, bad - m.id)
            } catch (e: Refused) {
                if (e.code != "device_mismatch") throw e
                for (x in Api.mismatches(e)) {
                    tx { (if (x.gone) devices(x.account).map { it.device } else x.extra + x.stale).forEach { crypto.forget(x.account, it) } }
                    if (x.gone) { people = people - x.account; gone += x.account }
                    else if (x.missing.isNotEmpty() || x.stale.isNotEmpty()) try { meet(x.account, x.missing + x.stale) } catch (b: BadKeys) { if (people.size == 1 && x.account != m.id) throw b; fault("keys of somebody", b); bad += x.account; people = people - x.account }
                }
            }
        }
        throw IOException("devices keep changing")
    }

    /** The phones of [who], without this one, for which nothing can be encrypted at the moment. */
    private fun Tx.cold(who: String) = need().let { m -> devices(who).map { it.device }.filter { (who != m.id || it != m.device) && !crypto.ready(who, it) } }

    /** Sees to it that every known phone of [who] can get something. False when the account no longer exists. */
    private suspend fun reach(who: String): Boolean {
        val (known, cold) = tx { devices(who).size to cold(who) }
        if (who == need().id) { if (cold.isNotEmpty()) meet(who, cold); return true }
        if (known == 0 || cold.size == known) return meet(who, emptyList())
        if (cold.isNotEmpty()) meet(who, cold)
        return true
    }

    /** Fetches keys and starts sessions. False when the account no longer exists. */
    internal suspend fun meet(who: String, devices: List<Int>): Boolean {
        val b = try {
            net().bundles(who, devices)
        } catch (e: Refused) {
            if (e.status == 404) return false
            throw e
        }
        tx {
            val m = need()
            try { crypto.meet(m.id, m.device, who, b) } catch (x: Exception) { throw if (Trouble.storage(x)) x else BadKeys(x) }
            val there = b.devices.orEmpty().map { it.device }.toSet() // asked for and not there any more: removed meanwhile
            devices.ifEmpty { this.devices(who).map { it.device } }.filter { it !in there && (who != m.id || it != m.device) }.forEach { crypto.forget(who, it) }
        }
        return !b.devices.isNullOrEmpty() || who == need().id
    }

    /** Hints such as "typing". Lost when the other phone is not connected, and that is fine. */
    /** Fleeting signals sent since the start: each is one request to the service, which the free plan counts. */
    @Volatile internal var hints = 0
    fun whisper(to: Collection<String>, body: Content, group: String? = null) {
        if (online.value != Online.ON) return
        scope.launch {
            attempt {
                val m = need()
                val p = Packet(newId(), now(), body, group)
                val e = tx {
                    val plain = p.toBytes()
                    to.filter { it != m.id }.flatMap { who -> devices(who).filter { crypto.ready(who, it.device) }.map {
                        val s = crypto.seal(m.id, m.device, who, it.device, plain)
                        Envelope(p.id, who, it.device, it.registration, s.kind, s.body.std(), ephemeral = true)
                    } }
                }
                if (e.isNotEmpty()) { hints++; net().send(e) }
            }
        }
    }

    /** Call signals: in order, at once, and pointless after [ttl] seconds. Throws when they cannot be sent. */
    suspend fun express(to: List<String>, body: Content, group: String? = null, ttl: Long = 60, sync: String? = null) = expressLock.withLock {
        var left = 3
        while (true) {
            try {
                push(to, Packet(newId(), now(), body, group), newId(), sync, ttl)
                return@withLock
            } catch (e: IOException) {
                if (--left == 0 || e is Refused && e.status < 500) throw e
                delay(700)
            }
        }
    }

    /** A signal that is still worth something later, such as "you were called". Waits like a message. */
    suspend fun later(to: List<String>, body: Content, group: String? = null, ttl: Long) = tx { post(body, to, group = group, ttl = ttl) }

    // ---- keys that change

    private fun Tx.newIdentity(who: String) {
        val c = contact(who) ?: return
        put(c.copy(verified = false, changedAt = if (c.verified) now() else 0))
        if (chat(who) != null) with(chats) { notice(who, Notice("key", listOf(who))) }
    }

    suspend fun safety(who: String): Crypto.Safety? = tx { crypto.safety(need().id, who) }
    suspend fun safetyMatches(who: String, scanned: ByteArray): Boolean = tx { crypto.safetyMatches(need().id, who, scanned) }

    /** The person looked at the new safety number and wants to go on. */
    suspend fun acceptIdentity(who: String, verified: Boolean) = tx {
        contact(who)?.let { put(it.copy(changedAt = 0, verified = verified)) }
        release(who)
        after { wakeSender() }
    }

    // ---- things that end by themselves

    fun upkeep() { upkeepWake.trySend(Unit) }

    private suspend fun upkeepLoop() {
        while (true) {
            var next = now() + 6 * HOUR
            try {
                next = minOf(next, tx {
                    val t = now()
                    expired(t).groupBy { it.chat }.forEach { (chat, all) -> all.forEach { with(chats) { erase(it.guid) } }; refresh(chat); after { emit(Event.Quiet(chat)) } }
                    oldStories(t).forEach { with(chats) { eraseStory(it.guid) } }
                    chats().filter { it.until in 1..t }.forEach { with(chats) { eraseChat(it.id, true) } }
                    if (me.value != null) with(chats) { releaseDue(t) }
                    dropOldSent(t - 3 * DAY)
                    dropOldParked(t - DAY)
                    // The service keeps a message thirty days for a phone that does not come: after that, nobody will get it.
                    undelivered(t - UNDELIVERED).forEach { g -> message(g)?.let { update(it.copy(state = SendState.FAILED)); because(g, WHY_UNDELIVERED); refresh(it.chat) } }
                    if (me.value != null) with(finder) { tick(t) }
                    if (me.value != null) with(together) { askOnce() }
                    with(threads) { tick(t) }
                    listOfNotNull(with(threads) { nextAt(t) }, nextExpiry(), nextStoryEnd(), nextRoomEnd(), nextLater()).minOrNull() ?: Long.MAX_VALUE
                })
                media.sweep()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "upkeep: ${e.javaClass.simpleName}"); Diary.note(Diary.Kind.UPKEEP_FAILED, e)
            }
            withTimeoutOrNull((next - now()).coerceIn(500, 6 * HOUR)) { upkeepWake.receive() }
        }
    }

    internal fun touch(key: String, change: (Live) -> Live) = live.update { all -> val n = change(all[key] ?: Live()); all + (key to if (n.online) n.copy(heard = now()) else n) }

    /** "Online" without a sign for this long has gone: the other phone may have died without a word. */
    @Volatile internal var presenceLimit = 90_000L

    /**
     * Lets "online" run out, and renews this phone's own sign for the person of the chat on screen, so that both see each other
     * while they talk. Other chats cost the service nothing.
     */
    private suspend fun presenceLoop() {
        var told = 0L
        while (true) {
            delay((presenceLimit / 6).coerceIn(200, 15_000))
            val t = now()
            live.update { all -> if (all.values.none { it.online && t - it.heard > presenceLimit }) all else all.mapValues { (_, v) -> if (v.online && t - v.heard > presenceLimit) v.copy(online = false, seen = v.heard, typingUntil = 0, phones = emptySet()) else v } }
            val chat = beside.value ?: open.value ?: about.value ?: continue
            if (!looked.value) continue // nobody looks: a phone that was only woken says nothing of its person
            if (t - told < 60_000 || online.value != Online.ON) continue
            told = t
            if (tx { contact(chat)?.bond } == Bond.FRIEND) chats.hereIAm(listOf(chat))
        }
    }

    /**
     * Tells the service when the app comes on the screen and when it leaves it, and who may know: it keeps that one time, so that it is
     * right also for somebody whose phone was off just then. Who hides it names nobody, and nothing is kept.
     */
    private suspend fun seenLoop() {
        var on: Api.Socket? = null // the line on which this phone said that somebody is here
        combine(looked, settings, dao.friendsFlow().map { all -> all.map { it.id }.sorted() }.distinctUntilChanged(), line) { l, s, who, at -> Here(l, who.filter { s.shows(it, true) }.take(1_000), at) }
            .distinctUntilChanged().collect { h ->
                val at = h.line ?: return@collect
                if (h.look) { on = at; at.seen(true, h.who) } else if (on === at) { on = null; at.seen(false, emptyList()) }
            }
    }

    /** Says that the person of this phone is in a call, again and again while it lasts, so that it runs out by itself when this phone dies. */
    private suspend fun callingLoop() = combine(calling, settings.map { it.showsAny && it.inCall }.distinctUntilChanged(), line) { c, may, at -> Triple(c, may, at) }.distinctUntilChanged().collectLatest { (c, may, at) ->
        if (at == null) return@collectLatest
        at.busy(if (!may) -1 else if (c) CALL_LASTS else 0)
        while (may && c) { delay(CALL_LASTS * 500L); at.busy(CALL_LASTS) }
    }

    /** While somebody looks at a chat, or at the page of a person: is that one in another call? Their phone may sleep, and is then asked. */
    private suspend fun askCalls() = combine(combine(open, beside, about) { o, b, a -> b ?: o ?: a }, looked, settings, line) { who, l, s, at -> if (l && who != null && s.shows(who, true) && at != null) who to at else null }
        .distinctUntilChanged().collectLatest { x ->
            val (who, at) = x ?: return@collectLatest
            if (tx { contact(who)?.bond } != Bond.FRIEND) return@collectLatest
            while (true) { at.askBusy(who); delay(60_000) }
        }

    /** What the service says of the calls of others: how much longer each lasts, 0: it is over. */
    fun inCalls(of: Map<String, Long>) = live.update { all -> all + of.map { (who, left) -> who to (all[who] ?: Live()).copy(callUntil = if (left > 0) now() + left.coerceAtMost(7_200_000) else 0) } }

    private data class Here(val look: Boolean, val who: List<String>, val line: Api.Socket?)

    companion object {
        /** The times in Contact.seenAt are only of people who looked at their app. */
        private const val SEEN_RIGHT = "seenRight"
        /** So many seconds "in a call" stands without being said again. */
        private const val CALL_LASTS = 90
        internal const val TAG = "relay"
        internal const val ME = "me"
        internal const val OFFSET = "serverOffset"
        internal const val SETTINGS = "settings"
        internal const val OUT = "signedOut"
        const val HOUR = 3_600_000L
        /** A phone that is full looks again after this long, then after longer and longer, or when the app is opened. */
        private const val ROOM_WAIT = 15_000L
        /** How long a line that looks open has to show that it lives: when the app is opened or the network changes (a slow network may take its time) … */
        const val LOOK = 6_000L
        /** … and after a wake-up, when the service has already waited for this phone in vain. */
        const val WOKEN = 3_000L
        /** The longest pause between two attempts while somebody looks at the app. */
        private const val SEEN = 5_000L
        /** How long the first attempt may take before somebody's eyes; the second twice as long, and so on. */
        private const val PATIENCE = 15_000L
        /** An attempt to connect that is older than this and still waits is not merely slow. */
        const val HUNG = 10_000L
        const val DAY = 24 * HOUR
        /** So many people a group can have when everybody's app is new enough, see [Chats.together]. */
        const val MAX_GROUP = 100
        /** So many it can always have: an app from before takes no news of a larger one. Above it no phone says that somebody types, and receipts are gathered. */
        const val SMALL_GROUP = 50
        private const val BAD_TRIES = 100
        /** Before a message id: why it did not go. */
        const val WHY = "why/"
        const val WHY_ADMINS = "admins"
        const val WHY_LARGE = "too_large"; const val WHY_REFUSED = "refused"; const val WHY_LIMIT = "limit"; const val WHY_GONE = "gone"; const val WHY_UNDELIVERED = "undelivered"; const val WHY_UPLOAD = "upload"
        const val UNDELIVERED = 30 * DAY
    }
}
