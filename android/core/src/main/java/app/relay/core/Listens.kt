package app.relay.core

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/**
 * What the phones of a listening room say to each other, see [Listens]. [what]: "open", "join", "in", "state", "leave", "no", "here", "gone", "ask", "answer", "queue", "cry".
 * An older app does not know it: it shows for "open" that a newer app is needed, and leaves out the rest. [to]: the phone it is for, 0 all.
 * [tracks]: only the song it is about, for an app that knows no queue (1.9.0 to 1.9.2). [v]: 2 and more knows it: [q] is what changed in it, or all of it, and [mark] tells
 * whether both have the same, see [ListenQueue.mark]. [cry]: a sign or some words.
 * [a], [b], [c]: when a question left, came and was answered, each on the clock of whoever says it.
 */
@Serializable @SerialName("listen")
data class ListenSign(
    val what: String, val room: String, val at: Long = 0, val tracks: List<ListenTrack> = emptyList(), val state: ListenState? = null, val to: Int = 0,
    val a: Long = 0, val b: Long = 0, val c: Long = 0, /** How far the sound is ahead of where it should be, in milliseconds; null: not measured. */ val off: Long? = null, val ear: Int = 0,
    /** What the sender has measured of the other clock, and at most so far beside it. */ val skew: Long = 0, val sure: Long? = null,
    val v: Int = 0, val q: List<ListenEntry> = emptyList(), val mark: String = "", val cry: ListenCry? = null,
) : Content

/** A piece of music in the room: the file number [n] of the message [guid], which both have in the chat. [at]: when it was added. */
@Serializable data class ListenTrack(val guid: String, val n: Int = 0, val millis: Long = 0, val at: Long = 0) { val key get() = "$guid#$n" }

/** Where the music is: at [place] when the clock of [by] shows [since], and going on from there while it is [playing]. [at]: when somebody pressed, on the clock of the service. */
@Serializable
data class ListenState(val track: String = "", val playing: Boolean = false, val place: Long = 0, val since: Long = 0, val at: Long = 0, val by: String = "",
    /** Said once more without a press, because the queue changed after the music had gone on by itself. */ val step: Int = 0, /** One of [ListenLoop]. */ val loop: Int = ListenLoop.NONE) {
    fun placeAt(now: Long, long: Long = 0): Long = (if (playing) place + (now - since).coerceAtLeast(0) else place).let { if (long > 0) it.coerceAtMost(long) else it }.coerceAtLeast(0)
    /** The later one counts; pressed in the same millisecond, the name decides, the same way on both phones. */
    fun beats(x: ListenState) = if (at != x.at) at > x.at else if (step != x.step) step > x.step else by > x.by
}

/**
 * The room of one chat, as this phone knows it. [by]: who opened it. [invite]: the name of the message it was opened with. [inside]: this phone is in it;
 * [partner]: the other person's phone that is, 0: none. [pressed]: when somebody did something last. [knows]: their app has answered. [over]: it is closed;
 * [old]: because their app is too old for it. [refused]: they do not want to now. [queue]: all songs that were in it, see [ListenEntry]; [tracks]: those that are.
 * [wise]: their app knows the queue. [been]: this phone was in it. [past]: the queue of the room before.
 */
@Serializable
data class ListenBook(
    val room: String = "", val by: String = "", val invite: String = "", @SerialName("tracks") val was: List<ListenTrack> = emptyList(), val state: ListenState = ListenState(),
    val inside: Boolean = false, val partner: Int = 0, val pressed: Long = 0, val knows: Boolean = false, val over: Boolean = false, val old: Boolean = false, val refused: Boolean = false,
    val queue: List<ListenEntry> = emptyList(), val wise: Boolean = false, val been: Boolean = false, val past: ListenPast? = null,
) {
    @Transient val tracks: List<ListenTrack> = ListenQueue.live(queue).map { it.track }
    /** While music plays nobody has to press anything for long; see also [Listens.rested]. */
    fun open(now: Long) = room.isNotEmpty() && !over && now - pressed < (if (state.playing) Listens.LONG else Listens.IDLE)
    fun track(key: String = state.track) = queue.find { it.key == key }?.track
    /** What is heard after [s]. */
    fun next(s: ListenState = state) = ListenQueue.after(queue, s.track, s.loop == ListenLoop.ALL)
    val full get() = tracks.size >= ListenQueue.MANY || queue.size >= (if (partner != 0 && !wise) Listens.OLD_MANY else ListenQueue.ALL)
}

/**
 * What is known of the other phone's clock and sound. Both phones measure, and both use the measurement with the smaller doubt, [mine] or [theirs]: then they
 * err in the same way, and the doubt that is shown holds on both.
 */
data class ListenLink(val mine: Guess? = null, val theirs: Guess? = null, val off: Long? = null, val ear: Int = ListenEar.QUIET, /** When their last answer came, on the clock of the room. */ val heard: Long = 0, val trips: List<Trip> = emptyList()) {
    /** [skew]: their clock less this one's; [sure]: at most so far beside it. */
    data class Guess(val skew: Long, val sure: Long)
    class Trip(val at: Long, val long: Long, val skew: Long)
    private val best get() = listOfNotNull(mine, theirs).minByOrNull { it.sure }
    val skew get() = best?.skew ?: 0
    /** Null: not measured yet. */
    val sure get() = best?.sure
    fun with(t: Trip): ListenLink {
        val all = (trips + t).filter { t.at - it.at < FRESH }.takeLast(12); val quick = all.minBy { it.long } // the quickest way there and back leaves the least to guess
        return copy(mine = Guess(quick.skew, (quick.long + 1) / 2), heard = t.at, trips = all)
    }
    private companion object { const val FRESH = 5 * 60_000L }
}

/** How it stands with the sound on a phone. */
object ListenEar { const val QUIET = 0; const val PLAYS = 1; const val COMING = 2; const val BROKEN = 3; const val GONE = 4; /** It runs without a sound, as in a call over the loudspeaker. */ const val MUTE = 5 }

/**
 * Two people hear the same music at the same moment. The music is an ordinary file of the chat; what is said about it are ordinary encrypted messages.
 * Nothing plays on a phone whose person has not opened or joined the room. Either may press; the later press counts on both phones.
 */
class Listens internal constructor(private val e: Engine) {
    private fun ByteArray?.book() = this?.let { runCatching { json.decodeFromString(ListenBook.serializer(), it.decodeToString()) }.getOrNull() }?.let { b -> if (b.was.isEmpty()) b else b.copy(was = emptyList(), queue = ListenQueue.merged(b.queue, b.was.mapIndexed { i, t -> ListenEntry(t.guid, t.n, t.millis, "", t.at, pos = i.toLong()) })) } ?: ListenBook()
    private fun Tx.book(chat: String) = kv(KEY + chat).book()
    private fun Tx.keep(chat: String, b: ListenBook) = put(Kv(KEY + chat, json.encodeToString(ListenBook.serializer(), b).encodeToByteArray()))
    fun flow(chat: String): Flow<ListenBook> = e.dao.kvFlow(KEY + chat).map { it.book() }.distinctUntilChanged()
    fun allFlow(): Flow<Map<String, ListenBook>> = e.dao.kvStartingFlow(KEY).map { all -> all.associate { it.k.removePrefix(KEY) to it.v.book() } }.distinctUntilChanged()
    suspend fun of(chat: String): ListenBook = e.tx { book(chat) }

    // ---- the clock of the room

    /** The service's clock as it was when the first room was looked at, running on evenly: [Engine.now] may jump when it is set right, and the music must not. */
    fun clock(): Long = base + e.even()
    private val base by lazy { e.now() - e.even() }
    /** What was measured between the phones, by chat. Never stored: after a restart it is measured anew. */
    val links = MutableStateFlow<Map<String, ListenLink>>(emptyMap())
    fun link(chat: String) = links.value[chat] ?: ListenLink()
    private fun link(chat: String, change: (ListenLink) -> ListenLink) = links.update { it + (chat to change(it[chat] ?: ListenLink())) }
    /** How it stands with the sound here, as the other one is told. */
    private val told = ConcurrentHashMap<String, Pair<Long?, Int>>()
    fun tell(chat: String, off: Long?, ear: Int) { told[chat] = off to ear }

    /** Between a press and its sound, so that both phones can begin at the same moment. */
    private fun lead(chat: String) = link(chat).let { l -> listOfNotNull(l.mine, l.theirs).maxOfOrNull { it.sure } }?.let { (it * 2 + 300).coerceIn(400, 1_500) } ?: 800L

    private val name get() = e.need().let { "${it.id}/${it.device}" }

    /** Where the music is now, on this phone's clock. One track follows the other by itself, at the same moment on both phones. */
    fun view(chat: String, b: ListenBook, now: Long = clock()): ListenState = ListenQueue.settled(pressed(chat, b), b.queue, now)
    /** The last press, on this phone's clock. */
    private fun pressed(chat: String, b: ListenBook) = if (b.state.by == name) b.state else b.state.copy(since = b.state.since - link(chat).skew)
    /** It is open, but nothing has been heard or pressed for hours. */
    fun rested(chat: String, b: ListenBook, now: Long = e.now()): Boolean = view(chat, b).let { v -> !v.playing && now - maxOf(b.pressed, if (b.state.playing) v.since else 0) >= IDLE }

    /** Asks the other phone what its clock shows; the answer comes by itself. A fleeting signal: without a line there is none. */
    suspend fun ask(chat: String) { val b = of(chat); if (b.inside && b.partner != 0) e.whisper(listOf(chat), sign(chat, b, "ask", b.partner).copy(a = clock())) }
    /** Several times in a row: the quickest way there and back counts. */
    suspend fun measure(chat: String) { repeat(6) { ask(chat); delay(350) } }

    private fun sign(chat: String, b: ListenBook, what: String, to: Int = 0) = told[chat].let { t -> ListenSign(what, b.room, to = to, off = t?.first, ear = t?.second ?: ListenEar.QUIET, skew = link(chat).mine?.skew ?: 0, sure = link(chat).mine?.sure, v = V, mark = ListenQueue.mark(b.queue, b.state)) }

    // ---- what a person does

    private fun Tx.pair(chat: String): Chat {
        val c = chat(chat) ?: with(e.chats) { ensure(chat) }
        check(c.kind == ChatKind.DIRECT) { "two_people" }
        check(!c.left && contact(chat)?.bond == Bond.FRIEND) { "not_connected" }
        return c
    }
    private fun Tx.post(c: Chat, s: ListenSign, guid: String = newId(), shows: Boolean = false) = with(e.chats) { say(c, s, guid, shows) }
    /** [q]: what changed in the queue. An older app gets the one song that is heard, as the last of its list. */
    private fun Tx.whole(chat: String, b: ListenBook, what: String, to: Int = 0, q: List<ListenEntry> = b.queue) = sign(chat, b, what, to).copy(at = b.pressed, tracks = listOfNotNull(b.track()?.copy(at = b.state.at)), state = b.state, q = q)
    /** Always later than the press before, also when a clock was set back. */
    private fun later(b: ListenBook) = maxOf(e.now(), b.state.at + 1)
    private fun stamp(b: ListenBook) = maxOf(e.now(), (b.queue.maxOfOrNull { maxOf(it.at, it.moved) } ?: 0) + 1)
    private fun Tx.track(chat: String, guid: String, n: Int): ListenTrack {
        val f = message(guid)?.takeIf { it.chat == chat && !it.deleted }?.let { files(guid).getOrNull(n) }
        check(f != null && f.sounds) { "no_sound" }
        return ListenTrack(guid, n, f.millis, e.now())
    }
    /** One phone is in one room at a time: two would be heard at once. */
    private fun Tx.leaveOthers(chat: String) = kvStarting(KEY).map { it.k.removePrefix(KEY) }.filter { it != chat }.forEach { out(it) }

    /** Opens a room with this file of the chat, or takes it into the room there is, and goes to it. It does not begin by itself. [turn]: an idle room turns to it; otherwise it only joins the list, and the place is kept. */
    suspend fun start(chat: String, guid: String, n: Int = 0, turn: Boolean = true) = e.tx {
        val c = pair(chat); val b = book(chat); val t = track(chat, guid, n); val at = later(b)
        leaveOthers(chat)
        if (b.open(e.now())) {
            val now = view(chat, b); val add = adding(b, t)
            // What plays goes on; the new one waits in the queue. Only an idle room turns to it at once.
            val y = b.copy(queue = ListenQueue.merged(b.queue, add), inside = true, been = true, pressed = maxOf(e.now(), b.pressed))
            val x = if (now.playing || !turn && b.inside) anchored(chat, b, y) else y.copy(state = ListenState(t.key, at = at, by = name, loop = b.state.loop), pressed = at)
            keep(chat, x)
            if (!b.inside) post(c, sign(chat, x, "join"))
            post(c, whole(chat, x, "state", q = add))
        } else fresh(chat, c, b, listOf(ListenEntry(t.guid, t.n, t.millis, name, stamp(b))), ListenState(t.key, at = at, by = name))
    }
    private fun adding(b: ListenBook, t: ListenTrack): List<ListenEntry> {
        val was = b.queue.find { it.key == t.key }; if (was?.on == true) return emptyList()
        check(!b.full || was != null && b.tracks.size < ListenQueue.MANY) { if (b.partner != 0 && !b.wise && b.tracks.size < ListenQueue.MANY) "queue_old" else "queue_full" }
        val at = stamp(b); return listOf(ListenEntry(t.guid, t.n, t.millis, name, at, true, ListenQueue.place(b.queue) ?: 0, at, name))
    }
    private fun Tx.fresh(chat: String, c: Chat, b: ListenBook, all: List<ListenEntry>, s: ListenState) {
        val x = ListenBook(newId(), e.need().id, newId(), state = s, inside = true, been = true, pressed = s.at, queue = all, past = b.past)
        links.update { it - chat }; keep(chat, x)
        // An older app shows for this that a newer one is needed, and confirms it: that is how this phone knows, see [confirmed].
        post(c, whole(chat, x, "open"), x.invite, shows = true)
    }
    /** Opens a new room with the queue of last time, at the place where it was left. Songs that are gone from the chat are left out. */
    suspend fun again(chat: String) = e.tx {
        val c = pair(chat); val b = book(chat); val p = b.past; check(p != null && !b.open(e.now())) { "no_sound" }
        leaveOthers(chat); val at = later(b); val now = stamp(b)
        val all = ListenQueue.live(p.all).filter { x -> message(x.guid)?.let { it.chat == chat && !it.deleted && it.away == 0L } == true && files(x.guid).getOrNull(x.n)?.sounds == true }.take(ListenQueue.MANY)
        check(all.isNotEmpty()) { "no_sound" }
        val new = ListenQueue.ordered(all, all.map { it.key }, now, name).associateBy { it.key }.let { m -> all.map { (m[it.key] ?: it.copy(moved = now, mover = name)).copy(at = now) } }
        val here = new.find { it.key == p.track }; val over = here == null || here.millis > 0 && p.place >= here.millis - 300
        val s = ListenState((if (over) here?.let { ListenQueue.after(new, it.key) } ?: new.first() else here!!).key, place = if (over) 0 else p.place, at = at, by = name, loop = p.loop)
        fresh(chat, c, b, new, s)
    }

    /** Asks the other one once more: they said no, or have not answered. */
    suspend fun invite(chat: String) = e.tx {
        val c = pair(chat); val b = book(chat); if (!b.open(e.now()) || !b.inside || b.partner != 0) return@tx
        val x = b.copy(refused = false, invite = newId(), pressed = later(b)); keep(chat, x); post(c, whole(chat, x, "open"), x.invite, shows = true)
    }

    suspend fun join(chat: String) = e.tx {
        val c = pair(chat); val b = book(chat); check(b.open(e.now())) { "room_closed" }; if (b.inside) return@tx
        leaveOthers(chat); links.update { it - chat }
        val x = b.copy(inside = true, been = true, partner = 0, pressed = maxOf(e.now(), b.pressed)); keep(chat, x); post(c, sign(chat, x, "join")); after { e.emit(Event.Listen(chat, "joined")) }
    }
    /** "Not now": the invitation goes, and whoever sent it is told. */
    suspend fun refuse(chat: String) = e.tx {
        val b = book(chat); if (!b.open(e.now()) || b.inside) return@tx
        post(pair(chat), sign(chat, b, "no")); shut(chat, b); after { e.emit(Event.Listen(chat, "gone")) }
    }
    suspend fun leave(chat: String) = e.tx { out(chat) }
    private fun Tx.out(chat: String) {
        val b = book(chat); if (!b.inside) return
        // Whoever is left goes on listening, and one can come back. When nobody is left the room is closed.
        if (b.partner == 0) shut(chat, b) else keep(chat, b.copy(inside = false, been = true))
        if (contact(chat)?.bond == Bond.FRIEND) chat(chat)?.let { post(it, sign(chat, b, "leave")) }
        links.update { it - chat }; told.remove(chat)
    }
    /** Its name stays, so that this phone can say of it that it is over; and the queue of whoever was in it, to go on with another time. */
    private fun Tx.shut(chat: String, b: ListenBook, old: Boolean = false, bare: Boolean = false) {
        val live = if (b.been || b.inside) ListenQueue.live(b.queue) else emptyList()
        val past = if (bare) null else if (live.isEmpty()) b.past else view(chat, b).let { v -> ListenPast(live, v.track, v.placeAt(clock(), b.track(v.track)?.millis ?: 0), v.loop, e.now()) }
        keep(chat, ListenBook(b.room, b.by, over = true, old = old, knows = b.knows, past = past))
    }

    /** The app was ended while this phone was in a room: nothing plays by itself now, and the other one is told. Room for coming back stays. */
    suspend fun restart() = e.tx { if (e.me.value != null) kvStarting(KEY).map { it.k.removePrefix(KEY) }.forEach { out(it) } }
    /** Nobody has pressed anything for hours: closed here, and at the same time there. */
    suspend fun expire(chat: String): Boolean = e.tx { val b = book(chat); (b.inside && (!b.open(e.now()) || rested(chat, b))).also { if (it) shut(chat, b) } }
    /** Closed here without a word, as when somebody is blocked. */
    suspend fun drop(chat: String) = e.tx { shut(chat, book(chat), bare = true) }

    /** [change] gets where the music is now, and gives where it shall be; null: nothing to do. */
    private suspend fun press(chat: String, change: ListenBook.(ListenState, Long) -> ListenState?) = e.tx {
        val b = book(chat); if (!b.inside || !b.open(e.now())) return@tx
        val now = clock(); val x = b.change(view(chat, b, now), now) ?: return@tx; val at = later(b)
        val y = b.copy(state = x.copy(at = at, by = name, step = 0), pressed = at); keep(chat, y); post(pair(chat), whole(chat, y, "state", q = emptyList()))
    }
    suspend fun play(chat: String) = press(chat) { s, now ->
        val long = track(s.track)?.millis ?: 0; val at = s.placeAt(now, long)
        val on = queue.any { it.key == s.track && it.on }
        // At the end of a song, or after one that was taken out, the next one begins; after the last one the queue begins anew.
        if (s.playing) null else if (on && (long <= 0 || at < long - 300)) s.copy(playing = true, place = at, since = now + lead(chat)) else ListenQueue.after(queue, s.track, true)?.let { s.copy(track = it.key, playing = true, place = 0, since = now + lead(chat)) }
    }
    suspend fun pause(chat: String) = press(chat) { s, now -> if (!s.playing) null else s.copy(playing = false, place = s.placeAt(now, track(s.track)?.millis ?: 0), since = now) }
    suspend fun seek(chat: String, to: Long) = press(chat) { s, now -> val long = track(s.track)?.millis ?: 0; s.copy(place = to.coerceIn(0, if (long > 0) long else Long.MAX_VALUE), since = if (s.playing) now + lead(chat) else now) }
    suspend fun go(chat: String, key: String) = press(chat) { s, now -> if (tracks.none { it.key == key }) null else s.copy(track = key, playing = true, place = 0, since = now + lead(chat)) }
    suspend fun next(chat: String) = press(chat) { s, now -> next(s)?.let { s.copy(track = it.key, place = 0, since = now + lead(chat)) } }
    /** To the beginning; from there to the song before. */
    suspend fun back(chat: String) = press(chat) { s, now -> val x = if (s.placeAt(now) > 3_000) null else ListenQueue.before(queue, s.track); s.copy(track = x?.key ?: s.track, place = 0, since = if (s.playing) now + lead(chat) else now) }
    suspend fun loop(chat: String, how: Int) = press(chat) { s, _ -> if (how !in ListenLoop.NONE..ListenLoop.ONE || how == s.loop) null else s.copy(loop = how) }
    /** The player came to the end of a song of which nobody knew how long it is. */
    suspend fun ended(chat: String, key: String) = press(chat) { s, now ->
        if (s.track != key || !s.playing || (track(key)?.millis ?: 0) > 0) null else (if (s.loop == ListenLoop.ONE) key else next(s)?.key)?.let { s.copy(track = it, place = 0, since = now + lead(chat)) } ?: s.copy(playing = false, place = 0, since = now)
    }

    // ---- the queue

    /** [change] gives the songs that change, and where the music shall be then if that changes, too. */
    private suspend fun edit(chat: String, change: ListenBook.(ListenState, Long, Long) -> Pair<List<ListenEntry>, ListenState?>?) = e.tx {
        val b = book(chat); if (!b.inside || !b.open(e.now())) return@tx
        val now = clock(); val (q, s) = b.change(view(chat, b, now), now, stamp(b)) ?: return@tx; if (q.isEmpty()) return@tx
        val at = later(b); val y = b.copy(queue = ListenQueue.merged(b.queue, q), pressed = maxOf(e.now(), b.pressed))
        val x = if (s != null) y.copy(state = s.copy(at = at, by = name, step = 0), pressed = at) else anchored(chat, b, y)
        keep(chat, x); post(pair(chat), whole(chat, x, "state", q = q))
    }
    /** The music went on by itself since the last press: where it is now is said together with the new queue, or the new order would be read into what was heard already. It is no press: one that is made at the same moment counts. */
    private fun anchored(chat: String, b: ListenBook, y: ListenBook): ListenBook {
        val was = pressed(chat, b); val v = ListenQueue.settled(was, b.queue, clock()); if (v == was) return y
        return y.copy(state = if (b.partner != 0 && !b.wise) v.copy(at = later(b), by = name, step = 0) else v.copy(by = name, step = b.state.step + 1))
    }
    suspend fun move(chat: String, key: String, to: Int) = edit(chat) { _, _, at -> ListenQueue.moved(queue, key, to, at, name) to null }
    /** Behind the song that is heard. */
    suspend fun soon(chat: String, key: String) = edit(chat) { s, _, at ->
        val live = tracks.map { it.key }; val here = live.indexOf(s.track); if (key == s.track || key !in live) null else ListenQueue.moved(queue, key, if (here < 0) 0 else if (live.indexOf(key) < here) here else here + 1, at, name) to null
    }
    /** Taken out while it is heard, the next one begins. */
    suspend fun take(chat: String, key: String) = edit(chat) { s, now, at ->
        val x = queue.find { it.key == key && it.on } ?: return@edit null
        val next = if (s.track != key) null else ListenQueue.after(queue, key, true)?.takeIf { it.key != key }
        listOf(x.copy(on = false, at = at, by = name)) to if (s.track != key) null else if (next == null) s.copy(playing = false, place = 0, since = now) else s.copy(track = next.key, place = 0, since = if (s.playing) now + lead(chat) else now)
    }
    /** Mixes what comes after the song that is heard. The queue shows the new order, the same on both phones. */
    suspend fun mix(chat: String, chance: kotlin.random.Random = kotlin.random.Random.Default) = edit(chat) { s, _, at ->
        val live = tracks.map { it.key }; val here = live.indexOf(s.track) + 1; val rest = live.drop(here); if (rest.size < 2) return@edit null
        var new = rest.shuffled(chance); if (new == rest) new = rest.drop(1) + rest.first()
        ListenQueue.ordered(queue, live.take(here) + new, at, name) to null
    }
    /** An older app goes on by the one song it knows. When this phone goes to the next one, it says so to it, as if somebody had pressed. */
    suspend fun onward(chat: String, b: ListenBook) {
        if (!b.inside || b.partner == 0 || b.wise || pressed(chat, b).let { ListenQueue.settled(it, b.queue, clock()) == it }) return
        press(chat) { s, _ -> s }
    }

    // ---- signs and words over the picture

    val flights = MutableSharedFlow<ListenFlight>(extraBufferCapacity = 32, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val dams = ConcurrentHashMap<String, Dam>()
    private val flown = java.util.concurrent.atomic.AtomicLong()
    /** Nobody can flood the other one: this phone sends no more than that, and lets no more in. */
    private fun lets(chat: String, mine: Boolean, words: Boolean) = dams.getOrPut("$chat/$mine/$words") { if (words) Dam(3, 10_000) else Dam(8, 5_000) }.lets(e.even())
    /** False: too many at once, or nothing in it. It goes as a fleeting signal: whoever has no line now does not get it later, when its moment is over. */
    suspend fun cry(chat: String, kind: Int, text: String = ""): Boolean {
        val b = of(chat); if (!b.inside || !b.open(e.now())) return false
        val s = view(chat, b); val c = ListenCry(kind, text, s.track, s.placeAt(clock(), b.track(s.track)?.millis ?: 0)).safe() ?: return false
        if (!lets(chat, true, c.kind == 0)) return false
        flights.tryEmit(ListenFlight(flown.incrementAndGet(), chat, true, c)); if (b.partner != 0 && b.wise) e.whisper(listOf(chat), sign(chat, b, "cry", b.partner).copy(cry = c))
        return true
    }

    // ---- what the other phone says, or my own other phone ([mine])

    internal fun Tx.came(chat: String, mine: Boolean, device: Int, s: ListenSign) {
        val got = clock(); val c = chat(chat) ?: return; var b = book(chat)
        if (s.to != 0 && s.to != e.need().device || s.room.length !in 1..64 || c.kind != ChatKind.DIRECT || contact(chat)?.bond != Bond.FRIEND) return
        val same = b.room == s.room && !b.over
        if (mine) { // the invitation was answered on another phone, or a room was opened there: the music is there
            if (same && s.what in listOf("join", "no") || s.what == "open" && b.open(e.now())) { forgetRoom(chat); after { e.emit(Event.Listen(chat, "gone")) } }
            return
        }
        // "here" may come from another phone of theirs than the one that is in the room, and that one may be older.
        if (same && s.v >= V && !b.wise && (b.partner == 0 || device == b.partner && s.what != "here")) keep(chat, book(chat).copy(wise = true).also { b = it })
        when (s.what) {
            "open" -> if (s.pressed(e.now(), IDLE)) {
                if (same) keep(chat, b.merge(chat, s).copy(knows = true)) // asked once more
                else {
                    // Both opened one in the same moment: the later one counts, on both phones.
                    if (b.open(e.now()) && (b.pressed > s.at || b.pressed == s.at && b.room > s.room)) return
                    keep(chat, ListenBook(s.room, chat, knows = true, wise = s.v >= V, past = b.past).merge(chat, s)); links.update { it - chat }
                }
                post(c, ListenSign("here", s.room, v = V)); if (!book(chat).inside) after { e.emit(Event.Listen(chat, "asked")) }
            }
            "here" -> if (same) keep(chat, b.copy(knows = true))
            "join" -> if (same && b.inside && b.open(e.now())) {
                // Told anew on this phone's clock as it is now: what an earlier run of the app said may be off by a little.
                val now = view(chat, b, got); val at = b.state.at + 1 // no press of its own: what the other one presses right after joining is later
                val x = b.copy(partner = device, knows = true, wise = s.v >= V, refused = false, state = now.copy(at = at, by = name, step = 0, place = if (now.playing && now.since <= got) now.placeAt(got, b.track(now.track)?.millis ?: 0) else now.place, since = if (now.playing && now.since <= got) got else now.since), pressed = maxOf(b.pressed, e.now()))
                links.update { it - chat }; keep(chat, x); post(c, whole(chat, x, "in", device)); after { e.emit(Event.Listen(chat, "came")) }
            } else if (b.room == s.room && !(same && b.open(e.now()))) post(c, ListenSign("gone", s.room, to = device))
            "in" -> if (same && b.inside) { keep(chat, b.merge(chat, s).copy(partner = device, knows = true, wise = s.v >= V)); mend(chat, c, s) }
            "state", "queue" -> if (same) { keep(chat, b.merge(chat, s)); mend(chat, c, s) }
            "cry" -> if (same && b.inside && device == b.partner) s.cry?.safe()?.let { x ->
                val v = view(chat, b, got); if (v.track == x.track && kotlin.math.abs(v.placeAt(got) - x.place) < LATE && lets(chat, false, x.kind == 0)) after { flights.tryEmit(ListenFlight(flown.incrementAndGet(), chat, false, x)) }
            }
            "leave" -> if (same) { if (b.inside) { keep(chat, b.copy(partner = 0)); links.update { it - chat } } else shut(chat, b); val was = b.inside; after { e.emit(Event.Listen(chat, if (was) "left" else "gone")) } }
            "no" -> if (same) { keep(chat, b.copy(refused = true, knows = true)); after { e.emit(Event.Listen(chat, "no")) } }
            "gone" -> if (same && b.partner == 0) { shut(chat, b); after { e.emit(Event.Listen(chat, "closed")) } }
            "ask" -> if (same && b.inside) {
                link(chat) { it.copy(off = s.off, ear = s.ear, theirs = s.guess()) }
                after { e.whisper(listOf(chat), sign(chat, b, "answer", device).copy(a = s.a, b = got, c = clock())) }
                mend(chat, c, s)
            }
            "answer" -> if (same && b.inside && device == b.partner) {
                val long = (got - s.a) - (s.c - s.b)
                if (long in 0..10_000) link(chat) { it.with(ListenLink.Trip(got, long, ((s.b - s.a) + (s.c - got)) / 2)).copy(off = s.off, ear = s.ear, theirs = s.guess()) }
                mend(chat, c, s)
            }
        }
    }
    private val mends = ConcurrentHashMap<String, Dam>()
    /** Their queue or their last press is another one than here, because a message was lost or is still on its way: they get all of it. If they have more, they answer in the same way, and then both have the same. */
    private fun Tx.mend(chat: String, c: Chat, s: ListenSign) {
        val b = book(chat); if (s.v < V || s.mark.isEmpty() || !b.inside || b.partner == 0 || s.mark == ListenQueue.mark(b.queue, b.state)) return
        if (mends.getOrPut(chat) { Dam(3, 20_000) }.lets(e.even())) post(c, whole(chat, b, "queue"))
    }
    /** Their phone has confirmed these messages. An app that knows rooms answers "here" and confirms nothing. */
    internal fun Tx.confirmed(chat: String, ids: List<String>) {
        val b = book(chat); if (b.invite.isEmpty() || b.invite !in ids || b.knows || b.over) return
        shut(chat, b, old = true); after { e.emit(Event.Listen(chat, "old")) }
    }
    internal fun Tx.forgetRoom(chat: String) = dropKv(KEY + chat)

    private fun ListenSign.guess() = sure?.takeIf { it in 0..10_000 }?.let { ListenLink.Guess(-skew, it) }

    /** A press from the future would count for ever. */
    private fun ListenSign.pressed(now: Long, long: Long) = at in 1..now + Engine.HOUR && now - at < long && (state == null || state.at <= now + Engine.HOUR)
    private fun ListenBook.merge(chat: String, s: ListenSign): ListenBook {
        val x = s.state; val now = e.now(); val most = now + Engine.HOUR; if (!s.pressed(now, LONG)) return this
        val people = setOf(chat, e.need().id)
        fun name(x: String) = x.length <= 100 && x.substringBefore('/') in people
        val new = if (s.v >= V) s.q.take(ListenQueue.ALL).filter { NAME.matches(it.guid) && it.n in 0 until 100 && it.millis in 0..Engine.DAY && it.at in 1..most && it.moved in 0..most && it.pos > -ListenQueue.FAR && it.pos < ListenQueue.FAR && (it.by.isEmpty() || name(it.by)) && (it.mover.isEmpty() || name(it.mover)) }
            // An older app: what it plays or adds goes to the end. What was taken out here stays out, unless it was added there later.
            else s.tracks.take(OLD_MANY).filter { NAME.matches(it.guid) && it.n in 0 until 100 && it.millis in 0..Engine.DAY && it.at in 1..most }.sortedBy { it.at }.fold(emptyList<ListenEntry>()) { all, t -> val had = queue.find { it.key == t.key }; if (had != null && (had.on || had.at >= t.at)) all else all + ListenEntry(t.guid, t.n, t.millis, chat, t.at, true, ListenQueue.place(queue + all) ?: 0, t.at, chat) }
        val all = ListenQueue.merged(queue, new)
        val takes = x != null && x.by.length <= 100 && x.place in 0..Engine.DAY && x.loop in ListenLoop.NONE..ListenLoop.ONE && x.step in 0..100_000 && x.beats(state) && all.any { it.key == x.track }
        return copy(queue = all, state = if (takes) (if (s.v >= V) x!! else x!!.copy(loop = state.loop)) else state, pressed = maxOf(pressed, s.at))
    }

    companion object {
        const val KEY = "listen/"
        /** So long without a press, and the room closes. */
        const val IDLE = 3 * Engine.HOUR
        /** The same while music plays by itself. */
        const val LONG = 12 * Engine.HOUR
        /** From this version of the signs on an app knows the queue. */
        const val V = 2
        /** An older app keeps so many songs of one room. */
        const val OLD_MANY = 30
        /** Between two songs. */
        const val BREATH = 1_200L
        /** A sign that comes later than this has missed its moment. */
        private const val LATE = 8_000L
        private val NAME = Regex("[A-Za-z0-9_-]{1,64}")
    }
}

/** Whether a room can play it: music, a sound file or a voice message, and not one to be heard once. */
val FileRow.sounds get() = (kind == FileKind.AUDIO || kind == FileKind.VOICE) && !once
