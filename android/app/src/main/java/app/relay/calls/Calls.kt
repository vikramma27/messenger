package app.relay.calls

import android.content.Intent
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.relay.Graph
import app.relay.core.CallEnd
import app.relay.core.CallRow
import app.relay.core.CallSignal
import app.relay.core.ChatKind
import app.relay.core.Engine
import app.relay.core.Event
import app.relay.core.Ice
import app.relay.core.Turn
import app.relay.core.newId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class Stage { ASKING, CALLING, JOINING, ON, LOST, OVER }
enum class Place { ASKED, RINGING, JOINING, ON, LOST, GONE }

/** Another person in a call. Each pair of phones has its own connection; no server mixes or sees anything. */
@Stable
class Seat(val who: String, val name: String, val avatar: String?) {
    var device by mutableIntStateOf(0) // the phone they answered with
    var place by mutableStateOf(Place.ASKED)
    var muted by mutableStateOf(false)
    var camera by mutableStateOf(false)
    var level by mutableFloatStateOf(0f)
    var weak by mutableStateOf(false)
    var picture by mutableStateOf<Any?>(null)
    internal var wire: Wire? = null
    internal val waiting = ArrayList<Ice>() // came before the connection was there
    internal val mine = ArrayList<Ice>()
    internal var flush: Job? = null
    internal var lostAt = 0L
    val here get() = device != 0 && place != Place.GONE
}

@Stable
class Call(val id: String, val chat: String, val group: Boolean, val mine: Boolean, val caller: String, val title: String, val avatar: String?, val startedAt: Long, video: Boolean) {
    var stage by mutableStateOf(if (mine) Stage.CALLING else Stage.ASKING)
    var video by mutableStateOf(video) // began as, or became, a video call
    var camera by mutableStateOf(false)
    var front by mutableStateOf(true)
    var muted by mutableStateOf(false)
    var held by mutableStateOf(false)
    var since by mutableLongStateOf(0) // elapsedRealtime when the first person was heard
    var note by mutableStateOf("")
    /** The camera should be on, but the phone did not give it. */
    var wanted = false
    var answeredAt = 0L
    val seats = mutableStateListOf<Seat>()
    val others get() = seats.filter { it.here }
    val weak get() = others.any { it.weak }
}

/** What moves sound and pictures. Tests use one without a camera and a microphone. */
interface Studio {
    suspend fun open()
    fun wire(turn: Turn?, relayOnly: Boolean, on: Wire.Events): Wire
    fun mic(on: Boolean)
    fun sound(on: Boolean)
    /** False when there is no camera or another app has it. */
    fun camera(on: Boolean, front: Boolean): Boolean
    val self: Any?
    /** Called when the camera fails or is taken away while it films. */
    var lost: () -> Unit
    fun close()
}

/** The connection with one phone. */
interface Wire {
    interface Events { fun ice(x: Ice); fun up(); fun lost(); fun picture(track: Any?) }
    class Health(val level: Float, val weak: Boolean)
    suspend fun offer(restart: Boolean): String
    suspend fun answer(offer: String): String
    suspend fun accept(answer: String)
    fun add(x: Ice)
    suspend fun health(): Health
    fun share(people: Int)
    fun close()
}

/**
 * Starts, answers and ends calls. Everything runs on the main thread, so that the order of
 * events is the order they came in. Signals travel as encrypted messages; the keys for sound and
 * pictures are part of them, which makes the media end-to-end encrypted as well.
 */
class Calls(private val graph: Graph, private val studio: (Graph) -> Studio = { RtcStudio(it.app) }, private val outside: Outside = PhoneOutside(graph)) {
    /** What a call does to the rest of the phone: ringing, notifications, sound devices, the service. */
    interface Outside {
        val route: Route
        fun incoming(c: Call)
        fun outgoing(c: Call)
        fun answered(c: Call)
        fun ended(c: Call, end: Int)
        fun missed(row: CallRow, title: String)
    }

    private val scope = graph.scope
    private lateinit var e: Engine
    val now = MutableStateFlow<Call?>(null)
    val busy = now.map { it != null && it.stage != Stage.OVER }.stateIn(scope, SharingStarted.Eagerly, false)
    val route: Route get() = outside.route
    var room: Studio? = null
        private set
    private var turn: Turn? = null
    private var clock: Job? = null
    private var alarm: Job? = null
    private var opening: Job? = null

    fun start(e: Engine) {
        this.e = e
        scope.launch { e.events.collect { if (it is Event.Call) try { take(it) } catch (x: CancellationException) { throw x } catch (x: Exception) { Log.w("calls", "signal ${it.signal.what}: ${x.javaClass.simpleName}") } } }
        scope.launch { e.online.collectLatest { if (it == app.relay.core.Online.ON) now.value?.seats?.filter { s -> s.place == Place.LOST }?.forEach(::mend) } }
    }

    private val me get() = e.me.value!!
    private fun key(who: String, device: Int) = "$who/$device"
    private fun leads(s: Seat) = key(me.id, me.device) < key(s.who, s.device)
    private fun signal(c: Call, what: String, s: Seat? = null, sdp: String = "", ice: List<Ice> = emptyList(), people: List<String> = emptyList()) =
        CallSignal(c.id, what, c.video, sdp, ice, people, (s?.device ?: 0).toLong(), c.muted || c.held, c.camera)

    /** Sends and says whether it worked. A lost signal is repaired by the next attempt to connect. */
    private suspend fun send(c: Call, to: List<String>, x: CallSignal, ttl: Long = 60, sync: Boolean = false): Boolean = try {
        if (to.isNotEmpty()) e.express(to, x, c.chat.takeIf { c.group }, ttl, c.chat.takeIf { sync })
        true
    } catch (x: CancellationException) { throw x } catch (_: Exception) { false }

    // ---- this person acts

    /** Rings a contact or everybody in a group. */
    suspend fun ring(chat: String, video: Boolean): Boolean {
        now.value?.let { if (it.stage != Stage.OVER) return it.chat == chat }
        val (item, people) = e.tx { chat(chat) to (if (chat(chat)?.kind == ChatKind.GROUP) members(chat).filter { it != me.id } else listOf(chat)).map { it to contact(it) } }
        val group = item?.kind == ChatKind.GROUP
        val first = people.first().second
        val c = Call(newId(), chat, group, true, me.id, if (group) item!!.title else first?.shown.orEmpty(), if (group) item!!.avatar else first?.avatar, e.now(), video)
        people.forEach { (id, p) -> c.seats += Seat(id, p?.shown ?: "Somebody", p?.avatar) }
        c.camera = video && people.size < VIDEO_PEOPLE
        begin(c)
        outside.outgoing(c)
        if (!hidden(c)) return true
        if (!send(c, people.map { it.first }, signal(c, "ring", people = people.map { it.first } + me.id), RING / 1000)) { end(c, CallEnd.FAILED, "No connection to the service"); return true }
        alarm = scope.launch { delay(RING); if (c.stage == Stage.CALLING) { missed(c); end(c, CallEnd.UNANSWERED, "No answer") } else giveUpRinging(c) }
        return true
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

    /** Rings the people of a group who are not in the call. */
    fun ringAgain() {
        val c = now.value ?: return
        val out = c.seats.filter { !it.here }
        out.forEach { it.place = Place.ASKED }
        scope.launch { send(c, out.map { it.who }, signal(c, "ring", people = c.seats.map { it.who } + me.id), RING / 1000); delay(RING); giveUpRinging(c) }
    }

    private fun giveUpRinging(c: Call) = c.seats.filter { !it.here }.forEach { it.place = Place.GONE }

    fun answer(video: Boolean) {
        val c = now.value?.takeIf { it.stage == Stage.ASKING } ?: return
        c.stage = Stage.JOINING
        c.camera = video && c.seats.size < VIDEO_PEOPLE
        alarm?.cancel()
        begin(c)
        outside.answered(c)
        scope.launch {
            if (!hidden(c)) return@launch send(c, c.others.map { it.who }, signal(c, "hangup")).let {}
            if (!send(c, c.seats.map { it.who }, signal(c, "accept"), sync = true)) return@launch end(c, CallEnd.FAILED, "No connection to the service")
            delay(30_000)
            if (c.stage == Stage.JOINING) { send(c, c.others.map { it.who }, signal(c, "hangup")); end(c, CallEnd.FAILED, "The phones could not reach each other") }
        }
    }

    fun decline() {
        val c = now.value?.takeIf { it.stage == Stage.ASKING } ?: return
        scope.launch { send(c, listOf(c.caller), signal(c, "reject"), sync = true) }
        end(c, CallEnd.DECLINED, "")
    }

    fun hangUp() {
        val c = now.value ?: return
        if (c.stage == Stage.ASKING) return decline()
        if (c.stage == Stage.OVER) return close()
        val there = c.seats.filter { it.place != Place.GONE }.map { it.who }
        scope.launch { send(c, there, signal(c, "hangup")) }
        missed(c)
        end(c, if (c.answeredAt > 0) CallEnd.DONE else CallEnd.UNANSWERED, "")
    }

    /** Takes the "call ended" page away. */
    fun close() { if (now.value?.stage == Stage.OVER) now.value = null }

    fun mute(on: Boolean) { val c = now.value ?: return; c.muted = on; room?.mic(!on && !c.held); tell(c) }
    fun hold(on: Boolean) { val c = now.value ?: return; if (c.held == on) return; c.held = on; room?.mic(!on && !c.muted); room?.sound(!on); tell(c) }
    fun camera(on: Boolean) {
        val c = now.value ?: return
        if (on && c.others.size >= VIDEO_PEOPLE) { c.note = "Video works with up to $VIDEO_PEOPLE people"; return }
        c.wanted = false
        val ok = room?.camera(on, c.front) != false
        c.camera = on && ok
        c.note = if (on && !ok) "The camera is in use by another app" else ""
        if (c.camera && !c.video) { c.video = true; route.prefer(true) }
        tell(c)
    }
    /** Another app took the camera, or Android closed it: the other side gets a face instead of a black picture. */
    private fun cameraLost() {
        val c = now.value?.takeIf { it.camera } ?: return
        camera(false)
        c.wanted = true
        c.note = "The camera stopped. Another app may be using it."
    }

    /** The page is in front again: a camera that was refused in the background gets a second try. */
    fun wake() { if (now.value?.takeIf { it.wanted && it.stage == Stage.ON } != null) camera(true) }

    fun flip() { val c = now.value ?: return; c.front = !c.front; room?.camera(c.camera, c.front) }
    private fun tell(c: Call) = scope.launch { send(c, c.others.map { it.who }, signal(c, "state")) }

    // ---- signals

    private suspend fun take(x: Event.Call) {
        val s = x.signal
        val c = now.value?.takeIf { it.id == s.call && it.stage != Stage.OVER }
        if (x.from == me.id) return own(x, c)
        if (s.what == "ring") return rung(x)
        if (s.what == "missed") return wasMissed(x, c)
        if (c == null) { if (s.what == "accept" || s.what == "offer") express(x, "hangup"); return }
        if (s.device != 0L && s.device != me.device.toLong()) return
        val seat = c.seats.find { it.who == x.from } ?: return
        when (s.what) {
            "ringing" -> if (seat.place == Place.ASKED) seat.place = Place.RINGING
            "accept", "here" -> {
                if (c.stage == Stage.ASKING) { seat.device = x.device; return } // they are in; this phone has not answered yet
                if (c.others.count { it.who != x.from } >= PEOPLE - 1) return express(x, "full")
                seat.camera = s.camera; seat.muted = s.muted
                join(c, seat, x.device)
                if (leads(seat)) offer(c, seat, false) else if (s.what == "accept") send(c, listOf(seat.who), signal(c, "here", seat))
            }
            "offer" -> {
                if (c.stage == Stage.ASKING) return
                seat.camera = s.camera; seat.muted = s.muted
                join(c, seat, x.device)
                val w = seat.wire ?: return
                val a = w.answer(s.sdp)
                drain(seat)
                send(c, listOf(seat.who), signal(c, "answer", seat, a))
            }
            "answer" -> { seat.wire?.accept(s.sdp); drain(seat) }
            "ice" -> { seat.waiting += s.ice; if (seat.wire != null) drain(seat) }
            "restart" -> if (seat.wire != null && leads(seat)) offer(c, seat, true)
            "state" -> { seat.muted = s.muted; seat.camera = s.camera; if (s.camera) c.video = true }
            "hangup" -> { leave(seat); settle(c, if (c.stage == Stage.ASKING) CallEnd.MISSED else CallEnd.DONE, "") }
            "reject" -> { leave(seat); settle(c, CallEnd.DECLINED, if (c.group) "Nobody could join" else "Declined") }
            "busy" -> { leave(seat); settle(c, CallEnd.UNANSWERED, if (c.group) "Nobody could join" else "On another call") }
            "full" -> end(c, CallEnd.FAILED, "The call is full")
        }
    }

    private suspend fun express(x: Event.Call, what: String) { runCatching { e.express(listOf(x.from), CallSignal(x.signal.call, what, device = x.device.toLong()), x.chat.takeIf { it != x.from }) } }

    /** Another phone of this person took part. */
    private fun own(x: Event.Call, c: Call?) {
        if (c == null) return
        when {
            c.stage == Stage.ASKING -> end(c, if (x.signal.what == "reject") CallEnd.DECLINED else CallEnd.ELSEWHERE, "")
            x.signal.what == "accept" && !c.mine && x.device < me.device -> end(c, CallEnd.ELSEWHERE, "Answered on another device")
        }
    }

    private suspend fun rung(x: Event.Call) {
        val s = x.signal
        if (e.tx { call(s.call) } != null) return
        val chat = x.chat
        val group = chat != x.from
        val (item, names) = e.tx { chat(chat) to (s.people + x.from).distinct().filter { it != me.id }.map { it to contact(it) } }
        if (item == null || item.left) return
        val who = names.find { it.first == x.from }?.second
        val c = Call(s.call, chat, group, false, x.from, if (group) item.title else who?.shown ?: "Somebody", if (group) item.avatar else who?.avatar, x.at, s.video)
        names.forEach { (id, p) -> c.seats += Seat(id, p?.shown ?: "Somebody", p?.avatar) }
        c.seats.find { it.who == x.from }?.device = x.device
        val old = now.value?.takeIf { it.stage != Stage.OVER }
        if (e.now() - x.at > RING) return record(c, CallEnd.MISSED, true)
        if (old != null) {
            if (old.id == c.id) return
            if (old.stage == Stage.CALLING && !group && old.chat == chat) { // both call each other at the same moment
                if (me.id < x.from) return
                val camera = old.camera
                drop(old)
                now.value = c
                outside.incoming(c)
                return answer(camera)
            }
            express(x, "busy")
            return record(c, CallEnd.MISSED, true)
        }
        now.value = c
        outside.incoming(c)
        alarm?.cancel()
        alarm = scope.launch { delay(RING + 5_000); if (c.stage == Stage.ASKING) end(c, CallEnd.MISSED, "") }
        express(x, "ringing")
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
    private fun missed(c: Call) {
        val to = c.seats.filter { it.device == 0 && it.place != Place.GONE }.map { it.who }
        if (to.isNotEmpty()) scope.launch { e.later(to, CallSignal(c.id, "missed", c.video, people = listOf(c.startedAt.toString())), c.chat.takeIf { c.group }, 7 * 86_400) }
    }

    // ---- connections

    private fun begin(c: Call) {
        now.value = c
        turn = null
        val r = studio(graph)
        room = r
        opening = scope.launch {
            r.open()
            turn = runCatching { e.net().turn() }.getOrNull()
            r.mic(!c.muted)
            r.lost = { scope.launch { cameraLost() } }
            if (c.camera && !r.camera(true, c.front)) c.camera = false
        }
        clock?.cancel()
        clock = scope.launch {
            var n = 0
            while (c.stage != Stage.OVER) {
                delay(250)
                for (s in c.seats) {
                    val w = s.wire ?: continue
                    val h = runCatching { w.health() }.getOrNull() ?: continue
                    s.level = s.level * 0.5f + h.level * 0.5f
                    s.weak = h.weak
                }
                if (n++ % 16 == 15) c.seats.filter { it.place == Place.LOST }.forEach { s ->
                    if (SystemClock.elapsedRealtime() - s.lostAt > PATIENCE) { leave(s); settle(c, if (c.answeredAt > 0) CallEnd.DONE else CallEnd.FAILED, "The connection was lost") } else mend(s)
                }
            }
        }
    }

    private suspend fun join(c: Call, s: Seat, device: Int) {
        if (s.wire != null && s.device == device) return
        opening?.join()
        val r = room ?: return
        s.wire?.close()
        s.device = device
        s.place = Place.JOINING
        if (c.stage == Stage.CALLING) { c.stage = Stage.JOINING; outside.answered(c) } // who was called has said so already
        s.wire = r.wire(turn, e.settings.value.relayCalls, object : Wire.Events {
            override fun ice(x: Ice) { scope.launch { s.mine += x; if (s.flush?.isActive != true) s.flush = scope.launch { delay(120); val all = s.mine.toList(); s.mine.clear(); if (!send(c, listOf(s.who), signal(c, "ice", s, ice = all))) s.mine.addAll(0, all) } } }
            override fun up() { scope.launch { if (s.place == Place.GONE) return@launch; s.place = Place.ON; s.lostAt = 0; heard(c) } }
            override fun lost() { scope.launch { if (s.place != Place.GONE && s.place != Place.LOST) { s.place = Place.LOST; s.level = 0f; s.lostAt = SystemClock.elapsedRealtime(); restage(c); mend(s) } } }
            override fun picture(track: Any?) { scope.launch { s.picture = track } }
        })
        c.seats.forEach { it.wire?.share(c.others.size) }
    }

    private suspend fun offer(c: Call, s: Seat, restart: Boolean) { val w = s.wire ?: return; send(c, listOf(s.who), signal(c, "offer", s, w.offer(restart))) }
    private fun drain(s: Seat) { s.waiting.forEach { s.wire?.add(it) }; s.waiting.clear() }

    /** Looks for a new way to the other phone after the old one broke. */
    private fun mend(s: Seat) {
        val c = now.value ?: return
        scope.launch { runCatching { if (leads(s)) offer(c, s, true) else send(c, listOf(s.who), signal(c, "restart", s)) } }
    }

    private fun heard(c: Call) {
        if (c.since == 0L) { c.since = SystemClock.elapsedRealtime(); c.answeredAt = e.now(); if (!c.group) alarm?.cancel() }
        restage(c)
    }

    private fun restage(c: Call) {
        if (c.stage == Stage.OVER || c.since == 0L) return
        c.stage = if (c.others.any { it.place == Place.ON } || c.others.isEmpty()) Stage.ON else Stage.LOST
    }

    private fun leave(s: Seat) { s.place = Place.GONE; s.wire?.close(); s.wire = null; s.device = 0; s.picture = null; s.camera = false; s.level = 0f; s.waiting.clear(); s.mine.clear() }

    /** Ends the call when nobody is left who is in it or could still come. */
    private fun settle(c: Call, end: Int, note: String) {
        if (c.others.isNotEmpty() || c.stage != Stage.ASKING && c.seats.any { it.place == Place.ASKED || it.place == Place.RINGING }) return restage(c)
        end(c, if (c.answeredAt > 0) CallEnd.DONE else end, note)
    }

    private fun drop(c: Call) {
        c.stage = Stage.OVER
        alarm?.cancel(); clock?.cancel()
        c.seats.forEach { it.wire?.close(); it.wire = null; it.picture = null }
        val r = room
        val o = opening
        room = null
        if (r != null) scope.launch { o?.join(); r.close() }
    }

    private fun end(c: Call, end: Int, note: String) {
        if (c.stage == Stage.OVER) return
        drop(c)
        c.note = note
        outside.ended(c, end)
        scope.launch { record(c, end, end == CallEnd.MISSED) }
        scope.launch { delay(if (note.isEmpty()) 700 else 12_000); if (now.value === c) now.value = null }
    }

    private suspend fun record(c: Call, end: Int, tell: Boolean) {
        val row = CallRow(c.id, c.chat, c.caller, c.mine, c.video, c.startedAt, c.answeredAt, e.now(), end, end != CallEnd.MISSED)
        e.chats.saveCall(row)
        if (tell) outside.missed(row, c.title)
    }

    companion object {
        const val RING = 45_000L
        const val PATIENCE = 30_000L
        const val PEOPLE = 6 // each phone sends to every other one, so more would drown a mobile connection
        const val VIDEO_PEOPLE = 4
        fun intent(c: android.content.Context, act: String = "") = Intent(c, CallActivity::class.java).setAction(act).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
