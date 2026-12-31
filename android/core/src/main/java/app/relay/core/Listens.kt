package app.relay.core

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * What the phones of a listening room say to each other, see [Listens]. [what]: "open", "join", "in", "state", "leave", "no", "here", "gone", "ask", "answer".
 * An older app does not know it: it shows for "open" that a newer app is needed, and leaves out the rest. [to]: the phone it is for, 0 all.
 * [a], [b], [c]: when a question left, came and was answered, each on the clock of whoever says it.
 */
@Serializable @SerialName("listen")
data class ListenSign(
    val what: String, val room: String, val at: Long = 0, val tracks: List<ListenTrack> = emptyList(), val state: ListenState? = null, val to: Int = 0,
    val a: Long = 0, val b: Long = 0, val c: Long = 0, /** How far the sound is ahead of where it should be, in milliseconds; null: not measured. */ val off: Long? = null, val ear: Int = 0,
    /** What the sender has measured of the other clock, and at most so far beside it. */ val skew: Long = 0, val sure: Long? = null,
) : Content

/** A piece of music in the room: the file number [n] of the message [guid], which both have in the chat. [at]: when it was added. */
@Serializable data class ListenTrack(val guid: String, val n: Int = 0, val millis: Long = 0, val at: Long = 0) { val key get() = "$guid#$n" }

/** Where the music is: at [place] when the clock of [by] shows [since], and going on from there while it is [playing]. [at]: when somebody pressed, on the clock of the service. */
@Serializable
data class ListenState(val track: String = "", val playing: Boolean = false, val place: Long = 0, val since: Long = 0, val at: Long = 0, val by: String = "") {
    fun placeAt(now: Long, long: Long = 0): Long = (if (playing) place + (now - since).coerceAtLeast(0) else place).let { if (long > 0) it.coerceAtMost(long) else it }.coerceAtLeast(0)
    /** The later one counts; pressed in the same millisecond, the name decides, the same way on both phones. */
    fun beats(x: ListenState) = at > x.at || at == x.at && by > x.by
}

/**
 * The room of one chat, as this phone knows it. [by]: who opened it. [invite]: the name of the message it was opened with. [inside]: this phone is in it;
 * [partner]: the other person's phone that is, 0: none. [pressed]: when somebody did something last. [knows]: their app has answered. [over]: it is closed;
 * [old]: because their app is too old for it. [refused]: they do not want to now.
 */
@Serializable
data class ListenBook(
    val room: String = "", val by: String = "", val invite: String = "", val tracks: List<ListenTrack> = emptyList(), val state: ListenState = ListenState(),
    val inside: Boolean = false, val partner: Int = 0, val pressed: Long = 0, val knows: Boolean = false, val over: Boolean = false, val old: Boolean = false, val refused: Boolean = false,
) {
    fun open(now: Long) = room.isNotEmpty() && !over && now - pressed < Listens.IDLE
    fun track(key: String = state.track) = tracks.find { it.key == key }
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
    private fun ByteArray?.book() = this?.let { runCatching { json.decodeFromString(ListenBook.serializer(), it.decodeToString()) }.getOrNull() } ?: ListenBook()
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
    fun view(chat: String, b: ListenBook, now: Long = clock()): ListenState = settled(if (b.state.by == name) b.state else b.state.copy(since = b.state.since - link(chat).skew), b.tracks, now)

    /** Asks the other phone what its clock shows; the answer comes by itself. A fleeting signal: without a line there is none. */
    suspend fun ask(chat: String) { val b = of(chat); if (b.inside && b.partner != 0) e.whisper(listOf(chat), sign(chat, b, "ask", b.partner).copy(a = clock())) }
    /** Several times in a row: the quickest way there and back counts. */
    suspend fun measure(chat: String) { repeat(6) { ask(chat); delay(350) } }

    private fun sign(chat: String, b: ListenBook, what: String, to: Int = 0) = told[chat].let { t -> ListenSign(what, b.room, to = to, off = t?.first, ear = t?.second ?: ListenEar.QUIET, skew = link(chat).mine?.skew ?: 0, sure = link(chat).mine?.sure) }

    // ---- what a person does

    private fun Tx.pair(chat: String): Chat {
        val c = chat(chat) ?: with(e.chats) { ensure(chat) }
        check(c.kind == ChatKind.DIRECT) { "two_people" }
        check(!c.left && contact(chat)?.bond == Bond.FRIEND) { "not_connected" }
        return c
    }
    private fun Tx.post(c: Chat, s: ListenSign, guid: String = newId(), shows: Boolean = false) = with(e.chats) { say(c, s, guid, shows) }
    private fun Tx.whole(chat: String, b: ListenBook, what: String, to: Int = 0) = sign(chat, b, what, to).copy(at = b.pressed, tracks = b.tracks, state = b.state)
    /** Always later than the press before, also when a clock was set back. */
    private fun later(b: ListenBook) = maxOf(e.now(), b.state.at + 1)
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
            val tracks = merged(b.tracks, listOf(t)); val now = view(chat, b)
            // What plays goes on; the new one waits in the list. Only an idle room turns to it at once.
            val s = if (now.playing || !turn && b.inside) b.state else ListenState(t.key, at = at, by = name)
            val x = b.copy(tracks = tracks, state = s, inside = true, pressed = at); keep(chat, x)
            if (!b.inside) post(c, sign(chat, x, "join"))
            post(c, whole(chat, x, "state"))
        } else {
            val x = ListenBook(newId(), e.need().id, newId(), listOf(t), ListenState(t.key, at = at, by = name), inside = true, pressed = at)
            links.update { it - chat }; keep(chat, x)
            // An older app shows for this that a newer one is needed, and confirms it: that is how this phone knows, see [confirmed].
            post(c, whole(chat, x, "open"), x.invite, shows = true)
        }
    }

    /** Asks the other one once more: they said no, or have not answered. */
    suspend fun invite(chat: String) = e.tx {
        val c = pair(chat); val b = book(chat); if (!b.open(e.now()) || !b.inside || b.partner != 0) return@tx
        val x = b.copy(refused = false, invite = newId(), pressed = later(b)); keep(chat, x); post(c, whole(chat, x, "open"), x.invite, shows = true)
    }

    suspend fun join(chat: String) = e.tx {
        val c = pair(chat); val b = book(chat); check(b.open(e.now())) { "room_closed" }; if (b.inside) return@tx
        leaveOthers(chat); links.update { it - chat }
        val x = b.copy(inside = true, partner = 0, pressed = maxOf(e.now(), b.pressed)); keep(chat, x); post(c, sign(chat, x, "join")); after { e.emit(Event.Listen(chat, "joined")) }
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
        if (b.partner == 0) shut(chat, b) else keep(chat, b.copy(inside = false))
        if (contact(chat)?.bond == Bond.FRIEND) chat(chat)?.let { post(it, sign(chat, b, "leave")) }
        links.update { it - chat }; told.remove(chat)
    }
    /** Only its name stays, so that this phone can say of it that it is over. */
    private fun Tx.shut(chat: String, b: ListenBook, old: Boolean = false) = keep(chat, ListenBook(b.room, b.by, over = true, old = old, knows = b.knows))

    /** The app was ended while this phone was in a room: nothing plays by itself now, and the other one is told. Room for coming back stays. */
    suspend fun restart() = e.tx { if (e.me.value != null) kvStarting(KEY).map { it.k.removePrefix(KEY) }.forEach { out(it) } }
    /** Nobody has pressed anything for hours: closed here, and at the same time there. */
    suspend fun expire(chat: String): Boolean = e.tx { val b = book(chat); (b.inside && !b.open(e.now())).also { if (it) shut(chat, b) } }
    /** Closed here without a word, as when somebody is blocked. */
    suspend fun drop(chat: String) = e.tx { shut(chat, book(chat)) }

    /** [change] gets where the music is now, and gives where it shall be; null: nothing to do. */
    private suspend fun press(chat: String, change: ListenBook.(ListenState, Long) -> ListenState?) = e.tx {
        val b = book(chat); if (!b.inside || !b.open(e.now())) return@tx
        val now = clock(); val x = b.change(view(chat, b, now), now) ?: return@tx; val at = later(b)
        val y = b.copy(state = x.copy(at = at, by = name), pressed = at); keep(chat, y); post(pair(chat), whole(chat, y, "state"))
    }
    suspend fun play(chat: String) = press(chat) { s, now ->
        val long = track(s.track)?.millis ?: 0; val at = s.placeAt(now, long)
        if (s.playing) null else s.copy(playing = true, place = if (long > 0 && at >= long - 300) 0 else at, since = now + lead(chat))
    }
    suspend fun pause(chat: String) = press(chat) { s, now -> if (!s.playing) null else s.copy(playing = false, place = s.placeAt(now, track(s.track)?.millis ?: 0), since = now) }
    suspend fun seek(chat: String, to: Long) = press(chat) { s, now -> val long = track(s.track)?.millis ?: 0; s.copy(place = to.coerceIn(0, if (long > 0) long else Long.MAX_VALUE), since = if (s.playing) now + lead(chat) else now) }
    suspend fun go(chat: String, key: String) = press(chat) { s, now -> if (track(key) == null) null else s.copy(track = key, playing = true, place = 0, since = now + lead(chat)) }
    suspend fun next(chat: String) = press(chat) { s, now -> after(tracks, s.track)?.let { s.copy(track = it.key, place = 0, since = now + lead(chat)) } }
    /** The player came to the end of a track of which nobody knew how long it is. */
    suspend fun ended(chat: String, key: String) = press(chat) { s, now ->
        if (s.track != key || !s.playing || (track(key)?.millis ?: 0) > 0) null else after(tracks, key)?.let { s.copy(track = it.key, place = 0, since = now + lead(chat)) } ?: s.copy(playing = false, place = 0, since = now)
    }

    // ---- what the other phone says, or my own other phone ([mine])

    internal fun Tx.came(chat: String, mine: Boolean, device: Int, s: ListenSign) {
        val got = clock(); val c = chat(chat) ?: return; val b = book(chat)
        if (s.to != 0 && s.to != e.need().device || s.room.length !in 1..64 || c.kind != ChatKind.DIRECT || contact(chat)?.bond != Bond.FRIEND) return
        val same = b.room == s.room && !b.over
        if (mine) { // the invitation was answered on another phone, or a room was opened there: the music is there
            if (same && s.what in listOf("join", "no") || s.what == "open" && b.open(e.now())) { forgetRoom(chat); after { e.emit(Event.Listen(chat, "gone")) } }
            return
        }
        when (s.what) {
            "open" -> if (s.pressed(e.now())) {
                if (same) keep(chat, b.merge(s).copy(knows = true)) // asked once more
                else {
                    // Both opened one in the same moment: the later one counts, on both phones.
                    if (b.open(e.now()) && (b.pressed > s.at || b.pressed == s.at && b.room > s.room)) return
                    keep(chat, ListenBook(s.room, chat, knows = true).merge(s)); links.update { it - chat }
                }
                post(c, ListenSign("here", s.room)); if (!book(chat).inside) after { e.emit(Event.Listen(chat, "asked")) }
            }
            "here" -> if (same) keep(chat, b.copy(knows = true))
            "join" -> if (same && b.inside && b.open(e.now())) {
                // Told anew on this phone's clock as it is now: what an earlier run of the app said may be off by a little.
                val now = view(chat, b, got); val at = b.state.at + 1 // no press of its own: what the other one presses right after joining is later
                val x = b.copy(partner = device, knows = true, refused = false, state = now.copy(at = at, by = name, place = if (now.playing && now.since <= got) now.placeAt(got, b.track(now.track)?.millis ?: 0) else now.place, since = if (now.playing && now.since <= got) got else now.since), pressed = maxOf(b.pressed, e.now()))
                links.update { it - chat }; keep(chat, x); post(c, whole(chat, x, "in", device)); after { e.emit(Event.Listen(chat, "came")) }
            } else if (b.room == s.room && !(same && b.open(e.now()))) post(c, ListenSign("gone", s.room, to = device))
            "in" -> if (same && b.inside) keep(chat, b.merge(s).copy(partner = device, knows = true))
            "state" -> if (same) keep(chat, b.merge(s))
            "leave" -> if (same) { if (b.inside) { keep(chat, b.copy(partner = 0)); links.update { it - chat } } else shut(chat, b); val was = b.inside; after { e.emit(Event.Listen(chat, if (was) "left" else "gone")) } }
            "no" -> if (same) { keep(chat, b.copy(refused = true, knows = true)); after { e.emit(Event.Listen(chat, "no")) } }
            "gone" -> if (same && b.partner == 0) { shut(chat, b); after { e.emit(Event.Listen(chat, "closed")) } }
            "ask" -> if (same && b.inside) {
                link(chat) { it.copy(off = s.off, ear = s.ear, theirs = s.guess()) }
                after { e.whisper(listOf(chat), sign(chat, b, "answer", device).copy(a = s.a, b = got, c = clock())) }
            }
            "answer" -> if (same && b.inside && device == b.partner) {
                val long = (got - s.a) - (s.c - s.b)
                if (long in 0..10_000) link(chat) { it.with(ListenLink.Trip(got, long, ((s.b - s.a) + (s.c - got)) / 2)).copy(off = s.off, ear = s.ear, theirs = s.guess()) }
            }
        }
    }
    /** Their phone has confirmed these messages. An app that knows rooms answers "here" and confirms nothing. */
    internal fun Tx.confirmed(chat: String, ids: List<String>) {
        val b = book(chat); if (b.invite.isEmpty() || b.invite !in ids || b.knows || b.over) return
        shut(chat, b, old = true); after { e.emit(Event.Listen(chat, "old")) }
    }
    internal fun Tx.forgetRoom(chat: String) = dropKv(KEY + chat)

    private fun ListenSign.guess() = sure?.takeIf { it in 0..10_000 }?.let { ListenLink.Guess(-skew, it) }

    /** A press from the future would count for ever. */
    private fun ListenSign.pressed(now: Long) = at in 1..now + Engine.HOUR && now - at < IDLE && (state == null || state.at <= now + Engine.HOUR)
    private fun ListenBook.merge(s: ListenSign): ListenBook {
        val x = s.state; val now = e.now(); if (!s.pressed(now)) return this
        val all = merged(tracks, s.tracks.take(MANY).filter { NAME.matches(it.guid) && it.n in 0 until 100 && it.millis in 0..Engine.DAY && it.at <= now + Engine.HOUR })
        val takes = x != null && x.by.length <= 100 && x.place in 0..Engine.DAY && x.beats(state) && all.any { it.key == x.track }
        return copy(tracks = all, state = if (takes) x!! else state, pressed = maxOf(pressed, s.at))
    }

    companion object {
        const val KEY = "listen/"
        /** So long without a press, and the room closes. */
        const val IDLE = 3 * Engine.HOUR
        const val MANY = 30
        /** Between two tracks. */
        const val BREATH = 1_200L
        private val NAME = Regex("[A-Za-z0-9_-]{1,64}")
        /** The same list on both phones, whatever came first. */
        fun merged(a: List<ListenTrack>, b: List<ListenTrack>) = (a + b).groupBy { it.key }.values.map { same -> same.minWith(compareBy({ it.at }, { it.millis })) }.sortedWith(compareBy({ it.at }, { it.key })).take(MANY)
        internal fun after(all: List<ListenTrack>, key: String) = all.getOrNull(all.indexOfFirst { it.key == key } + 1)?.takeIf { all.any { it.key == key } }
        /** Where the music has gone by [now] without anybody pressing: from track to track, and at the end of the last one it rests. */
        fun settled(s: ListenState, all: List<ListenTrack>, now: Long): ListenState {
            var x = s
            while (x.playing) {
                val long = all.find { it.key == x.track }?.millis?.takeIf { it > 0 } ?: return x
                val end = x.since + (long - x.place).coerceAtLeast(0); if (now < end) return x
                val next = after(all, x.track) ?: return x.copy(playing = false, place = long)
                x = x.copy(track = next.key, place = 0, since = end + BREATH)
            }
            return x
        }
    }
}

/** Whether a room can play it: music, a sound file or a voice message, and not one to be heard once. */
val FileRow.sounds get() = (kind == FileKind.AUDIO || kind == FileKind.VOICE) && !once
