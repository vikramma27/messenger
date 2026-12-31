package app.relay.calls

import android.content.Intent
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.relay.Graph
import app.relay.core.Bond
import app.relay.core.CallEnd
import app.relay.core.CallRow
import app.relay.core.CallSignal
import app.relay.core.GameInvite
import app.relay.core.ChatKind
import app.relay.core.Engine
import app.relay.core.Event
import app.relay.core.Ice
import app.relay.core.Turn
import app.relay.core.newId
import app.relay.work.Volume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

enum class Stage { ASKING, CALLING, JOINING, ON, LOST, OVER }
enum class Place { ASKED, RINGING, JOINING, ON, LOST, GONE }

/** Another person in a call. Each pair of phones has its own connection; no server mixes or sees anything. */
@Stable
class Seat(val who: String, val name: String, val avatar: String?) {
    var device by mutableIntStateOf(0) // the phone they answered with
    var place by mutableStateOf(Place.ASKED)
    var muted by mutableStateOf(false)
    var camera by mutableStateOf(false)
    /** They have put the call on hold: an ordinary phone call goes before it. */
    var held by mutableStateOf(false)
    var level by mutableFloatStateOf(0f)
    /** How loud they were in the last seconds, as it arrives. */
    val voice = Voice()
    var weak by mutableStateOf(false)
    /** Their camera is on, but their picture rests: the line from them to here is weak. */
    var rests by mutableStateOf(false)
    /** This phone's picture does not go to them now: the line is weak, or they are without video ([unwanted]). */
    var unsent by mutableStateOf(false)
        internal set
    var unwanted by mutableStateOf(false)
        internal set
    /** They say that the call goes over their small relay, which only carries voices. */
    var voices by mutableStateOf(false)
        internal set
    /** Since when there is a better way than the small relay; 0: there is none. */
    internal var better = 0L
    internal var line = WeakLine()
    /** Since when this phone tries to reach theirs. */
    internal var tried = 0L
    /** Their connection did not say how it is: it is left alone until then. */
    internal var askAfter = 0L
    var picture by mutableStateOf<Any?>(null)
    @Volatile internal var wire: Wire? = null
    /** Another phone of the call passes on between them and this one: its name; empty: they are reached straight. */
    var through by mutableStateOf("")
        internal set
    @Volatile internal var passed = false
    /** The port at which they are reached that way, and since when there is a better one. */
    internal var side: java.net.InetSocketAddress? = null
    internal var straight = 0L
    internal val waiting = ArrayList<Ice>() // came before the connection was there
    internal var lostAt = 0L
    /** They are rung until then (elapsedRealtime); each ask begins its own time, so an older one never ends a newer. */
    internal var until = 0L
    /** This phone rang them: when they do not come, it is the one that tells them of the call. */
    internal var rung = false
    /** When this phone stopped waiting for them (elapsedRealtime): their phone may have come on late and still ring. */
    internal var given = 0L
    /** They show the call at a game table: the pictures they show are small. */
    var small by mutableStateOf(false)
    /** The size, in pixels of its longer side, of the largest picture of this phone that they show; 0: as large as it comes. */
    internal var want = 0
    /** The size at which they show this phone's picture now, as "seen" says it, and whether they do not show it at all. */
    internal var view = 0
    internal var unseen = false
    /** The larger side of what this phone needs to send them; 0: as large as it comes. */
    internal val ask get() = if (want > 0 && view > 0) minOf(want, view) else maxOf(want, view)
    /** What this phone told them last of how it shows their picture, and since when it does not show it. */
    internal var told = ""
    internal var hid = 0L
    /** Whether their picture stutters here though nothing is lost on the way; null: none comes, or it is not known. */
    internal var poor: Boolean? = null
    /** This phone does not keep up with so many pictures: theirs rests here, until they speak. */
    var spared by mutableStateOf(false)
        internal set
    val shown get() = camera && picture != null && !spared
    /** They have captions on: what this person says is written on their phone. Which ones, or empty. */
    var reads by mutableStateOf("")
        internal set
    /** What their app can do in a call, as their signals say it ([CallSignal.can]). */
    var can by mutableIntStateOf(0)
        internal set
    val here get() = device != 0 && place != Place.GONE
}

@Stable
class Call(val id: String, val chat: String, val group: Boolean, val mine: Boolean, val caller: String, val title: String, val avatar: String?, val startedAt: Long, video: Boolean) {
    var stage by mutableStateOf(if (mine) Stage.CALLING else Stage.ASKING)
    var video by mutableStateOf(video) // began as, or became, a video call
    var camera by mutableStateOf(false)
    var front by mutableStateOf(true)
    var muted by mutableStateOf(false)
    /** Android or a headset has muted it, not the person in the app: only that may be lifted from there. */
    internal var hushed = false
    /** Where the sound went when it was muted from there: only the same device lifts it. */
    internal var hushedAt: Route.Way? = null
    var held by mutableStateOf(false)
    /** An ordinary call of the phone has the sound since then (elapsedRealtime; 0: none has), and it was the app that saw it, not Android that said so. */
    internal var simAt = 0L
    internal var bySight = false
    /** The one rule for this phone's voice: it goes out while the call runs and is neither muted nor on hold. Nothing else opens the microphone. */
    internal val speaks get() = !muted && !held && stage != Stage.OVER && stage != Stage.ASKING
    /** This phone's own voice, as its microphone hears it. */
    val voice = Voice()
    /** Somebody else is heard right now: their sound from the loudspeaker must not pass for one's own voice. */
    @Volatile internal var echo = false
    // ---- what is written during the call (CallWords.kt); it is here so that turning the phone or the small window loses nothing
    /** Words begun and not sent; when the call ends they wait in the chat. */
    var draft by mutableStateOf("")
    var writing by mutableStateOf(false)
    /** Messages of the chat after this one belong to the call; -1: the page was not shown yet. */
    internal var from by mutableLongStateOf(-1L)
    /** The newest message that has made its small sound. */
    internal var heard = 0L
    /** What had its time on the page. */
    internal val told = mutableStateListOf<String>()
    /** The page of the call was left, and nobody has looked yet what was seen in the chat meanwhile: nothing is shown as new until then. */
    internal var away by mutableStateOf(false)
    /** The phone is locked under the page of the call: nothing that was written is shown. */
    var shut by mutableStateOf(false)
    /** Begun words went into the chat when the call ended. */
    var kept by mutableStateOf(false)
        internal set
    /** Over a locked phone the page must not say whose call this is (a hidden chat, or ringing at "Nothing"): set by the call page. */
    var veiled by mutableStateOf(false)
    /** The name, picture and colour the page may show now. */
    val name get() = if (veiled) "Contact" else title
    val face get() = if (veiled) null else avatar
    val key get() = if (veiled) "" else chat
    var since by mutableLongStateOf(0) // elapsedRealtime when the first person was heard
    var note by mutableStateOf("")
    /** What the other person says, as words on this phone ([Captions]). */
    val captions = Written()
    /** "camera" or "microphone": Android refused it, and the page says so with the way to the settings. */
    var denied by mutableStateOf("")
    /** This phone sends its screen instead of the camera. */
    var sharing by mutableStateOf(false)
    /** The camera should be on, but the phone did not give it. */
    var wanted = false
    /** "Video only on Wi-Fi", and this phone is on mobile data: it sends no picture and wants none. */
    var offWifi by mutableStateOf(false)
        internal set
    /** The call goes over this phone's small relay, or may do so: it only carries voices. */
    var small by mutableStateOf(false)
        internal set
    /** Over the small relay of one of the two phones no picture goes, in neither direction. */
    val reserve get() = small || seats.any { it.voices }
    internal var asked = false
    /** The small relay, once it was asked for, and when a better way was last looked for. */
    internal var extra: Turn? = null
    internal var sought = 0L
    /** This phone passes on between so many pairs of others. */
    var helps by mutableIntStateOf(0)
        internal set
    /** More people than a call with pictures may have: everybody's camera waits, and the voices go on. */
    var crowded by mutableStateOf(false)
        internal set
    internal val filmless get() = offWifi || reserve || crowded
    /** Somebody in the call has an older app: then its limits hold for all. */
    val old get() = others.any { it.can < 1 }
    /** How many people it may hold, and with how many of them there are pictures. */
    val most get() = if (old) Calls.OLD_PEOPLE else Calls.PEOPLE
    val films get() = if (old) Calls.OLD_VIDEO else Calls.VIDEO_PEOPLE
    /** What the note says of who does not see this phone. */
    internal var blind = ""
    /** It filmed when the call was put on hold, and films again afterwards. */
    internal var filmed = false
    /** Since when it waits for a better way (elapsedRealtime). */
    internal var pausedAt = 0L
    /** This person had chosen to be seen, whether or not the camera was on in the end; [video] also counts the pictures of the others. */
    internal val chosen get() = camera || wanted || filmed || denied == "camera"
    /** The camera was wanted from the start, and another app had it. */
    internal var taken = false
    /** When this phone rang or answered (elapsedRealtime). */
    internal var begun = 0L
    /** "Call again" was tapped on the last page: it stays until the new call begins or the person closes it (whom to ring may be asked first). */
    internal var stays = false
    var answeredAt = 0L
    /** Rings quietly, because another call runs: declining or not answering tells the caller "busy". */
    var soft = false
    /** It rang while the phone was locked and not allowed to fill the screen. */
    var unseen = false
    /** A game table set up from this call: everybody in it is asked to sit down. */
    var table by mutableStateOf<TableAsk?>(null)
    /** The answers to one's own table: who comes (true) and who said not now (false), by account. */
    var answers by mutableStateOf<Map<String, Boolean>>(emptyMap())
    /** An answer has just come: it is said for a moment ([Calls.NEWS]), then the line shows the call's time again. */
    var answered by mutableStateOf(false)
    internal var saying: Job? = null
    /** The game table this phone shows instead of the call page. */
    var atTable by mutableStateOf<String?>(null)
    /** The table this phone sat down at when it was asked: that ask is answered, even while the call page is in front again. */
    var sat by mutableStateOf<String?>(null)
    /** The tables this phone has been at during this call. */
    internal var been by mutableStateOf<Set<String>>(emptySet())
    /** The tables this person does not want to come to: nobody's waiting there is asked about again. */
    internal var refused by mutableStateOf<Set<String>>(emptySet())
    /** The longer side, in pixels, of the largest picture the table shows now; 0 while nothing is measured. */
    internal var fit = 0
    internal var saving = false
    internal val effort = Effort()
    /** Whose pictures are shown when not all of them can be. */
    internal var few = emptyList<String>()
    internal var saved: Job? = null
    val seats = mutableStateListOf<Seat>()
    val others get() = seats.filter { it.here }
    /** How many are in the call or still rung: a table waits for them. */
    val expected get() = seats.count { it.place != Place.GONE }
    val weak get() = others.any { it.weak }
    /** Everybody else has put the call on hold: nobody hears this phone, and it hears nobody. */
    val rests get() = others.let { all -> all.isNotEmpty() && all.all { it.held && it.place == Place.ON } }
    /** On hold here or there: the page and the note say so, and no clock runs beside it. */
    val waits get() = held || rests
    /** More than two people: a group, or somebody was added. */
    val many get() = group || seats.size > 1
}

/** A table set up from a call. [seated]: the call was started from a table where the people already sit. */
@Immutable
class TableAsk(val room: String, val secret: String, val kind: String, val by: String, val mine: Boolean, val seated: Boolean, /** Who asked; empty for one's own. */ val from: String = "",
    /** Not asked by a word in the call: somebody is at the table and waits, see [tableOf]. */ val waits: Boolean = false, /** They played there, and wish for another round. */ val again: Boolean = false)

/** A call that goes on in a group without this phone: it can be joined. */
@Immutable
class Live(val call: String, val chat: String, val title: String, val avatar: String?, val people: List<String>, val video: Boolean, val at: Long, val until: Long, /** What the oldest app in it can do ([CallSignal.can]). */ val can: Int = 0) {
    val most get() = if (can < 1) Calls.OLD_PEOPLE else Calls.PEOPLE
    val full get() = people.size >= most
}

/** What a group may do: everybody in it rings this phone, or only contacts. */
object GroupRing { const val EVERYBODY = 0; const val CONTACTS = 1 }

/** When calls use less data. */
object Saver { const val OFF = 0; const val MOBILE = 1; const val ALWAYS = 2 }

/** What moves sound and pictures. Tests use one without a camera and a microphone. */
interface Studio {
    suspend fun open()
    fun wire(turn: Turn?, relayOnly: Boolean, on: Wire.Events): Wire
    fun mic(on: Boolean)
    fun sound(on: Boolean)
    /** How strongly the others are heard, 0 to 1. A recording keeps them as they came. */
    fun loud(part: Float) {}
    /** False when there is no camera or another app has it. */
    fun camera(on: Boolean, front: Boolean): Boolean
    /** Sends the screen instead of the camera; [grant] is Android's answer to its own question, null stops. False when it cannot. */
    fun screen(grant: Any?, stopped: () -> Unit): Boolean
    /** Smaller pictures, fewer of them. */
    fun thrift(on: Boolean)
    /** More than two people are in the call. */
    var many: Boolean get() = false; set(_) {}
    val self: Any?
    /** Called when the camera fails or is taken away while it films. */
    var lost: () -> Unit
    /** Called with true when the microphone cannot be had, because another app holds it, and with false when it is there after all. */
    var unheard: (Boolean) -> Unit
    /** Called when this phone cannot play the sound of the call. */
    var silent: () -> Unit
    /** How loud this phone's own microphone is, twenty times a second, on the thread of the sound. */
    var own: (Float) -> Unit
    /** The own voice itself as 16-bit samples, with their rate and channels, on the thread of the sound: only for a recording on this phone. */
    var tap: (ByteArray, Int, Int) -> Unit get() = { _, _, _ -> }; set(_) {}
    /** From this moment on nothing goes out any more, whatever is still asked for. It is quick; [close] may take its time after it. */
    fun cut()
    fun close()
}

/** The connection with one phone. */
interface Wire {
    interface Events {
        fun ice(x: Ice); fun up(); fun lost(); fun picture(track: Any?)
        /** Sound and pictures go another way now; [Health.small] says which. */
        fun turned() {}
        /** How loud they are, twenty times a second, on the thread of the sound. */
        fun loud(v: Float)
        /** A packet the other phone sent straight to this one, beside sound and pictures, and that the line for such packets opened or closed: for the [Passage]. */
        fun side(packet: java.nio.ByteBuffer) {}
        fun sided() {}
        /** Their voice itself, [n] bytes of 16-bit samples, on the thread of the sound: only for a recording on this phone. */
        fun sound(x: java.nio.ByteBuffer, n: Int, rate: Int, channels: Int) {}
    }
    /** [reach]: how what this phone sends gets there; null while there is nothing new. [small]: whether it goes over the small relay; null: there is none, or no way yet. [passed]: a third phone of the call passes it on; null: not known yet. [poor]: their picture stutters here. */
    class Health(val level: Float, val weak: Boolean, val reach: Reach? = null, val small: Boolean? = null, val passed: Boolean? = false, val poor: Boolean? = null)
    /** Null when the connection was closed meanwhile, as when somebody hangs up right after answering: then there is nothing more to agree on. */
    suspend fun offer(restart: Boolean): String?
    suspend fun answer(offer: String): String?
    suspend fun accept(answer: String)
    fun add(x: Ice)
    /** Null when it does not say: an answer may never come while a connection closes. */
    suspend fun health(): Health?
    fun share(people: Int, thrift: Boolean)
    /** The largest picture the other phone shows of this one is [px] on its longer side (0: as large as it comes). */
    fun fit(px: Int) {}
    /** The picture of this phone gets smaller, or rests: a step of [WeakLine]. */
    fun step(n: Int) {}
    /** The small relay, which only carries voices; it is used from the next offer on that starts anew. */
    fun relay(t: Turn) {}
    /** False: no picture in either direction, whatever the other app is; told with the next offer or answer. */
    fun films(on: Boolean) {}
    /** Whether packets can go straight to the other phone beside sound and pictures, and one such packet: without order, never repeated; false when it is lost. Any thread. */
    val beside: Boolean get() = false
    fun side(packet: java.nio.ByteBuffer): Boolean = false
    /** The other phone is reached at this port of the [Passage] too, if no other way is found; null: no longer. */
    fun way(at: java.net.InetSocketAddress?) {}
    fun close()
}

/**
 * Starts, answers and ends calls. Everything runs on the main thread, so that the order of
 * events is the order they came in. Signals travel as encrypted messages; the keys for sound and
 * pictures are part of them, which makes the media end-to-end encrypted as well.
 */
class Calls(private val graph: Graph, private val studio: (Graph) -> Studio = { RtcStudio(it.app) }, private val outside: Outside = PhoneOutside(graph), private val relays: suspend (Engine, Boolean) -> Turn = { e, reserve -> e.net().turn(reserve) }, /** The way out for signals: to whom, what, in which group, how long it may wait, and the chat for one's own other phones. */ private val post: suspend (Engine, List<String>, CallSignal, String?, Long, String?) -> Unit = { e, to, x, group, ttl, sync -> e.express(to, x, group, ttl, sync) }) {
    /** What a call does to the rest of the phone: ringing, notifications, sound devices, the service. */
    interface Outside {
        val route: Route
        /** An ordinary call of the phone rings or runs. */
        val sim: Boolean
        /** An ordinary call of the phone runs and has the sound. */
        val taken: Boolean get() = false
        /** A ringing call could not fill the screen now: the phone is locked and Android does not allow it. */
        val hidden: Boolean
        fun incoming(c: Call)
        fun outgoing(c: Call)
        /** This phone joins a call that is already going on, or answers a call that waited: no ringing, but Android knows. */
        fun joined(c: Call)
        fun answered(c: Call)
        fun ended(c: Call, end: Int)
        fun missed(row: CallRow, title: String)
        /** A second call rings quietly inside the running one; null when it stops. */
        fun waiting(c: Call?)
        /** Takes the call off hold, where Android allows it. */
        fun resume(c: Call, done: () -> Unit)
        /** Somebody in the call asks this phone to a game table; null: the ask is answered, taken back or over. */
        fun asked(c: Call, t: TableAsk?) {}
        /** Android says that the phone is so hot that it has to do less. */
        fun hot(): Boolean = false
        /** What a notification says of the running call has changed: its clock began, or it was put on hold and taken off again. */
        fun told(c: Call) {}
        /** Something was written during the call: a small sound where the call is heard, also at the ear. */
        fun wrote() {}
        /** The person has lifted their own "Mute": a microphone that Android itself keeps shut would leave them unheard without a word. */
        fun unmuted() {}
        /** Both apps of a test lie on one virtual phone, where only one can be on the screen: then the other one films all the same. Never on a real phone. */
        fun filmsUnseen(): Boolean = false
        /** The battery has enough for others too: it charges, or is not low, and Android does not save. */
        fun strong(): Boolean = true
        /** Another phone that passes on between two, and is asked to: the part of it for this call. */
        fun passage(me: String, host: Passage.Host): Passage? = null
    }

    private val scope = graph.scope
    private lateinit var e: Engine
    /** The chat whose new messages stand on the call page: they raise no notification besides. */
    @Volatile var telling: String? = null
    internal fun wrote() = outside.wrote()
    val now = MutableStateFlow<Call?>(null)
    /** A second call that rings inside [now]. */
    val waiting = MutableStateFlow<Call?>(null)
    /** Calls going on in groups, by chat. */
    val live = MutableStateFlow<Map<String, Live>>(emptyMap())
    val busy = now.map { it != null && it.stage != Stage.OVER }.stateIn(scope, SharingStarted.Eagerly, false)
    val route: Route get() = outside.route
    var room: Studio? = null
        private set
    /** The call page is on screen and not small: worth looking at the connections often. */
    val looked = MutableStateFlow(false)
    var watched: Boolean get() = looked.value; set(on) { looked.value = on }
    private var turn: Turn? = null
    private var clock: Job? = null
    private var alarm: Job? = null
    private var waitAlarm: Job? = null
    private var opening: Job? = null
    private var told = ""
    private var toldAt = 0L
    private val over = HashSet<String>() // calls told to be over

    fun start(e: Engine) {
        this.e = e
        e.callOpen = { id -> now.value?.let { it.id == id && it.stage != Stage.OVER } == true || waiting.value?.id == id }
        scope.launch { e.events.collect { if (it is Event.Call) try { take(it) } catch (x: CancellationException) { throw x } catch (x: Exception) { Log.w("calls", "signal ${it.signal.what}: ${x.javaClass.simpleName}"); app.relay.core.Diary.note(app.relay.core.Diary.Kind.CALL_FAILED, x) } } }
        scope.launch { e.online.collectLatest { if (it == app.relay.core.Online.ON) now.value?.let { c -> c.seats.filter { s -> s.place == Place.LOST }.forEach { s -> mend(c, s) } } } }
        scope.launch { closeOpen() }
        // Whoever is blocked in the middle of a call hears and sees nothing more, also when it was done on another phone of this person.
        scope.launch { e.dao.bondFlow(Bond.BLOCKED).collect { all -> barred = all.map { it.id }.toSet(); bar() } }
        // Signed out from another phone: this one leaves the call at once.
        scope.launch { e.me.collect { if (it == null && waiting.value != null) stopWaiting(); if (it == null) now.value?.let { c -> end(c, if (c.answeredAt > 0) CallEnd.DONE else CallEnd.UNANSWERED, "") } } }
        var seen = false
        scope.launch { graph.visible.collect { val left = seen && !it; seen = it; if (it) away = false; if (left) rest() } }
    }

    private var barred = emptySet<String>()
    /** Whoever is blocked rings no more, and is out of the call; it ends when nobody else is left in it. A group's call stays as the group is. */
    private fun bar() {
        if (waiting.value?.let { !it.group && it.caller in barred } == true) declineWaiting()
        val c = now.value?.takeIf { it.stage != Stage.OVER && !it.group } ?: return
        if (c.stage == Stage.ASKING) { if (c.caller in barred) decline(); return }
        val out = c.seats.filter { it.who in barred && it.place != Place.GONE }
        if (out.isEmpty()) return
        if (c.seats.none { it.who !in barred && it.place != Place.GONE }) return hangUp()
        scope.launch { insist(c, out.map { it.who }, { signal(c, "hangup") }) { true } }
        out.forEach(::leave)
        settle(c, CallEnd.DONE, "")
    }

    /** The app has left the screen and has not come back: whatever page was there last, nobody looks at the call. */
    private var away = false

    /**
     * The app has left the screen, its small window too, or the screen went dark: nobody is filmed who does not see the call. The voices go on, and so does
     * a shared screen, which is there for other apps. The camera comes back with the page of the call ([wake]).
     */
    private fun rest() {
        if (outside.filmsUnseen()) return
        away = true; watched = false
        val c = now.value?.takeIf { it.camera && it.stage != Stage.OVER } ?: return
        camera(false)
        c.wanted = true
        c.note = RESTING
    }

    /** The call a touch, a question of Android or a word from outside was meant for: the one that runs now, unless it was another one ([of]). */
    private fun running(of: String?) = now.value?.takeIf { it.stage != Stage.OVER && it.stage != Stage.ASKING && (of == null || it.id == of) }

    /** The app was killed during a call: the history keeps it, and the other phone hears at once that it is over. */
    private suspend fun closeOpen() = runCatching {
        val open = e.tx { openCalls() }.filter { it.id != now.value?.id } // those of hidden chats too
        for (r in open) {
            e.chats.saveCall(r.copy(endedAt = maxOf(r.answeredAt, r.startedAt), end = if (r.answeredAt > 0) CallEnd.DONE else CallEnd.FAILED))
            if (e.tx { chat(r.chat) }?.kind != ChatKind.GROUP) runCatching { post(e, listOf(r.chat), CallSignal(r.id, "hangup"), null, 60, null) }
        }
    }

    private val me get() = e.me.value!!
    private fun key(who: String, device: Int) = "$who/$device"
    private fun leads(s: Seat) = key(me.id, me.device) < key(s.who, s.device)
    private fun signal(c: Call, what: String, s: Seat? = null, sdp: String = "", ice: List<Ice> = emptyList(), people: List<String> = emptyList()): CallSignal {
        // A call from a game table rings with the table, so that the answering phone goes straight to its seat.
        val t = c.table?.takeIf { it.mine && it.seated && (what == "ring" || what == "again") }
        return CallSignal(c.id, what, c.video, if (t != null) "seated" else sdp, ice, people, (s?.device ?: 0).toLong(), c.muted || c.held, (c.camera || c.sharing) && s?.unsent != true, t?.let { GameInvite(it.room, it.kind, it.secret) }, CAN, c.held)
    }

    /** Sends and says whether it worked. A lost signal is repaired by the next attempt to connect. */
    private suspend fun send(c: Call, to: List<String>, x: CallSignal, ttl: Long = 60, sync: Boolean = false): Boolean = try {
        if (to.isNotEmpty()) post(e, to, x, c.chat.takeIf { c.group }, ttl, c.chat.takeIf { sync })
        true
    } catch (x: CancellationException) { throw x } catch (_: Exception) { false }

    /**
     * Says a word that must arrive again and again, for [INSIST] at most and only while it is still [wanted]: a phone that changes its network in this very
     * moment loses it, or loses only the word that it did arrive. Heard twice it does nothing more. True: the service has it.
     */
    private suspend fun insist(c: Call, to: List<String>, x: () -> CallSignal, sync: Boolean = false, wanted: () -> Boolean): Boolean {
        val end = SystemClock.elapsedRealtime() + INSIST
        var pause = 1_000L
        while (!send(c, to, x(), sync = sync)) { // made anew each time: somebody may have muted meanwhile
            if (!wanted() || SystemClock.elapsedRealtime() > end) return false
            delay(pause); pause += 1_000
            if (!wanted()) return false
        }
        return true
    }

    /** This phone is out of [c]. Said until it is heard, unless the person is in that very call again meanwhile. */
    private suspend fun parted(c: Call, to: List<String>, word: String, sync: Boolean = false) = insist(c, to, { signal(c, word) }, sync) { now.value.let { it == null || it === c || it.id != c.id } }

    // ---- this person acts

    /**
     * Rings a contact or a group; in a group larger than a call only [only]. Where a call already goes on in the
     * group, this phone joins it. Returns what to tell the person when nothing starts, else null.
     */
    suspend fun ring(chat: String, video: Boolean, only: List<String>? = null, table: TableAsk? = null): String? {
        if (runs()) return first(chat)
        fresh(chat)?.let { return enter(it, video) }
        val (item, all) = e.tx { chat(chat) to (if (chat(chat)?.kind == ChatKind.GROUP) members(chat).filter { it != me.id } else listOf(chat)).map { it to contact(it) } }
        val group = item?.kind == ChatKind.GROUP
        val people = if (group && only != null) all.filter { it.first in only }.take(PEOPLE - 1) else all
        if (people.isEmpty()) return "Nobody else is in this group yet."
        if (runs()) return first(chat) // a second touch, or a call that came in while the names were read
        val first = people.first().second
        val c = Call(newId(), chat, group, true, me.id, if (group) item!!.title else first?.shown.orEmpty(), if (group) item!!.avatar else first?.avatar, e.now(), video)
        people.forEach { (id, p) -> c.seats += Seat(id, p?.shown ?: "Somebody", p?.avatar).also { it.rung = true } }
        c.table = table
        c.camera = video && people.size < VIDEO_PEOPLE
        begin(c)
        outside.outgoing(c)
        if (!hidden(c)) return null
        // The ring may have arrived although the word of the service that it did was lost, as when somebody leaves the Wi-Fi just then: whoever rings or is in the call shows it.
        if (!send(c, people.map { it.first }, signal(c, "ring", people = people.map { it.first } + me.id), RING / 1000) && c.stage == Stage.CALLING && c.seats.none { it.place == Place.RINGING || it.here }) {
            scope.launch { parted(c, people.map { it.first }, "hangup") } // it may ring over there all the same
            end(c, CallEnd.FAILED, "No connection to the service"); return null
        }
        alarm = scope.launch { delay(RING); if (c.stage == Stage.CALLING) { missed(c); end(c, CallEnd.UNANSWERED, "No answer") } else giveUpRinging(c) }
        return null
    }

    private fun runs() = now.value?.let { it.stage != Stage.OVER } == true
    /** What to say when a call goes on already: nothing for the same chat, its page is shown. */
    private fun first(chat: String) = if (now.value?.chat == chat) null else "End the current call first."

    /** A call going on in this group, if this phone has heard of it lately. */
    fun fresh(chat: String): Live? = live.value[chat]?.takeIf { it.until > SystemClock.elapsedRealtime() && now.value?.let { c -> c.id == it.call && c.stage != Stage.OVER } != true }

    /** Comes into a group call that goes on: those in it are asked to connect, as if this phone had answered a ring. */
    private suspend fun enter(l: Live, video: Boolean): String? {
        if (l.full) return full(l.most, l.can < 1)
        val (item, names) = e.tx { chat(l.chat) to members(l.chat).filter { it != me.id }.map { it to contact(it) } }
        if (item == null || item.left) { forget(l.chat); return "You are no longer in this group." }
        if (runs()) return first(l.chat)
        val c = Call(l.call, l.chat, true, false, l.people.first(), item.title, item.avatar, e.now(), l.video)
        names.forEach { (id, p) -> c.seats += Seat(id, p?.shown ?: "Somebody", p?.avatar).also { if (id !in l.people) it.place = Place.GONE } }
        l.people.filter { id -> c.seats.none { it.who == id } && id != me.id }.forEach { c.seats += Seat(it, "Somebody", null) }
        now.value = c
        outside.joined(c)
        answer(video)
        scope.launch { // who did not come in time is not waited for
            delay(30_000)
            if (now.value !== c) return@launch
            giveUpRinging(c)
            if (c.stage == Stage.OVER && c.since == 0L) forget(l.chat) // they all left without a word that reached this phone
        }
        return null
    }

    /** Somebody who hides the internet address gets no call at all when the service has no relay, rather than one that gives it away or never connects. */
    private suspend fun hidden(c: Call): Boolean {
        if (!e.settings.value.relayCalls) return true
        opening?.join()
        if (c.stage == Stage.OVER) return false
        if (!turn?.username.isNullOrEmpty()) return true
        end(c, CallEnd.FAILED, "The service has no relay at the moment, and you chose to hide your internet address")
        return false
    }

    /** Rings everybody who is not in the call: who declined, missed it, was busy or left. */
    fun ringAgain() {
        val c = now.value?.takeIf { it.stage != Stage.OVER && it.stage != Stage.ASKING } ?: return
        val out = c.seats.filter { !it.here && (c.group || it.who !in barred) }
        if (out.isEmpty()) return
        out.forEach { it.place = Place.ASKED; it.until = SystemClock.elapsedRealtime() + RING }
        scope.launch { asks(c, out.map { it.who }) }
    }

    /** People to choose from for "Add somebody": in a group its members who are not in the call, else contacts. */
    suspend fun candidates(): List<Pair<String, String>> {
        val c = now.value ?: return emptyList()
        val inside = c.others.map { it.who }.toSet() + me.id
        return e.tx { if (c.group) members(c.chat).filter { it !in inside }.map { it to (contact(it)?.shown ?: "Somebody") } else friends().filter { it.id !in inside }.map { it.id to it.shown } }
    }

    /** Adds people to a running call: those in it are told, then the new ones ring. */
    fun add(who: List<String>) {
        val c = now.value?.takeIf { it.stage != Stage.OVER && it.stage != Stage.ASKING } ?: return
        val room = c.most - 1 - c.others.size
        if (room <= 0) { c.note = full(c.most, c.old); return }
        val new = who.filter { it != me.id }.take(room)
        scope.launch {
            val names = e.tx { new.map { it to contact(it) } }
            names.forEach { (id, p) -> (c.seats.find { it.who == id } ?: Seat(id, p?.shown ?: "Somebody", p?.avatar).also { c.seats += it }).let { it.place = Place.ASKED; it.until = SystemClock.elapsedRealtime() + RING } }
            send(c, c.others.map { it.who }, signal(c, "invite", people = new))
            asks(c, new)
        }
    }

    /** "ring" reaches who never had this call; "again" also who has it in the history already. */
    private suspend fun asks(c: Call, to: List<String>) {
        c.seats.forEach { if (it.who in to) it.rung = true }
        val all = c.seats.map { it.who } + me.id
        send(c, to, signal(c, "ring", people = all), RING / 1000)
        send(c, to, signal(c, "again", people = all), RING / 1000)
        delay(RING); if (now.value === c) giveUpRinging(c)
    }

    /** Who was not asked again meanwhile, and did not come, is not waited for any longer, and learns from the one who rang that there was a call. When everybody else has left by then, it ends. */
    private fun giveUpRinging(c: Call) {
        val late = c.seats.filter { !it.here && it.place != Place.GONE && it.until <= SystemClock.elapsedRealtime() }
        if (c.stage == Stage.OVER || late.isEmpty()) return
        missed(c, late)
        late.forEach { it.place = Place.GONE; it.given = SystemClock.elapsedRealtime() }
        settle(c, CallEnd.UNANSWERED, if (c.since > 0) "" else if (c.mine) "No answer" else "Nobody is in this call any more")
    }

    /** Nobody waits for them any more, but a ring that reached their phone at the last moment may still go on there: they hear too that this phone has left. */
    private fun perhaps(c: Call) = c.seats.filter { it.place == Place.GONE && it.given > 0 && SystemClock.elapsedRealtime() - it.given < RING + 10_000 }.map { it.who }

    /** [of]: the call that rang when the person said yes; a yes that comes late answers no other. */
    fun answer(video: Boolean, of: String? = null) {
        val c = now.value?.takeIf { it.stage == Stage.ASKING && (of == null || it.id == of) } ?: return
        c.stage = Stage.JOINING
        val asked = c.seats.filter { it.place != Place.GONE }
        c.camera = video && asked.size < c.films
        alarm?.cancel()
        begin(c)
        outside.answered(c)
        scope.launch {
            if (!hidden(c)) return@launch parted(c, c.others.map { it.who }, "hangup").let {}
            // With a connection it did arrive.
            val waits = { now.value === c && c.stage == Stage.JOINING && c.seats.none { it.wire != null } }
            if (!insist(c, asked.map { it.who }, { signal(c, "accept") }, sync = true, wanted = waits) && waits()) return@launch end(c, CallEnd.FAILED, "No connection to the service")
            delay(30_000)
            if (c.stage == Stage.JOINING) {
                val there = c.others.map { it.who }
                unreachable(c, there)
                return@launch end(c, CallEnd.FAILED, apart(c))
            }
            delay(RING - 30_000) // by then nobody rings any more who was rung together with this phone
            if (now.value === c) giveUpRinging(c)
        }
    }

    /** Why two phones could not reach each other, and what helps. */
    private fun apart(c: Call) = if (turn?.username.isNullOrEmpty() && c.extra == null) "These two networks do not let the phones reach each other. Try Wi-Fi on one side."
        else "The phones could not reach each other, even through the relay. Check both connections and try again."

    /** Whoever learns that this person does not come: in a call this one was asked into, everybody in it. Else whoever stays there alone waits as long as it could still have rung here. */
    private fun waiters(c: Call) = if (c.group) listOf(c.caller) else c.seats.map { it.who }.filter { it == c.caller || it !in barred }

    fun decline() {
        val c = now.value?.takeIf { it.stage == Stage.ASKING } ?: return
        val to = waiters(c)
        scope.launch { parted(c, to, if (c.soft) "busy" else "reject", sync = true) }
        end(c, CallEnd.DECLINED, "")
    }

    fun hangUp() {
        val c = now.value ?: return
        if (c.stage == Stage.ASKING) return decline()
        if (c.stage == Stage.OVER) return close()
        leaveCall(c)
    }

    private fun leaveCall(c: Call, note: String = "") {
        val there = c.seats.filter { it.place != Place.GONE }.map { it.who } + perhaps(c)
        scope.launch { parted(c, there, "hangup") }
        missed(c)
        val on = c.others.filter { it.place == Place.ON || it.place == Place.LOST }.map { it.who }
        end(c, if (c.answeredAt > 0) CallEnd.DONE else CallEnd.UNANSWERED, note)
        // Two or more stay: the call goes on, and calling the group again at once leads back into it. What the others say of it counts more, so it is older than any word of theirs.
        if (c.group && on.size > 1) {
            live.value = live.value + (c.chat to Live(c.id, c.chat, c.title, c.avatar, on.sorted(), c.video, 0, SystemClock.elapsedRealtime() + AFTER, if (c.old) 0 else CAN))
            scope.launch { delay(AFTER + 1_000); prune() }
        }
    }

    /** The second call: the caller hears "busy". */
    fun declineWaiting() {
        val w = waiting.value ?: return
        stopWaiting()
        val to = waiters(w)
        scope.launch { record(w, CallEnd.DECLINED, false); insist(w, to, { signal(w, "busy") }, sync = true) { true } }
    }

    /** Ends the running call and answers the second one. */
    fun endAndAnswer(of: String? = null) {
        val w = waiting.value?.takeIf { of == null || it.id == of } ?: return
        stopWaiting()
        now.value?.takeIf { it.stage != Stage.OVER }?.let(::leaveCall)
        now.value = w
        outside.joined(w)
        val sees = graph.app.checkSelfPermission(android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED
        answer(w.video && sees)
        if (w.video && !sees) w.denied = "camera" // the call goes on without the picture, and says so with the way to allow it
    }

    private fun stopWaiting() { waitAlarm?.cancel(); waitAlarm = null; waiting.value = null; outside.waiting(null) }

    /** Takes the "call ended" page away. */
    fun close() { if (now.value?.stage == Stage.OVER) gone() }
    /** There is no call any more, so nobody looks at one: the next one begins unseen, until its page is there. */
    private fun gone() { now.value = null; watched = false }

    fun mute(on: Boolean, of: String? = null) {
        val c = running(of) ?: return
        c.muted = on; c.hushed = false
        gate(c)
        if (on) c.voice.rest() else outside.unmuted()
        tell(c)
    }

    /** The one place that opens and shuts the microphone. */
    private fun gate(c: Call) { if (now.value === c) room?.mic(c.speaks) }

    /**
     * What Android says of the microphone of [c], as from the button of a headset. Its "muted" always counts, at once. Its "not muted" also comes by itself,
     * when a headset goes or an ordinary call ends: so it lifts nothing but what came from the same device, nothing while the call is on hold, and only when
     * a moment later nothing else has changed. In doubt nobody is heard, and the page shows it.
     */
    fun hush(c: Call, on: Boolean) {
        lifting?.cancel()
        if (now.value !== c || c.stage == Stage.OVER) return
        if (on) { if (!c.muted) { c.hushed = true; hushed(c, true) }; if (c.hushed) c.hushedAt = route.now.value; return }
        val at = c.hushedAt
        fun may() = now.value === c && c.stage != Stage.OVER && c.muted && c.hushed && !c.held && route.now.value == at
        if (may()) lifting = scope.launch { delay(LIFT); if (may()) { c.hushed = false; hushed(c, false) } }
    }
    private var lifting: Job? = null
    private fun hushed(c: Call, on: Boolean) { c.muted = on; gate(c); if (on) c.voice.rest(); if (c.stage != Stage.ASKING) tell(c) }

    /** On hold nothing goes to the others: no sound, no picture, no screen. The camera comes back with the call. */
    fun hold(on: Boolean) {
        val c = now.value?.takeIf { it.stage != Stage.OVER } ?: return
        if (c.held == on) return
        c.held = on
        c.simAt = 0; if (!on) c.bySight = false
        gate(c)
        room?.sound(!on)
        if (on) {
            c.filmed = c.camera || c.filmless && c.filmed
            if (c.camera) { room?.camera(false, c.front); c.camera = false }
            if (c.sharing) { share(null); c.note = "Your screen is no longer shared: the call is on hold." }
            c.voice.rest(); c.seats.forEach { it.voice.rest() }
        }
        graph.tape.look(c); graph.captions.look(c)
        outside.told(c)
        if (!on && c.filmed) { c.filmed = false; if (back()) camera(true) else c.wanted = true }
        // An ordinary call can take the network away for a moment, and this word with it: the others would go on talking to nobody.
        for (s in c.others) scope.launch { insist(c, listOf(s.who), { stands(c, s) }) { now.value === c && c.stage != Stage.OVER && c.held == on } }
    }
    /** Android tells of an ordinary call that goes before this one; some phones do not. Then the app sees by itself who has the sound, and goes back afterwards. */
    private fun behind(c: Call, t: Long) {
        if (now.value !== c || c.stage == Stage.ASKING || c.stage == Stage.OVER) return
        if (outside.taken == (c.held && c.bySight) || outside.taken && c.held) { c.simAt = 0; return }
        if (!outside.taken && !c.bySight) { c.simAt = 0; return }
        if (c.simAt == 0L) c.simAt = t else if (t - c.simAt >= TAKES) { if (outside.taken) { hold(true); c.bySight = true } else { c.bySight = false; c.simAt = 0; resume() } }
    }
    /** Somebody looks at the call: a camera that rested may film again. Else it waits for the page ([wake]) and films no pocket. */
    private fun back() = !away && (watched || now.value?.atTable != null)
    /** Back from hold, after an ordinary call of the phone. */
    fun resume() { val c = now.value?.takeIf { it.held } ?: return; outside.resume(c) { if (now.value === c) hold(false) } }
    fun camera(on: Boolean, of: String? = null) {
        val c = running(of) ?: return
        if (on && c.sharing) share(null)
        c.wanted = false
        if (!on) c.filmed = false // "off" is the last word, also for a camera that only waited
        if (c.held) { c.filmed = on; c.note = if (on) "The camera starts when the call goes on." else ""; return }
        crowd(c)
        if (on && c.filmless) { c.filmed = !c.filmed; c.pausedAt = SystemClock.elapsedRealtime(); c.note = if (c.filmed) later(c) else ""; tell(c); return }
        val ok = room?.camera(on, c.front) != false
        c.camera = on && ok
        c.note = if (on && !ok) TAKEN else ""
        if (c.camera && !c.video) { c.video = true; route.prefer(true) }
        if (c.camera) c.denied = ""
        retry(c)
        tell(c)
    }

    /** False, and the page says why, when no screen can be shared now: asked before Android asks its own question. */
    fun mayShare(): Boolean {
        val c = running(null) ?: return false
        if (c.held) { c.note = "The call is on hold. You can share your screen when it goes on."; return false }
        crowd(c)
        if (c.filmless) c.note = if (c.offWifi) SHARE_ON_WIFI else if (c.reserve) SHARE_LATER else tooMany("Sharing", c.films, c.old)
        return !c.filmless
    }

    /** Shares the screen with Android's answer to its question, or stops with null. */
    fun share(grant: Any?, of: String? = null) {
        val c = running(of) ?: return
        if (grant == null) {
            if (!c.sharing) return
            room?.screen(null) {}
            c.sharing = false
            unseen(c)
            CallService.refresh(graph.app) // Android no longer needs to know about the filming
            return tell(c).let {}
        }
        if (!mayShare()) return
        c.wanted = false // the screen now instead of the camera: that one does not come back by itself
        if (c.camera) { room?.camera(false, c.front); c.camera = false }
        val ok = room?.screen(grant) { scope.launch { share(null) } } == true
        c.sharing = ok
        c.note = if (ok) "" else "Your screen cannot be shared at the moment"
        retry(c)
        tell(c)
    }

    /** The page is in front again: a camera that was refused in the background gets a second try. */
    fun wake() { if (running(null)?.wanted == true) camera(true) }

    /** The other camera. When it cannot be had there is no picture at all, and nobody is told that there is one. */
    fun flip() {
        val c = running(null) ?: return
        c.front = !c.front
        if (!c.camera || room?.camera(true, c.front) != false) return
        c.camera = false
        c.note = TAKEN
        tell(c)
    }
    /** A word for one of them that must arrive, as long as it is still [wanted]. */
    internal fun tells(c: Call, s: Seat, what: String, words: String, wanted: () -> Boolean) { scope.launch { insist(c, listOf(s.who), { signal(c, what, s, sdp = words) }) { now.value === c && c.stage != Stage.OVER && wanted() } } }
    private fun tell(c: Call) = scope.launch {
        val (without, with) = c.others.partition { it.unsent }
        send(c, with.map { it.who }, signal(c, "state"))
        without.forEach { state(c, it) }
    }
    /** How things stand, for one of them: whoever does not get the picture reads "camera off", and newer apps why. */
    private suspend fun state(c: Call, s: Seat) = send(c, listOf(s.who), stands(c, s))
    private fun stands(c: Call, s: Seat) = signal(c, "state", s, sdp = if (s.unsent && !s.unwanted && (c.camera || c.sharing)) RESTS else "")

    // ---- a weak line, video only on Wi-Fi, and the relay that only carries voices

    /** What of this phone's picture goes to one of them, after the line or their wish has changed. */
    private fun picture(c: Call, s: Seat) {
        s.wire?.step(going(s))
        val un = s.unwanted || s.line.step == WeakLine.REST
        if (un != s.unsent) { s.unsent = un; scope.launch { state(c, s) } }
        unseen(c)
    }

    private fun going(s: Seat) = if (s.unwanted || s.unseen) WeakLine.REST else s.line.step

    /** The camera or the screen was just turned on: a picture that rested is tried again. */
    private fun retry(c: Call) { if (c.camera || c.sharing) c.seats.forEach { it.line.again(); picture(c, it) } else unseen(c) }

    private fun unseen(c: Call) {
        val words = unseenWords(c)
        if (c.note.isEmpty() || c.note == c.blind) c.note = words
        c.blind = words
    }

    private fun onlyVoice() = e.settings.value.callWifi && runCatching { e.media.metered() }.getOrDefault(false)

    /** "Video only on Wi-Fi": on mobile data the camera and the shared screen stop and the others are asked for no picture; on Wi-Fi it all comes back. */
    private fun wifi(c: Call) {
        val off = onlyVoice()
        if (off == c.offWifi) return
        c.offWifi = off
        filmless(c, c.others)
        pictures(c)
    }

    /** Why the camera waits, and what brings it back. */
    private fun later(c: Call) = if (c.offWifi) ON_WIFI else if (c.reserve) VOICES_ONLY else tooMany("Video", c.films, c.old)

    /** Somebody came or left: with too many people the cameras wait, and they come back by themselves when there are fewer. */
    private fun crowd(c: Call) {
        val on = c.others.size >= c.films
        if (on == c.crowded || c.stage == Stage.OVER) return
        c.crowded = on
        if (c.stage != Stage.ASKING) pictures(c)
    }

    /** Whether this phone may film has changed, or why it may not. */
    private fun pictures(c: Call, theirs: Boolean = false) {
        if (c.filmless) {
            if (c.camera) c.pausedAt = SystemClock.elapsedRealtime()
            if (c.note == AGAIN) c.note = ""
            if (c.sharing) { share(null); c.note = "Your screen is no longer shared: " + if (c.offWifi) "video only on Wi-Fi." else if (c.reserve) "this connection only has room for voices." else "there are too many people for pictures." }
            if (c.camera) { room?.camera(false, c.front); c.camera = false; c.filmed = true; c.note = later(c) }
            else if (c.filmed && waits(c.note)) c.note = later(c)
            unseen(c)
            tell(c)
        } else {
            if (waits(c.note)) c.note = ""
            if (!c.filmed || c.held) return
            c.filmed = false
            // After a long while the word of another phone alone turns no camera on: who has forgotten that it waited would be seen without knowing.
            if (theirs && SystemClock.elapsedRealtime() - c.pausedAt > FORGOTTEN) { c.note = AGAIN; return }
            // Nobody looks at the page: the camera waits until somebody does.
            if (back()) { camera(true); CallService.refresh(graph.app) } else c.wanted = true
        }
    }

    /** Asks [who] to send no picture, or to send it again. Older apps do not know the word and send it as before. */
    private fun filmless(c: Call, who: List<Seat>) = scope.launch { send(c, who.map { it.who }, signal(c, "filmless", sdp = if (c.small) VOICES else if (c.offWifi) "yes" else "")) }

    /** The call begins or ceases to go over this phone's small relay. */
    private fun narrow(c: Call, on: Boolean) {
        if (c.small == on) return
        c.small = on
        c.seats.forEach { it.better = 0; it.wire?.films(!on) }
        filmless(c, c.others)
        pictures(c)
    }

    /** How the way to one of them goes now, at [t]. A better way than the small relay has to hold for a moment before the pictures come back. */
    private fun way(c: Call, s: Seat, small: Boolean, t: Long) {
        if (small) { s.better = 0; if (!c.small) { narrow(c, true); mend(c, s) }; return }
        if (!c.small) return
        if (s.better == 0L) s.better = t else if (t - s.better >= HOLDS) { narrow(c, false); mend(c, s) }
    }

    /**
     * A call between two that finds no way after a while, also not through the first relay: the small relay is asked for, once. It only
     * carries the voices; a video call goes on with them. While it is used, a better way is looked for every minute.
     */
    private fun rescue(c: Call, t: Long) {
        val s = c.others.singleOrNull() ?: return
        if (c.small && s.place == Place.ON) { if (t - c.sought >= SEEK) { c.sought = t; mend(c, s) }; return }
        val since = when (s.place) { Place.JOINING -> s.tried; Place.LOST -> s.lostAt; else -> return }
        if (c.many || c.asked || since == 0L || t - since < RESCUE) return
        c.asked = true
        scope.launch {
            val r = runCatching { relays(e, true) }.getOrNull() ?: return@launch
            if (r.username.isEmpty() || c.stage == Stage.OVER || s.place != Place.JOINING && s.place != Place.LOST) return@launch
            val w = s.wire ?: return@launch
            c.extra = r; c.sought = SystemClock.elapsedRealtime()
            w.relay(r)
            narrow(c, true) // before the first word goes over it, and told before the offer
            mend(c, s)
        }
    }

    // ---- a third phone of a larger call passes on between two that do not reach each other

    @Volatile private var passage: Passage? = null
    private var road: Road? = null
    private var passing: Job? = null
    /** This phone may pass on for others now; read by the thread of the passage. */
    @Volatile private var able = false

    /** What the passage needs of this call. It asks from a thread of its own. */
    private inner class Road(private val c: Call) : Passage.Host {
        /** The lines the call had when it ended: the goodbyes still go over them. */
        @Volatile var last: Map<String, Wire> = emptyMap()
        private fun seat(who: String) = c.seats.toList().find { it.who == who }
        override fun reaches(who: String) = seat(who)?.let { it.place == Place.ON && !it.passed && it.wire?.beside == true } == true
        override fun send(who: String, packet: java.nio.ByteBuffer) = (last[who] ?: seat(who)?.wire)?.side(packet) == true
        override fun willing() = able
        override fun way(who: String, at: java.net.InetSocketAddress?) { scope.launch { seat(who)?.let { it.side = at; it.wire?.way(at) } } }
    }

    private fun openPassage(c: Call) {
        if (passage != null || !c.many) return
        able = mayHelp(c)
        val over = Road(c)
        val p = outside.passage(me.id, over) ?: return
        passage = p; road = over
        c.others.forEach { p.changed(it.who) }
        passing = scope.launch {
            launch { p.helping.collect { c.helps = it.size } }
            p.carried.collect { by -> c.seats.forEach { s -> s.through = by[s.who]?.let { h -> c.seats.find { it.who == h }?.name ?: "Somebody" }.orEmpty(); portion(c, s) } }
        }
    }
    /**
     * The call is over: its [lines] close. If phones passed on for each other, they hear a goodbye over these lines first, which takes a
     * quarter of a second at most; nobody hears or sees this phone meanwhile ([Studio.cut]). Without that, and always between two, they close at once.
     */
    private fun shut(lines: List<Pair<String, Wire>>, r: Studio?, o: Job?) {
        val p = passage
        passing?.cancel(); passing = null; able = false
        fun all() = lines.forEach { (_, w) -> closed(w) }
        if (p == null) all() else road?.last = lines.toMap()
        passage = null; road = null
        if (p == null && r == null) return
        scope.launch {
            if (p != null) try { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { p.close() } } } finally { all() }
            // Not waited for: the service may take its time with an answer that nobody needs any more, and the camera would stay open so long.
            o?.cancel(); o?.join(); r?.close()
        }
    }

    /** One line that does not close, as on a phone without room, keeps nothing else of the call open. */
    private fun closed(w: Wire) { runCatching { w.close() }.onFailure { app.relay.core.Diary.note(app.relay.core.Diary.Kind.CALL_FAILED, it) } }

    /** How large a picture they get: by the number of people, and no larger than what fits through a third phone if that is how they are reached. */
    private fun portion(c: Call, s: Seat) { s.wire?.share(if (s.through.isEmpty()) c.others.size else maxOf(c.others.size, THROUGH), c.saving) }

    /** Only a phone that loses nothing by it: no mobile data, enough battery, and its own lines are good. */
    private fun mayHelp(c: Call) = !runCatching { e.media.metered() }.getOrDefault(true) && !c.saving && outside.strong() && !e.settings.value.relayCalls && c.others.none { it.weak }

    /** Whoever is not reached after a while is looked for through the others. Both ends do the same. Whoever hides the address only goes over the relay and is left out. */
    private fun lookForHelp(c: Call, t: Long) {
        val p = passage ?: return
        able = mayHelp(c)
        if (e.settings.value.relayCalls) return
        for (s in c.others) {
            val since = when (s.place) { Place.JOINING -> s.tried; Place.LOST -> s.lostAt; else -> continue }
            if (s.can > 0 && since > 0 && t - since >= SOLO) p.seek(s.who)
        }
    }

    /**
     * They are reached through somebody else, or straight again: the straight way has to hold for a moment before the other phone is let go.
     * [passed] null: WebRTC does not say. Then nothing changes: the way through the other phone could be the only one, and must not be cut.
     */
    private fun straight(s: Seat, passed: Boolean?, t: Long) {
        if (passed != null && s.passed != passed) { s.passed = passed; passage?.changed(s.who) }
        if (passed != false || s.side == null) { s.straight = 0; return }
        if (s.straight == 0L) s.straight = t else if (t - s.straight >= HOLDS) { s.straight = 0; passage?.drop(s.who) }
    }

    // ---- a game table in the call

    private fun tableSignal(c: Call, t: TableAsk) = signal(c, "table", sdp = if (t.seated) "seated" else "").copy(table = GameInvite(t.room, t.kind, t.secret))

    /** A table was set up from this call, or the call was started from one: the others are asked to sit down. */
    fun offerTable(room: String, secret: String, kind: String, seated: Boolean = false) {
        val c = now.value?.takeIf { it.stage != Stage.OVER } ?: return
        val t = TableAsk(room, secret, kind, "", true, seated)
        c.table = t; c.answers = emptyMap()
        scope.launch { send(c, c.seats.filter { it.place != Place.GONE }.map { it.who }.distinct(), tableSignal(c, t)) }
    }

    /** The invitation to the table is put away; the table stays open for the one who set it. */
    fun notNow() {
        val c = now.value ?: return
        val t = c.table?.takeIf { !it.mine } ?: return
        c.refused += t.room
        asked(c, null)
        scope.launch {
            send(c, if (t.from.isEmpty()) c.others.map { it.who } else listOf(t.from), signal(c, "table-no", sdp = t.room))
            // A seat from the last round is given back: else they would wait for somebody who does not come.
            if (t.waits) runCatching { graph.tables.leave(t.room) }
        }
    }

    /** The table one was asked to is not there any more: neither is the question. */
    fun askGone(room: String) { now.value?.let { c -> if (c.table?.let { it.room == room && !it.mine } == true) asked(c, null) } }

    /** What the service says of the tables has changed, or who is where: the call shows of them what is still true ([tableOf]). */
    internal fun look(all: Map<String, app.relay.core.Room>) {
        val c = now.value?.takeIf { it.stage != Stage.OVER && it.stage != Stage.ASKING } ?: return
        val was = c.table
        val (t, sits) = tableOf(c, all)
        if (was === t) return
        if (sits) c.sat = t?.room else if (t == null || c.sat == t.room) c.sat = null
        asked(c, t)
        if (was != null && was.mine && was.room != t?.room) {
            c.answers = emptyMap()
            scope.launch { send(c, c.others.map { it.who }, signal(c, "table-gone", sdp = was.room)) }
        }
    }

    /** This person has left the table [room] for good: no line and no button of the call leads there any more, and the next ask, mine or another's, finds its place free. */
    fun tableLeft(room: String) {
        val c = now.value ?: return
        c.been -= room
        if (c.table?.room != room) return
        val back = c.table?.mine == true && c.answers.values.none { it } // nobody came: the others are not asked any more
        asked(c, null); c.answers = emptyMap(); c.sat = null
        if (back && c.stage != Stage.OVER) scope.launch { send(c, c.others.map { it.who }, signal(c, "table-gone", sdp = room)) }
    }

    /** The ask to a table comes, goes, or is answered: the line at the top and the notification follow. */
    private fun asked(c: Call, t: TableAsk?) { c.table = t; outside.asked(c, t?.takeIf { !it.mine && c.atTable != it.room && c.sat != it.room }) }

    /** This phone shows the table, or the call page again (null). At the table the others send small pictures. */
    fun sitAt(room: String?) {
        val c = now.value ?: return
        if (c.atTable == room) return
        val was = c.atTable
        c.atTable = room
        if (c.stage == Stage.OVER) return
        val t = c.table
        if (room != null) { c.sat = room; c.been += room; c.refused -= room }
        scope.launch {
            send(c, c.others.map { it.who }, signal(c, "small", sdp = if (room != null) smallWords(c) else ""))
            // the one who asked hears that this phone comes
            if (t != null && !t.mine && room == t.room) { outside.asked(c, null); send(c, if (t.from.isEmpty()) c.others.map { it.who } else listOf(t.from), signal(c, "table-yes", sdp = t.room)) }
            // the one who asked leaves the table before anybody came: the ask is taken back
            if (t != null && t.mine && room == null && was == t.room && c.answers.values.none { it } && graph.tables.rooms.value[was]?.status != "playing") {
                c.table = null; c.answers = emptyMap()
                send(c, c.others.map { it.who }, signal(c, "table-gone", sdp = t.room))
            }
        }
    }

    /**
     * The table shows its pictures at most [px] on their longer side: the others are asked to send no more than that.
     * Told again only when it changes by a step, so a growing picture does not flood the line.
     */
    fun fit(px: Int) {
        val c = now.value?.takeIf { it.stage != Stage.OVER && it.atTable != null } ?: return
        val step = if (px <= 0) 0 else ((px + FIT_STEP - 1) / FIT_STEP) * FIT_STEP
        if (step == c.fit) return
        c.fit = step
        scope.launch { send(c, c.others.map { it.who }, signal(c, "small", sdp = smallWords(c))) }
    }

    // ---- only what is seen

    private class View(val track: Any, val px: Int)
    private val views = HashMap<Any, View>()

    /** A picture of somebody is on the screen, [px] on its longer side; null: it is gone, or its page cannot be seen. The pages say it themselves ([watching]). */
    fun shows(view: Any, track: Any?, px: Int) {
        val was = views[view]?.track
        if (track == null || px <= 0) { views.remove(view); return } // the clock of the call tells it, after a while
        views[view] = View(track, px)
        if (was != track) now.value?.let { c -> scope.launch { ask(c) } } // at once: whoever comes back to the page waits for the picture
    }

    /** In a call of more than two each of the others is asked for no more of their picture than this phone shows: its size, or none while it is not seen. Older apps go on as before. */
    private suspend fun ask(c: Call) {
        if (!c.many || c.stage != Stage.ON) return
        val t = SystemClock.elapsedRealtime()
        val taped = graph.tape.now.value?.let { it.call == c.id && it.picture } == true // the recording shows everybody, whatever is on the screen
        val film = c.others.filter { it.camera && it.picture != null && it.place == Place.ON }
        c.few = if (c.effort.step < Effort.FEW || taped) emptyList() else inFront(c.few, film.map { it.who }, film.filter { it.voice.speaks }.map { it.who }, Effort.SOME) { who -> film.first { it.who == who }.voice.last }
        for (s in c.others) s.spared = c.few.isNotEmpty() && s in film && s.who !in c.few
        for (s in c.others) {
            val track = s.picture
            if (s.can < 1 || !s.camera || track == null || s.place != Place.ON) { s.hid = 0; continue }
            val px = c.effort.of(maxOf(views.values.filter { it.track == track }.maxOfOrNull { it.px } ?: 0, if (taped) TAPED else 0))
            if (px > 0) s.hid = 0 else { if (s.hid == 0L) s.hid = t; if (t - s.hid < UNSEEN) continue }
            val words = "${(px + FIT_STEP - 1) / FIT_STEP * FIT_STEP}"
            if (words == s.told) continue
            s.told = words
            if (!send(c, listOf(s.who), signal(c, "seen", sdp = words))) s.told = ""
        }
    }

    /** This phone does not keep up with the pictures that come, or does again: they get smaller, then fewer, before the voices suffer. */
    private suspend fun keepUp(c: Call, t: Long) {
        if (!c.many || c.stage != Stage.ON) return
        val come = c.others.filter { it.place == Place.ON && it.shown }.mapNotNull { it.poor }
        if (!c.effort.look(t, come.size, come.count { it }, outside.hot())) return
        if (c.effort.step == Effort.FEW) { if (c.note.isEmpty()) c.note = FEWER } else if (c.note == FEWER) c.note = ""
        ask(c)
    }

    /** What "small" says: the size asked for, or "yes" (older apps read any word as small) while nothing is measured. */
    private fun smallWords(c: Call) = if (c.fit > 0) "${c.fit}" else "yes"

    // ---- signals

    /** Somebody has put the call on hold, or is back: the note says it too, for whoever does not look at the page. */
    private fun waits(c: Call, s: Seat, on: Boolean) {
        if (s.held == on) return
        val was = c.waits; s.held = on
        if (on) { s.level = 0f; s.voice.rest() }
        if (c.waits != was) { graph.captions.look(c); outside.told(c) }
    }

    internal suspend fun take(x: Event.Call) {
        val s = x.signal
        if (s.what == "live") return heardLive(x)
        waiting.value?.takeIf { it.id == s.call }?.let { return waitingSignal(x, it) }
        val c = now.value?.takeIf { it.id == s.call && it.stage != Stage.OVER }
        if (x.from == me.id) return own(x, c)
        if (s.what == "ring" || s.what == "again") return rung(x, s.what == "again")
        if (s.what == "missed") return wasMissed(x, c)
        if (s.device != 0L && s.device != me.device.toLong()) return // meant for another phone of this person
        // Over here already: they hear it. A phone that never had this call says nothing, for another phone of this person may be in it.
        if (c == null) { if ((s.what == "accept" || s.what == "offer") && (s.device != 0L || e.tx { call(s.call) } != null)) express(x, "hangup"); return }
        val seat = c.seats.find { it.who == x.from } ?: newcomer(c, x) ?: return
        if (s.what in ENDS && seat.device != 0 && x.device != seat.device) return // another phone of theirs, which is not the one in this call
        seat.can = s.can
        when (s.what) {
            "ringing" -> if (seat.place == Place.ASKED) seat.place = Place.RINGING
            "accept", "here" -> {
                if (c.stage == Stage.ASKING) { seat.device = x.device; return } // they are in; this phone has not answered yet
                val rest = c.others.filter { it.who != x.from }
                waits(c, seat, s.held)
                // An older app in the call, or this one that comes, keeps it to six: it would send the seventh away by itself.
                if (rest.size >= (if (s.can < 1 || rest.any { it.can < 1 }) OLD_PEOPLE else PEOPLE) - 1) return express(x, "full")
                seat.camera = s.camera; seat.muted = s.muted
                join(c, seat, x.device)
                if (leads(seat)) offer(c, seat, false) else if (s.what == "accept") agree(c, seat) { signal(c, "here", seat) }
            }
            "offer" -> {
                if (c.stage == Stage.ASKING) return
                seat.camera = s.camera; seat.muted = s.muted; waits(c, seat, s.held)
                join(c, seat, x.device)
                val w = seat.wire ?: return
                val a = w.answer(s.sdp) ?: return
                if (seat.wire !== w) return // hung up, or connected anew, while it was agreed on
                drain(seat)
                agree(c, seat) { signal(c, "answer", seat, a) }
            }
            "answer" -> { seat.wire?.accept(s.sdp); drain(seat) }
            "ice" -> { seat.waiting += s.ice; if (seat.wire != null) drain(seat) }
            "restart" -> if (seat.wire != null && leads(seat)) offer(c, seat, true)
            "state" -> {
                seat.muted = s.muted; waits(c, seat, s.held); seat.camera = s.camera; seat.rests = !s.camera && s.sdp == RESTS
                // Holding the phone in front of the face to see somebody needs the loudspeaker; a headset stays.
                // While it rings here a voice call stays one, whatever is said: "Accept" must not turn on a camera nobody spoke of.
                if (s.camera && !c.video && c.stage != Stage.ASKING) { c.video = true; route.prefer(true) }
            }
            "table" -> s.table?.let { t ->
                c.refused -= t.room
                // one's own ask counts only while it is one: nobody has answered it, and nobody else sits there
                val own = c.table?.takeIf { it.mine && c.answers.isEmpty() && graph.tables.rooms.value[it.room]?.let { r -> r.status == "lobby" && r.seats.orEmpty().count { s -> !s.bot && !s.left } < 2 } != false }
                // two asks that cross: both phones keep the same one, the table with the smaller name
                if (c.table?.room != t.room && (own == null || t.room < own.room)) { asked(c, TableAsk(t.room, t.secret, t.game, seat.name, false, s.sdp == "seated", seat.who)); c.answers = emptyMap() }
            }
            "table-yes", "table-no" -> if (c.table?.mine == true && c.table?.room == s.sdp) {
                c.answers = c.answers + (seat.who to (s.what == "table-yes"))
                c.answered = true
                c.saying?.cancel()
                c.saying = scope.launch { delay(NEWS); c.answered = false }
            }
            "table-gone" -> if (c.table?.mine == false && c.table?.room == s.sdp) asked(c, null)
            "small" -> { seat.small = s.sdp.isNotEmpty(); seat.want = wantOf(s.sdp); seat.wire?.fit(seat.ask); portion(c, seat) }
            "seen" -> { seat.unseen = s.sdp == "0"; if (!seat.unseen) seat.view = wantOf(s.sdp); seat.wire?.fit(seat.ask); picture(c, seat) }
            "captions" -> if (c.stage != Stage.ASKING) {
                val new = s.sdp.isNotEmpty() && seat.reads.isEmpty()
                seat.reads = s.sdp; outside.told(c); if (new) outside.wrote() // a small sound, also at the ear: look at the screen
                if (s.sdp.isNotEmpty()) tells(c, seat, "captions-seen", s.sdp) { seat.reads == s.sdp }
            }
            "captions-seen" -> graph.captions.seen(c, seat, s.sdp)
            "filmless" -> { seat.unwanted = s.sdp.isNotEmpty(); picture(c, seat); val was = c.reserve; seat.voices = s.sdp == VOICES; if (was != c.reserve) pictures(c, theirs = true) }
            "invite" -> {
                val new = s.people.filter { id -> id != me.id && c.seats.none { it.who == id } }
                val names = e.tx { new.map { it to contact(it) } }
                names.forEach { (id, p) -> c.seats += Seat(id, p?.shown ?: "Somebody", p?.avatar).also { it.until = SystemClock.elapsedRealtime() + RING } }
                scope.launch { delay(RING + 1_000); if (now.value === c && c.stage != Stage.ASKING) giveUpRinging(c) }
            }
            "hangup" -> { leave(seat); settle(c, if (c.stage == Stage.ASKING) CallEnd.MISSED else CallEnd.DONE, "") }
            "unreachable" -> { leave(seat); settle(c, CallEnd.FAILED, apart(c)) }
            "reject" -> { leave(seat); settle(c, CallEnd.DECLINED, if (c.many) "Nobody could join" else "Declined") }
            "busy" -> { leave(seat); settle(c, CallEnd.UNANSWERED, if (c.many) "Nobody could join" else "On another call") }
            // Only who is just coming is sent away. Whoever is in the call already stays, whatever an older app that comes thinks of the number.
            "full" -> if (c.since == 0L) { val there = c.others.map { it.who }; scope.launch { send(c, there, signal(c, "hangup")) }; end(c, CallEnd.FAILED, "The call is full") } else if (seat.place == Place.JOINING) { leave(seat); crowd(c) }
        }
    }

    /** A member of the group who was not rung (a group larger than a call) comes in. */
    private suspend fun newcomer(c: Call, x: Event.Call): Seat? {
        if (!c.group || x.signal.what !in setOf("accept", "here", "offer")) return null
        val p = e.tx { if (x.from in members(c.chat)) contact(x.from) ?: app.relay.core.Contact(x.from) else null } ?: return null
        return Seat(x.from, p.shown, p.avatar).also { c.seats += it }
    }

    private suspend fun express(x: Event.Call, what: String) { runCatching { post(e, listOf(x.from), CallSignal(x.signal.call, what, device = x.device.toLong(), can = CAN), x.chat.takeIf { it != x.from }, 60, null) } }

    /** Another phone of this person took part. */
    private fun own(x: Event.Call, c: Call?) {
        if (c == null) return
        when {
            c.stage == Stage.ASKING -> end(c, if (x.signal.what == "reject" || x.signal.what == "busy") CallEnd.DECLINED else CallEnd.ELSEWHERE, "")
            x.signal.what == "accept" && !c.mine && x.device < me.device -> end(c, CallEnd.ELSEWHERE, "Answered on another device")
        }
    }

    /** Signals about the call that rings inside the running one. */
    private suspend fun waitingSignal(x: Event.Call, w: Call) {
        val s = x.signal
        if (x.from == me.id) { if (s.what == "accept" || s.what == "reject" || s.what == "busy") { stopWaiting(); record(w, if (s.what == "accept") CallEnd.ELSEWHERE else CallEnd.DECLINED, false) }; return }
        val seat = w.seats.find { it.who == x.from } ?: return
        when (s.what) {
            "accept", "here", "ring", "again" -> { seat.device = x.device; seat.can = s.can }
            "hangup", "missed" -> if (x.from == w.caller || w.seats.none { it.here && it.who != x.from }) { stopWaiting(); record(w, CallEnd.MISSED, true) }
        }
    }

    private suspend fun rung(x: Event.Call, again: Boolean) {
        val s = x.signal
        val known = e.tx { call(s.call) } != null
        if (known && !again) return
        val chat = x.chat
        val group = chat != x.from
        val (item, names) = e.tx { chat(chat) to (s.people + x.from).distinct().filter { it != me.id }.map { it to contact(it) } }
        val who = names.find { it.first == x.from }?.second
        if (group && (item == null || item.left)) return
        if (!group && (item?.left == true || item == null && who?.bond != Bond.FRIEND)) return
        if (group && e.settings.value.groupRing == GroupRing.CONTACTS && who?.bond != Bond.FRIEND) return // the bar in the chat still shows the call
        val c = Call(s.call, chat, group, false, x.from, if (group) item!!.title else who?.shown ?: "Somebody", if (group) item!!.avatar else who?.avatar, x.at, s.video)
        names.forEach { (id, p) -> c.seats += Seat(id, p?.shown ?: "Somebody", p?.avatar) }
        c.seats.find { it.who == x.from }?.let { it.device = x.device; it.can = s.can }
        s.table?.let { t -> c.table = TableAsk(t.room, t.secret, t.game, c.seats.find { it.who == x.from }?.name ?: "Somebody", false, s.sdp == "seated") }
        val old = now.value?.takeIf { it.stage != Stage.OVER }
        if (e.now() - x.at > RING - EARLY) return if (known) Unit else record(c, CallEnd.MISSED, true)
        if (old != null) {
            if (old.id == c.id) { if (old.stage == Stage.ASKING) { old.seats.find { it.who == x.from }?.device = x.device; dusk(old, x) }; return } // rung again, perhaps from their other phone: its end counts now
            if (old.stage == Stage.CALLING && !group && old.chat == chat) { // both call each other at the same moment
                if (me.id < x.from) return
                val camera = old.camera
                // What this person has chosen while it rang goes along: whoever is muted or on hold stays so.
                c.muted = old.muted; c.hushed = old.hushed; c.hushedAt = old.hushedAt; c.held = old.held; c.front = old.front; c.filmed = old.filmed; c.wanted = old.wanted
                drop(old)
                now.value = c
                outside.incoming(c)
                return answer(camera)
            }
            if (old.stage == Stage.ASKING || waiting.value != null) { express(x, "busy"); return record(c, CallEnd.MISSED, true) }
            return wait(c, x)
        }
        if (waiting.value?.id == c.id) return
        c.soft = outside.sim
        c.unseen = outside.hidden
        now.value = c
        outside.incoming(c)
        dusk(c, x)
        express(x, "ringing")
    }

    /** How long a call that came at [at] may still ring here: it ends before its caller gives up, so that whoever can still touch "Answer" really is in the call. */
    private fun left(at: Long) = (RING - EARLY - (e.now() - at)).coerceIn(1_000, RING - EARLY)
    /** Nobody answers: the call stops ringing here. Rung softly, the caller hears "busy" before it would give up by itself. */
    private fun dusk(c: Call, x: Event.Call) {
        alarm?.cancel()
        alarm = scope.launch { delay(left(x.at)); if (c.stage == Stage.ASKING) { if (c.soft) express(x, "busy"); end(c, CallEnd.MISSED, "") } }
    }

    /** A second call while one runs: it rings softly inside; "busy" only when it is declined or not answered. */
    private suspend fun wait(c: Call, x: Event.Call) {
        c.soft = true
        waiting.value = c
        outside.waiting(c)
        express(x, "ringing")
        waitAlarm = scope.launch {
            delay(left(x.at)) // before the caller gives up, so that it hears "busy"
            if (waiting.value !== c) return@launch
            waitAlarm = null // stopWaiting would cancel this very job before "busy" is out
            stopWaiting()
            express(x, "busy")
            record(c, CallEnd.MISSED, true)
        }
    }

    /** The caller gave up. Also arrives, days later, on a phone that was off. */
    private suspend fun wasMissed(x: Event.Call, c: Call?) {
        if (c != null) { if (c.stage == Stage.ASKING && c.others.none { it.who != c.caller }) end(c, CallEnd.MISSED, ""); return }
        if (e.tx { call(x.signal.call) } != null) return
        val (item, who) = e.tx { chat(x.chat) to contact(x.from) }
        val group = x.chat != x.from
        if (item == null) return
        record(Call(x.signal.call, x.chat, group, false, x.from, if (group) item.title else who?.shown ?: "Somebody", null, x.signal.people.firstOrNull()?.toLongOrNull() ?: x.at, x.signal.video), CallEnd.MISSED, true)
    }

    /** Tells people who never answered that there was a call; waits on the server until their phone is on. */
    private fun missed(c: Call, late: List<Seat> = c.seats) {
        val to = late.filter { it.rung && it.device == 0 && it.place != Place.GONE }.map { it.who }
        if (to.isNotEmpty()) scope.launch { e.later(to, CallSignal(c.id, "missed", c.video, people = listOf(c.startedAt.toString())), c.chat.takeIf { c.group }, 7 * 86_400) }
    }

    // ---- calls going on in groups

    /** The first of those in a group call tells the other members who is in it; when the last one leaves, that it is over. */
    private fun tellLive(c: Call, force: Boolean = false) {
        if (!c.group || e.me.value == null || c.stage == Stage.ASKING || c.stage == Stage.CALLING && c.others.isEmpty()) return
        val inside = if (c.stage == Stage.OVER) emptyList() else (c.others.filter { it.place != Place.ASKED && it.place != Place.RINGING }.map { it.who } + me.id).distinct().sorted()
        if (inside.isNotEmpty() && inside.first() != me.id) return
        val key = c.id + inside.joinToString()
        val t = SystemClock.elapsedRealtime()
        if (!force && key == told || force && t - toldAt < LIVE_EVERY) return
        told = key; toldAt = t
        scope.launch {
            val out = runCatching { e.tx { members(c.chat) } }.getOrDefault(emptyList()).filter { it != me.id && it !in inside }
            val word = signal(c, "live", people = inside).copy(can = if (c.old) 0 else CAN)
            // In a large group only those who are connected at this moment hear it: kept for the others, it would be a hundred letters every few minutes.
            if (out.size >= Engine.SMALL_GROUP) e.whisper(out, word, c.chat) else send(c, out, word, LIVE / 1000)
        }
    }

    private suspend fun heardLive(x: Event.Call) {
        val s = x.signal
        if (x.from == me.id || e.now() - x.at > LIVE) return
        val item = e.tx { chat(x.chat)?.takeIf { it.kind == ChatKind.GROUP && !it.left && x.from in members(x.chat) } } ?: return
        val old = live.value[x.chat]
        if (old != null && old.call == s.call && old.at > x.at) return // an older word came late
        if (s.people.isEmpty()) { over += s.call; if (old?.call == s.call) forget(x.chat); return }
        if (s.call in over) return
        live.value = live.value + (x.chat to Live(s.call, x.chat, item.title, item.avatar, s.people, s.video, x.at, SystemClock.elapsedRealtime() + LIVE + 30_000, s.can))
        scope.launch { delay(LIVE + 31_000); prune() }
    }

    private fun forget(chat: String) { live.value = live.value - chat }
    private fun prune() { val t = SystemClock.elapsedRealtime(); live.value = live.value.filterValues { it.until > t } }

    // ---- connections

    private fun saver() = when (e.settings.value.callSaver) { Saver.ALWAYS -> true; Saver.MOBILE -> runCatching { e.media.metered() }.getOrDefault(false); else -> false }

    private fun begin(c: Call) {
        now.value = c
        c.begun = SystemClock.elapsedRealtime()
        route.fresh()
        turn = null
        val r = studio(graph)
        room = r
        c.saving = saver()
        c.offWifi = onlyVoice()
        if (c.offWifi && c.camera) { c.camera = false; c.filmed = true; c.note = ON_WIFI }
        if (c.held && c.camera) { c.camera = false; c.filmed = true }
        opening = scope.launch {
            r.open()
            if (c.stage == Stage.OVER) return@launch
            turn = runCatching { relays(e, false) }.getOrNull()
            if (c.stage == Stage.OVER) return@launch // hung up meanwhile: neither the microphone nor the camera goes on for a moment
            gate(c)
            if (c.held) r.sound(false)
            r.thrift(c.saving)
            r.lost = { scope.launch { if (now.value === c) cameraLost() } }
            r.own = { v -> if (!c.muted && !c.held && c.stage == Stage.ON) c.voice.add(v, if (c.echo) Voice.ABOVE_ECHO else Voice.ENOUGH) }
            r.tap = { x, rate, channels -> if (!c.muted && !c.held && c.stage != Stage.OVER) graph.tape.own(x, rate, channels) }
            r.unheard = { yes -> scope.launch { if (c.stage != Stage.OVER) { if (yes) c.note = UNHEARD else if (c.note == UNHEARD) c.note = "" } } }
            r.silent = { scope.launch { if (now.value === c && c.stage != Stage.OVER && c.stage != Stage.ASKING) leaveCall(c, "This phone could not play the sound of the call.") } }
            if (c.camera && !r.camera(true, c.front)) { c.camera = false; c.taken = true; c.note = TAKEN; tell(c) }
        }
        clock?.cancel()
        clock = scope.launch {
            var looked = SystemClock.elapsedRealtime()
            val loud = launch { e.settings.map { it.voiceLoud }.distinctUntilChanged().collect { r.loud(Volume.part(it)) } }
            while (c.stage != Stage.OVER) {
                delay(if (watched || c.atTable != null) 250 else 2_000) // nobody looks: the levels can wait, the connections are still watched
                for (s in c.seats.toList()) { // somebody may be added while a connection is asked
                    val w = s.wire ?: continue
                    if (SystemClock.elapsedRealtime() < s.askAfter) continue
                    // The clock waits for nobody for long: mending, the weak line and the way through somebody else hang on it, for all the others too.
                    val h = runCatching { withTimeoutOrNull(ANSWER) { w.health() } }.getOrNull()
                    if (h == null) { s.askAfter = SystemClock.elapsedRealtime() + LATER; continue }
                    s.level = s.level * 0.5f + h.level * 0.5f
                    s.weak = h.weak; s.poor = h.poor
                    if (s.place == Place.ON) h.small?.let { way(c, s, it, SystemClock.elapsedRealtime()) }
                    if (s.place == Place.ON) straight(s, h.passed, SystemClock.elapsedRealtime())
                    if (h.reach != null && (c.camera || c.sharing) && !s.unwanted && !s.unseen && s.place == Place.ON && s.line.look(SystemClock.elapsedRealtime(), h.reach)) picture(c, s)
                }
                c.seats.forEach { it.voice.look() }; c.voice.look()
                c.echo = c.seats.any { it.voice.speaks }
                graph.tape.look(c); graph.captions.look(c)
                ask(c)
                val t = SystemClock.elapsedRealtime()
                behind(c, t)
                if (t - looked < 4_000) continue
                looked = t
                // Whoever came in and was never reached holds nobody in a call that all the others have left.
                if (c.stage != Stage.ASKING && c.others.isNotEmpty() && c.others.all { it.place != Place.ON && it.place != Place.LOST && t - maxOf(it.tried, c.begun) > NEVER }) {
                    unreachable(c, c.others.map { it.who }); c.others.toList().forEach(::leave)
                    settle(c, CallEnd.FAILED, if (c.since > 0) "The connection was lost" else apart(c)); continue
                }
                c.seats.filter { it.place == Place.LOST }.forEach { s ->
                    if (t - s.lostAt > PATIENCE) { leave(s); settle(c, if (c.answeredAt > 0) CallEnd.DONE else CallEnd.FAILED, "The connection was lost") } else mend(c, s)
                }
                rescue(c, t)
                lookForHelp(c, t)
                keepUp(c, t)
                wifi(c)
                val saving = saver()
                if (saving != c.saving) { c.saving = saving; room?.thrift(saving); c.seats.forEach { portion(c, it) } }
                if (c.stage == Stage.ON) tellLive(c, force = true)
            }
            loud.cancel()
        }
    }

    private suspend fun cameraLost() {
        val c = now.value?.takeIf { it.camera } ?: return
        camera(false)
        c.wanted = true
        c.note = "The camera stopped. Another app may be using it."
    }

    private suspend fun join(c: Call, s: Seat, device: Int) {
        if (s.wire != null && s.device == device) return
        opening?.join()
        if (now.value !== c || c.stage == Stage.OVER) return // hung up while this phone got ready; another call may have begun
        val r = room ?: return
        s.wire?.let(::closed)
        s.device = device
        s.place = Place.JOINING
        s.tried = SystemClock.elapsedRealtime(); s.askAfter = 0
        s.told = ""; s.hid = 0; s.passed = false; s.straight = 0; s.view = 0; s.unseen = false // a new connection knows nothing of the one before
        r.many = c.many // before the connection is made: it decides which encoder it gets
        if (c.stage == Stage.CALLING) { c.stage = Stage.JOINING; outside.answered(c); watch(c) } // who was called has said so already
        // Where this connection can be reached: found in bursts, sent together. What is found while the last ones are on their way goes out after them,
        // or the two phones wait for an address that is never told. Those of an earlier connection to the same person end with it.
        var own: Wire? = null
        val found = ArrayList<Ice>()
        var telling: Job? = null
        own = r.wire(turn, e.settings.value.relayCalls, object : Wire.Events {
            override fun ice(x: Ice) {
                scope.launch {
                    found += x
                    if (telling?.isActive != true) telling = scope.launch {
                        var failed = 0
                        while (found.isNotEmpty() && failed < 20) { // as long as [INSIST]
                            delay(if (failed == 0) 120L else 1_000L)
                            if (s.wire !== own) return@launch
                            val all = found.toList(); found.clear()
                            if (send(c, listOf(s.who), signal(c, "ice", s, ice = all))) failed = 0 else { found.addAll(0, all); failed++ }
                        }
                    }
                }
            }
            override fun up() {
                scope.launch {
                    if (s.place == Place.GONE || s.wire !== own) return@launch
                    s.place = Place.ON; s.lostAt = 0; heard(c)
                    if (s.side != null) s.passed = true // until WebRTC says that it found a better way
                    passage?.changed(s.who)
                    // who came in later learns of the table and of the small pictures too
                    c.table?.takeIf { it.mine && graph.tables.rooms.value[it.room]?.status.let { x -> x == null || x == "lobby" } }?.let { send(c, listOf(s.who), tableSignal(c, it)) }
                    if (c.atTable != null) send(c, listOf(s.who), signal(c, "small", sdp = smallWords(c)))
                    if (c.offWifi || c.small) filmless(c, listOf(s))
                    graph.captions.again(c, s)
                    if (c.taken && !c.camera) state(c, s) // they were promised a picture before this phone knew that there is none
                }
            }
            override fun lost() { scope.launch { if (s.wire === own && s.place != Place.GONE && s.place != Place.LOST) { s.place = Place.LOST; s.level = 0f; s.voice.rest(); s.lostAt = SystemClock.elapsedRealtime(); restage(c); mend(c, s); passage?.changed(s.who) } } }
            override fun side(packet: java.nio.ByteBuffer) { passage?.arrived(s.who, packet) }
            override fun sided() { passage?.changed(s.who) }
            override fun picture(track: Any?) { scope.launch { if (s.wire === own) s.picture = track } }
            override fun turned() { scope.launch { if (s.wire === own) runCatching { s.wire?.health() }.getOrNull()?.small?.let { if (s.place == Place.ON) way(c, s, it, SystemClock.elapsedRealtime()) } } }
            override fun loud(v: Float) { if (!c.held && s.place == Place.ON) s.voice.add(v) }
            override fun sound(x: java.nio.ByteBuffer, n: Int, rate: Int, channels: Int) { if (!c.held) { graph.tape.other(s.who, x, n, rate, channels); graph.captions.other(c, s, x, n, rate, channels) } }
        })
        s.wire = own
        s.wire?.step(going(s))
        s.side?.let { s.wire?.way(it) }
        openPassage(c)
        c.extra?.let { s.wire?.relay(it) }
        if (c.small) s.wire?.films(false)
        c.seats.forEach { it.wire?.fit(it.ask); portion(c, it) }
        crowd(c)
    }

    /** The caller waits as long for a connection as the answering phone, and then knows why it did not come. */
    private fun watch(c: Call) = scope.launch {
        delay(32_000)
        if (now.value !== c || c.stage != Stage.JOINING) return@launch
        val there = c.others.map { it.who }
        if (c.seats.any { !it.here && it.place != Place.GONE }) { c.others.toList().forEach(::leave); c.stage = Stage.CALLING } else end(c, CallEnd.FAILED, apart(c)) // the others of a group still ring, and may well be reached
        unreachable(c, there)
    }

    /** Newer phones hear the reason, older ones only the hangup; the reason goes first, and has a moment to be read first. */
    private fun unreachable(c: Call, to: List<String>) = scope.launch {
        send(c, to, signal(c, "unreachable"))
        delay(1_000)
        send(c, to, signal(c, "hangup"))
    }

    private suspend fun offer(c: Call, s: Seat, restart: Boolean) { val w = s.wire ?: return; val x = w.offer(restart) ?: return; if (s.wire === w) agree(c, s) { signal(c, "offer", s, x) } }

    /** The two agree on their first connection: without this word they would wait for each other. It does not hold up what else is heard. A later one is asked for anew by [mend]. */
    private suspend fun agree(c: Call, s: Seat, x: () -> CallSignal) {
        val w = s.wire
        if (!send(c, listOf(s.who), x())) scope.launch { delay(1_000); if (s.wire === w && s.place == Place.JOINING) insist(c, listOf(s.who), x) { now.value === c && s.wire === w && s.place == Place.JOINING } }
    }
    private fun drain(s: Seat) { s.waiting.forEach { s.wire?.add(it) }; s.waiting.clear() }

    /** Looks for a new way to the other phone after the old one broke. */
    private fun mend(c: Call, s: Seat) {
        if (now.value !== c || c.stage == Stage.OVER) return
        scope.launch { runCatching { if (leads(s)) offer(c, s, true) else send(c, listOf(s.who), signal(c, "restart", s)) } }
    }

    private fun heard(c: Call) {
        if (c.since == 0L) {
            c.since = SystemClock.elapsedRealtime(); c.answeredAt = e.now(); outside.told(c); if (!c.many) alarm?.cancel()
            // Kept at once: if the app is killed, the history still has the call.
            c.saved = scope.launch { runCatching { e.chats.saveCall(CallRow(c.id, c.chat, c.caller, c.mine, c.video, c.startedAt, c.answeredAt, 0, CallEnd.DONE, true)) } }
        }
        restage(c)
        tellLive(c)
    }

    private fun restage(c: Call) {
        if (c.stage == Stage.OVER || c.since == 0L) return
        c.stage = if (c.others.any { it.place == Place.ON } || c.others.isEmpty()) Stage.ON else Stage.LOST
        graph.tape.look(c)
    }

    private fun leave(s: Seat) { s.place = Place.GONE; passage?.let { it.drop(s.who); it.changed(s.who) }; s.side = null; s.passed = false; s.straight = 0; s.through = ""; s.wire?.let(::closed); s.wire = null; s.device = 0; s.picture = null; s.camera = false; s.rests = false; s.reads = ""; s.unsent = false; s.unwanted = false; s.voices = false; s.better = 0; s.line = WeakLine(); s.level = 0f; s.voice.rest(); s.waiting.clear() }

    /** Ends the call when nobody is left who is in it or could still come. */
    private fun settle(c: Call, end: Int, note: String) {
        crowd(c)
        if (c.others.isNotEmpty() || c.stage != Stage.ASKING && c.seats.any { it.place == Place.ASKED || it.place == Place.RINGING }) { restage(c); return tellLive(c) }
        val late = perhaps(c)
        if (late.isNotEmpty()) scope.launch { parted(c, late, "hangup") }
        end(c, if (c.answeredAt > 0) CallEnd.DONE else end, note)
    }

    private fun drop(c: Call) {
        val mine = now.value === c // what is open belongs to the call that runs
        c.stage = Stage.OVER
        // First of all, before anything that takes time or may go wrong: nobody hears or sees this phone any more.
        if (mine) room?.let { r -> runCatching { r.cut() } }
        runCatching { graph.tape.end(c) }.onFailure { app.relay.core.Diary.note(app.relay.core.Diary.Kind.CALL_FAILED, it) }
        runCatching { graph.captions.end(c) }
        if (mine) { alarm?.cancel(); clock?.cancel() }
        val begun = c.draft.trim()
        if (begun.isNotEmpty()) { c.draft = ""; c.kept = true; scope.launch { runCatching { e.chats.change(c.chat) { it.copy(draft = listOf(it.draft.trim(), begun).filter(String::isNotEmpty).joinToString("\n")) } } } }
        val lines = c.seats.mapNotNull { s -> s.wire?.let { s.who to it } }
        c.seats.forEach { it.wire = null; it.picture = null }
        if (!mine) return lines.forEach { (_, w) -> closed(w) }
        val r = room
        room = null
        shut(lines, r, opening)
    }

    private fun end(c: Call, end: Int, note: String) {
        if (c.stage == Stage.OVER) return
        val last = c.others.none { it.place == Place.ON || it.place == Place.LOST }
        val was = c.stage
        drop(c)
        c.note = note
        c.sharing = false
        outside.ended(c, end)
        if (c.group && last && was != Stage.ASKING && c.since > 0) tellLive(c)
        if (end == CallEnd.MISSED && c.unseen) scope.launch { runCatching { e.save { it.copy(missedLocked = true) } } }
        scope.launch { record(c, end, end == CallEnd.MISSED) }
        val w = waiting.value
        if (w != null && w !== c) { // the call that waited rings now as any other
            stopWaiting()
            now.value = w
            outside.incoming(w)
            alarm = scope.launch { delay(left(w.startedAt)); if (w.stage == Stage.ASKING) { send(w, listOf(w.caller), signal(w, "busy")); end(w, CallEnd.MISSED, "") } }
            return
        }
        scope.launch { delay(if (note.isEmpty()) 700 else 12_000); if (now.value === c && !c.stays) gone() }
    }

    private suspend fun record(c: Call, end: Int, tell: Boolean) {
        c.saved?.join()
        val row = CallRow(c.id, c.chat, c.caller, c.mine, c.video, c.startedAt, c.answeredAt, e.now(), end, end != CallEnd.MISSED)
        e.chats.saveCall(row)
        if (tell) outside.missed(row, c.title)
    }

    companion object {
        const val RING = 45_000L
        /** So much earlier than its caller gives up, a phone stops ringing. */
        private const val EARLY = 5_000L
        /** So long "not muted" has to stand before anybody is heard by it. */
        const val LIFT = 600L
        /** So long a word that must arrive is said again; a phone that changes its network has the new one long before. */
        const val INSIST = 20_000L
        const val PATIENCE = 30_000L
        /** So long a connection may think about how it is, and so long it is left alone when it did not say. */
        const val ANSWER = 3_000L
        const val LATER = 20_000L
        /** After so long without a first connection somebody counts as never reached. */
        const val NEVER = 60_000L
        /** So long whoever left a group's call takes it to go on, until the others say so themselves. */
        private const val AFTER = 15_000L
        /** So long a call between two looks for a way before it asks for the small relay; [watch] and the answering phone give up after 30 seconds. */
        const val RESCUE = 9_000L
        /** Whoever is reached through a third phone gets the picture of a call with so many others: with the voice it fits into [Passer.RATE]. */
        private const val THROUGH = 6
        /** So long two phones of a larger call look for a way by themselves before a third one is asked. */
        const val SOLO = 6_000L
        /** On the small relay: how often a better way is looked for, and how long it has to hold before the pictures come back. */
        const val SEEK = 60_000L
        const val HOLDS = 5_000L
        /** With these somebody leaves a call. */
        private val ENDS = setOf("hangup", "unreachable", "reject", "busy")
        /** How long the one who set a table reads who comes to it. */
        const val NEWS = 8_000L
        /** How many people a call holds, and with how many of them there are pictures. Each phone sends to every other one: whoever is silent sends almost nothing, and a picture is made once for all. */
        const val PEOPLE = 32
        const val VIDEO_PEOPLE = 8
        /** The same while an app of version 1.1.0 or older is in the call. */
        const val OLD_PEOPLE = 6
        const val OLD_VIDEO = 4
        /** A picture that is not on the screen is still sent for so long: a short look at another app changes nothing. */
        private const val UNSEEN = 3_000L
        /** What a recording needs of each picture. */
        private const val TAPED = 480
        /** What this app can do in a call ([CallSignal.can]). */
        const val CAN = 2
        /** So long an ordinary call has the sound, or has let it go, before the app acts on it by itself: Android's own word comes first. */
        const val TAKES = 1_500L
        private const val OLDER = "somebody here has an older version of the app"
        private fun full(most: Int, old: Boolean) = "This call is full. " + if (old) "Up to $most people can talk, because $OLDER." else "Up to $most people can talk in one call."
        internal fun tooMany(what: String, most: Int, old: Boolean) = "$what works with up to $most people" + if (old) ", because $OLDER." else if (what == "Video") ". It comes back when there are fewer." else "."
        /** After so long nobody remembers that the camera only waited. */
        private const val FORGOTTEN = 120_000L
        /** The page only says why the camera waits: it goes when the camera may film again. */
        internal fun waits(note: String) = note in WAITING || " works with up to " in note
        /** How long word of a group call is good for, and how often it is repeated. */
        const val LIVE = 300_000L
        const val LIVE_EVERY = 240_000L
        fun intent(c: android.content.Context, act: String = "", of: String? = null) = Intent(c, CallActivity::class.java).setAction(act).setData(of?.let { android.net.Uri.fromParts("call", it, null) }).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

/** Pictures at a table are asked for in steps of this many pixels. */
internal const val FIT_STEP = 120
internal const val FEWER = "This phone shows ${Effort.SOME} pictures at a time, so that the voices stay clear."

internal const val AGAIN = "Video works again. Touch \u201cVideo\u201d to be seen."
internal const val TAKEN = "The camera is in use by another app"
internal const val RESTING = "Your camera rests while the call is not on the screen."
internal const val UNHEARD = "Another app is using the microphone. The others cannot hear you yet."

/** The size a "small" signal asks for: its number, a middle size for the older "yes", nothing for the call page. */
internal fun wantOf(words: String): Int = when { words.isEmpty() -> 0; else -> words.toIntOrNull()?.coerceIn(FIT_STEP, 4_000) ?: 480 }
