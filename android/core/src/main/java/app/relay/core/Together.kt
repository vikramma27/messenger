package app.relay.core

import kotlinx.coroutines.flow.map
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * What the people of a chat keep together: lists, to-dos, bucket lists, notes and reminders. Every phone of the chat holds the same
 * things; each change carries its time and the newest wins, so phones agree without a server, also after being offline.
 */
class Together internal constructor(private val e: Engine) {

    // ---- lists, to-dos, bucket lists and notes

    suspend fun create(chat: String, kind: Int, title: String, body: String = ""): String = e.tx {
        require(title.isNotBlank()) { "empty" }
        require(kind in Shared.KINDS) { "kind" }
        val c = open(chat, new = true)
        val id = newId()
        val guid = newId()
        val t = e.now()
        val name = title.trim().take(TITLE)
        val text = body.take(NOTE)
        put(ListRow(id, chat, name, t, kind = kind, body = text, bodyAt = if (text.isEmpty()) 0 else t, bodyWho = e.need().id, versions = if (text.isEmpty()) "" else "$t"))
        with(e.chats) {
            add(Message(guid = guid, chat = c.id, sender = e.need().id, mine = true, at = t, kind = MessageKind.LIST, body = name, extra = id, timer = 0))
            refresh(c.id)
            say(c, ListState(id, name, t, kind = kind), guid, shows = true)
            if (text.isNotEmpty()) say(c, NoteState(id, text, t, 0))
        }
        id
    }

    /**
     * New words for a note. With [settle] what was kept aside from a version written at the same time goes: it was taken in or
     * left out. Written over the version on this phone. [grew]: the words that were in front of the person when they began to
     * type. Lines that somebody else has put in since then are kept beside the note instead of being written over.
     */
    suspend fun write(id: String, text: String, settle: Boolean = false, grew: String? = null) = e.tx {
        val l = list(id) ?: error("gone")
        check(!l.gone) { "gone" }
        val body = text.take(NOTE)
        if (body == l.body && l.bodyAt > 0 && !settle) return@tx
        val c = open(l.chat)
        val t = maxOf(e.now(), l.bodyAt + 1)
        val new = if (grew == null || settle || l.body == grew) emptyList() else {
            val had = (grew.lines() + body.lines()).mapTo(HashSet()) { it.trim() }
            l.body.lines().filter { it.isNotBlank() && it.trim() !in had }
        }
        val aside = if (settle) "" else (l.other.lines().filter { it.isNotBlank() } + new).distinct().joinToString("\n").take(NOTE)
        val n = l.copy(body = body, bodyAt = t, bodyWho = e.need().id, versions = withVersion(l.versions, t), other = aside,
            otherWho = if (settle) "" else if (new.isEmpty()) l.otherWho else l.bodyWho, otherAt = if (settle) 0 else if (new.isEmpty()) l.otherAt else l.bodyAt)
        put(n)
        with(e.chats) { say(c, NoteState(id, n.body, t, l.bodyAt, n.other, n.otherWho, n.otherAt)) }
    }

    internal fun Tx.note(chat: String, from: String, b: NoteState) {
        val l = list(b.list)?.takeIf { it.chat == chat && (it.kind == Shared.NOTE || it.kind == Shared.LIST) } ?: return
        if (b.at <= 0 || b.at == l.bodyAt || "${b.at}" in l.versions.split(',')) return // sent twice, or a version this one grew from
        val text = b.text.take(NOTE)
        // The whole of it, for a newcomer or a phone that kept no notes: taken over when newer, else nothing.
        if (b.base == WHOLE) {
            if (b.at > l.bodyAt) put(l.copy(kind = Shared.NOTE, body = text, bodyAt = b.at, bodyWho = from, versions = withVersion(l.versions, b.at), other = b.other.take(NOTE), otherWho = b.otherWho, otherAt = b.otherAt))
            return
        }
        // Written over what this phone has, or this phone had nothing yet: it simply follows.
        if (b.base == l.bodyAt || l.bodyAt == 0L) {
            put(l.copy(kind = Shared.NOTE, body = text, bodyAt = b.at, bodyWho = from, versions = withVersion(l.versions, b.at), other = b.other.take(NOTE), otherWho = b.otherWho, otherAt = b.otherAt))
            return
        }
        // Written at the same time as the version here. The newer one is the note; what only the older says is kept beside it.
        // Every phone reaches the same: the order follows the versions' times, not the order they arrived in.
        val here = Version(l.body, l.bodyAt, l.bodyWho)
        val came = Version(text, b.at, from)
        val (newer, older) = if (here > came) here to came else came to here
        val kept = newer.text.lines().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val aside = listOf(Version(older.text, older.at, older.who), Version(l.other, l.otherAt, l.otherWho), Version(b.other.take(NOTE), b.otherAt, b.otherWho))
            .filter { it.text.isNotBlank() }.sorted()
        val lines = LinkedHashSet<String>()
        aside.forEach { v -> v.text.lines().filter { it.isNotBlank() && it.trim() !in kept }.forEach { lines += it } }
        val who = aside.lastOrNull { v -> v.text.lines().any { it.isNotBlank() && it.trim() !in kept } }
        val merged = maxOf(here.at, came.at) + 1
        put(l.copy(kind = Shared.NOTE, body = newer.text, bodyAt = merged, bodyWho = newer.who, versions = withVersion(withVersion(l.versions, b.at), merged),
            other = lines.joinToString("\n").take(NOTE), otherWho = if (lines.isEmpty()) "" else who?.who.orEmpty(), otherAt = if (lines.isEmpty()) 0 else who?.at ?: 0))
    }

    private data class Version(val text: String, val at: Long, val who: String) : Comparable<Version> {
        override fun compareTo(other: Version) = compareValuesBy(this, other, { it.at }, { it.who })
    }

    private fun withVersion(versions: String, at: Long) = (versions.split(',').filter { it.isNotEmpty() } + "$at").takeLast(KEEP_VERSIONS).joinToString(",")

    // ---- reminders of a chat

    /**
     * Sets a reminder, or changes it when [id] is known. [people] empty: everybody in the chat, also who joins later.
     * Times are minutes of the day on the clock of each person reminded.
     */
    suspend fun remind(chat: String, text: String, people: List<String>, times: List<Int>, repeat: Int, days: Int, start: Long, end: Long, id: String? = null): String = e.tx {
        val words = text.trim().take(NUDGE_TEXT)
        require(words.isNotEmpty()) { "empty" }
        val clock = times.filter { it in 0 until 1440 }.distinct().sorted()
        require(clock.isNotEmpty() && clock.size <= MOST_TIMES) { "times" }
        require(repeat in Repeat.ONCE..Repeat.MONTHLY && (repeat != Repeat.WEEKDAYS || days and 0x7f != 0)) { "repeat" }
        require(end == 0L || end >= start) { "end" }
        val me = e.need().id
        val old = id?.let { nudge(it) }
        val c = open(chat, new = old == null)
        if (old != null) check(old.chat == chat && !old.gone && mayChange(old, me)) { "not_yours" }
        else check(nudgesOf(chat).count { !it.gone && it.maker == me } < MOST_NUDGES) { "too_many_nudges" }
        val folk = when (c.kind) {
            ChatKind.GROUP -> people.distinct().filter { member(chat, it) != null }.also { require(people.isEmpty() || it.isNotEmpty()) { "people" } }
            else -> people.distinct().filter { it == me || it == chat }.let { if (it.toSet() == setOf(me, chat)) emptyList() else it }
        }
        val t = maxOf(e.now(), (old?.at ?: 0) + 1)
        val n = NudgeState(old?.id ?: newId(), words, folk, clock, repeat, if (repeat == Repeat.WEEKDAYS) days and 0x7f else 0, start, end, t, old?.maker ?: me)
        keep(chat, me, n, old)
        if (old == null) line(chat, n.id, me, t)
        with(e.chats) { say(c, n) }
        after { e.emit(Event.Planned) }
        n.id
    }

    /** Stops a reminder for everybody: the one who set it and those it is for may. */
    suspend fun stop(id: String) = e.tx {
        val old = nudge(id) ?: return@tx
        if (old.gone) return@tx
        val me = e.need().id
        check(mayChange(old, me)) { "not_yours" }
        val c = open(old.chat)
        val t = maxOf(e.now(), old.at + 1)
        val n = old.state().copy(at = t, gone = true)
        keep(old.chat, me, n, old)
        with(e.chats) { say(c, n) }
        after { e.emit(Event.Planned) }
    }

    /** "Done" or "In 10 minutes" for the time [slot] that rang, on this phone. */
    suspend fun answer(id: String, slot: Long, state: Int, snooze: Long = 0) = e.tx {
        val n = nudge(id) ?: return@tx
        put(n.copy(rang = maxOf(n.rang, slot), snooze = if (state == Answer.LATER) snooze else 0))
        tell(n, slot, state)
        after { e.emit(Event.Planned) }
    }

    /** Turns one reminder off or on, on this person's phones only. The one who set it sees it. */
    suspend fun turnOff(id: String, off: Boolean) = e.tx {
        val n = (nudge(id) ?: return@tx).copy(off = off, snooze = 0)
        put(n)
        tell(n, n.rang, -1) // with the new state: the one who set it sees it is off
        after { e.emit(Event.Planned) }
    }

    /** No reminders from this chat ring here; the others see that. */
    suspend fun refuse(chat: String, off: Boolean) = e.tx {
        if (off) put(Kv(REFUSED + chat, byteArrayOf(1))) else dropKv(REFUSED + chat)
        val me = e.need().id
        nudgesOf(chat).filter { !it.gone && it.forMe(me) && it.maker != me }.forEach { tell(it, it.rang, -1) }
        after { e.emit(Event.Planned) }
    }

    fun refusedFlow(chat: String) = e.dao.kvFlow(REFUSED + chat).map { it != null }
    internal fun Tx.refused(chat: String) = kv(REFUSED + chat) != null

    /** Whether this phone can ring on time and show it; when that changes the others hear it. */
    suspend fun canRing(alarms: Boolean, notices: Boolean) = e.tx {
        val flags = (if (alarms) 0 else Answer.NO_ALARM) or (if (notices) 0 else Answer.NO_NOTICE)
        val was = kv(FLAGS)?.decodeToString()?.toIntOrNull() ?: 0
        if (was == flags) return@tx
        put(Kv(FLAGS, "$flags".encodeToByteArray()))
        val me = e.me.value?.id ?: return@tx
        liveNudges().filter { it.forMe(me) && it.maker != me }.forEach { tell(it, it.rang, -1) }
    }

    internal fun Tx.flags(chat: String, n: Nudge) = (kv(FLAGS)?.decodeToString()?.toIntOrNull() ?: 0) or (if (n.off) Answer.OFF else 0) or (if (refused(chat)) Answer.REFUSED else 0)

    /** Tells the chat how this reminder stands on this person's phones; [state] -1: as before. */
    private fun Tx.tell(n: Nudge, slot: Long, state: Int) {
        val me = e.need().id
        val was = seenOf(n.id).find { it.who == me }
        val s = if (state < 0) was?.state ?: 0 else state
        val at = if (state < 0) was?.stateAt ?: 0 else e.now()
        val slotNow = if (state < 0) was?.slot ?: slot else slot
        val zone = ZoneId.systemDefault()
        val mark = NudgeMark(n.id, n.at, slotNow, s, at, flags(n.chat, n), zone.id, zone.rules.getOffset(Instant.now()).totalSeconds / 60)
        put(NudgeSeen(n.id, me, mark.seen, mark.slot, mark.state, mark.stateAt, mark.flags, mark.zone, mark.offset, e.now()))
        val c = chat(n.chat)?.takeIf { !it.left } ?: return
        // Only whoever set it looks at that. In a large group all the others are not told: a hundred phones that each tell a hundred, at every ring.
        if (c.kind == ChatKind.GROUP && memberCount(c.id) > Engine.SMALL_GROUP) with(e) { post(mark, listOf(n.maker), group = c.id, chat = c.id) }
        else with(e.chats) { say(c, mark) }
    }

    /** It rang here for [slot]; [shown]: Android showed it. */
    internal fun Tx.rang(n: Nudge, slot: Long, shown: Boolean, next: Long, nextSlot: Long) {
        put(n.copy(rang = maxOf(n.rang, slot), snooze = 0, next = next, slot = nextSlot))
        if (n.maker != e.need().id) tell(n.copy(rang = slot), slot, if (shown) Answer.RANG else Answer.UNSHOWN)
    }

    private fun Tx.mayChange(n: Nudge, who: String) = who == n.maker || n.forMe(who)

    /** A reminder as it arrived, kept with what this phone knows of it. */
    private fun Tx.keep(chat: String, who: String, b: NudgeState, old: Nudge?) {
        put(Nudge(b.id, chat, b.text, b.people.joinToString(","), b.times.joinToString(","), b.repeat, b.days, b.start, b.end, b.at, b.by, who, b.gone,
            made = old?.made ?: e.now(), next = if (b.gone) 0 else old?.next ?: 0, slot = if (b.gone) 0 else old?.slot ?: 0, rang = old?.rang ?: 0, off = old?.off ?: false, snooze = old?.snooze ?: 0))
        if (b.gone) line(chat, b.id, b.by, b.at) // the line in the chat says it stopped
        else message(LINE + b.id)?.let { refresh(chat) }
    }

    /** The one quiet line a reminder has in its chat: no new message each time it rings. Screens show its state. */
    private fun Tx.line(chat: String, id: String, by: String, at: Long) {
        if (message(LINE + id) != null) { refresh(chat); return }
        add(Message(guid = LINE + id, chat = chat, sender = by, mine = false, at = at, kind = MessageKind.NOTICE,
            extra = json.encodeToString(Notice.serializer(), Notice("nudge", listOf(by), id)), state = SendState.READ, read = true))
        refresh(chat)
    }

    internal fun Tx.nudge(chat: String, from: String, b: NudgeState, at: Long) {
        val c = chat(chat) ?: return
        val me = e.need().id
        val old = nudge(b.id)
        if (old != null && (old.chat != chat || old.at >= b.at)) return
        if (b.start !in DAYS || b.end != 0L && b.end !in DAYS) return // no calendar has such a day, and the alarms would trip over it
        val people = if (c.kind == ChatKind.GROUP) b.people.filter { member(chat, it) != null } else b.people.filter { it == me || it == chat }
        if (b.people.isNotEmpty() && people.isEmpty()) return
        if (old == null) {
            // Who set it must belong to the chat; a phone that answers a newcomer passes on what others set.
            val by = b.by
            if (c.kind == ChatKind.GROUP && member(chat, by) == null || c.kind == ChatKind.DIRECT && by != me && by != chat) return
            if (!b.gone && (with(e.chats) { silenced(c, by, at) } || nudgesOf(chat).count { !it.gone && it.maker == by } >= MOST_NUDGES)) return
        } else if (from != me && !mayChange(old, from)) return
        val times = b.times.filter { it in 0 until 1440 }.distinct().sorted().take(MOST_TIMES)
        if (times.isEmpty() || b.repeat !in Repeat.ONCE..Repeat.MONTHLY) return
        val n = b.copy(text = b.text.take(NUDGE_TEXT), people = people, times = times, days = b.days and 0x7f, by = old?.maker ?: b.by)
        keep(chat, from, n, old)
        if (old == null && !b.gone) line(chat, n.id, n.by, n.at)
        val mine = nudge(n.id)!!
        if (mine.forMe(me) && mine.maker != me && !b.gone) tell(mine, mine.rang, -1) // "On their phone"
        after { e.emit(Event.Planned) }
    }

    internal fun Tx.mark(chat: String, from: String, b: NudgeMark) {
        val n = nudge(b.id)?.takeIf { it.chat == chat } ?: return
        if (b.slot != 0L && Nudges.day(b.slot) !in DAYS) return
        val was = seenOf(n.id).find { it.who == from }
        if (was != null && was.seen > b.seen && was.stateAt >= b.stateAt) return // an older word overtaken
        put(NudgeSeen(n.id, from, maxOf(b.seen, was?.seen ?: 0), b.slot, b.state, b.stateAt, b.flags, b.zone.take(60), b.offset, e.now()))
        if (from == e.need().id) { // my other phone answered: this one stops ringing for that time too
            if (b.flags and Answer.REFUSED != 0) put(Kv(REFUSED + chat, byteArrayOf(1))) else dropKv(REFUSED + chat)
            if (b.state == Answer.DONE || b.state == Answer.LATER) put(n.copy(rang = maxOf(n.rang, b.slot), snooze = 0))
            put((nudge(n.id) ?: n).copy(off = b.flags and Answer.OFF != 0))
            after { e.emit(Event.Planned) }
        }
        refresh(chat)
    }

    // ---- catching up: a newcomer, or a phone whose app was too old to keep these

    /** Once, after this version of the app came: asks every chat for what is shared in it. */
    internal fun Tx.askOnce() {
        if (kv(ASKED) != null) return
        put(Kv(ASKED, byteArrayOf(1)))
        val me = e.need().id
        chats().filter { !it.left }.forEach { c ->
            when (c.kind) {
                ChatKind.DIRECT -> if (contact(c.id)?.bond == Bond.FRIEND) askFor(c.id, null)
                ChatKind.GROUP -> {
                    val all = members(c.id).filter { it != me }
                    (c.creator.takeIf { it in all } ?: all.firstOrNull())?.let { askFor(it, c.id) }
                }
            }
        }
    }

    internal fun Tx.askFor(who: String, group: String?) = with(e) { post(SharedAsk(), listOf(who), group = group) }

    /** Somebody of the chat asked: everything shared in it goes to them alone. Newest wins on their side, so twice does no harm. */
    internal fun Tx.asked(chat: String, from: String) {
        val c = chat(chat)?.takeIf { !it.left } ?: return
        if (from == e.need().id) return
        // The answer can be long, and all of it counts against what this person may send in a day. So one for each chat in an hour, and
        // to each person no more in a day than one full answer.
        val t = mono()
        if (answered["$chat/$from"]?.let { t - it < Engine.HOUR } == true) return
        val day = given[from]?.takeIf { t - it.first < Engine.DAY } ?: (t to 0)
        var sent = day.second
        after { answered["$chat/$from"] = t; given[from] = day.first to sent }
        val group = chat.takeIf { c.kind == ChatKind.GROUP }
        fun send(b: Content) { if (sent < MOST_ANSWERS) { sent++; with(e) { post(b, listOf(from), group = group) } } }
        listsOf(chat).forEach { l ->
            send(ListState(l.id, l.title, l.at, l.gone, l.kind))
            if (!l.gone) {
                allItems(l.id).forEach { send(ListEntry(l.id, it.id, it.text, it.done, it.position, it.at, it.gone, it.doneAt)) }
                if (l.bodyAt > 0) send(NoteState(l.id, l.body, l.bodyAt, WHOLE, l.other, l.otherWho, l.otherAt))
            }
        }
        val me = e.need().id
        nudgesOf(chat).forEach { n ->
            send(n.state())
            seenOf(n.id).find { it.who == me }?.let { s -> send(NudgeMark(n.id, s.seen, s.slot, s.state, s.stateAt, s.flags, s.zone, s.offset)) }
        }
    }

    private val answered = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val given = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Int>>()

    private fun Nudge.state() = NudgeState(id, text, folk, clock, repeat, days, start, end, at, maker, gone)

    /** A chat where this person may keep things: still in it, connected, and in a quiet group an admin for something new. */
    private fun Tx.open(id: String, new: Boolean = false): Chat {
        val c = chat(id) ?: with(e.chats) { ensure(id) }
        check(!c.left) { "left" }
        check(c.kind != ChatKind.DIRECT || contact(id)?.bond == Bond.FRIEND) { "not_connected" }
        if (new) check(!with(e.chats) { quietFor(c, e.need().id) }) { "admins_write" }
        return c
    }

    // ---- when it rings, on the clock of this phone

    /**
     * Works out for every reminder that is for this person when it rings next on this phone, from [now] on the wall clock of [zone].
     * Called after every change, after a restart, and when the clock or the zone changed.
     */
    internal fun Tx.plan(now: Long, zone: ZoneId) {
        val me = e.me.value?.id ?: return
        liveNudges().forEach { n ->
            // Taken in by an earlier version of the app: it must not keep the others from ringing, nor the page from opening.
            if (n.start !in DAYS || n.end != 0L && n.end !in DAYS) return@forEach put(n.copy(gone = true, start = 0, end = 0, next = 0, slot = 0, snooze = 0))
            val ring = rings(n, me)
            // Due and not rung yet, because Android was late with the alarm: it stays, or it would never ring.
            val due = n.slot.takeIf { ring && n.next in 1..now && it > n.rang && Nudges.instant(it, zone) <= now && Nudges.next(n.repeat, n.days, n.start, n.end, n.clock, it - 1) == it }
            val s = if (ring) due ?: Nudges.upcoming(n, n.rang, now, zone) else null
            val next = s?.let { Nudges.instant(it, zone) } ?: 0
            if (next != n.next || (s ?: 0) != n.slot) put(n.copy(next = next, slot = s ?: 0))
        }
    }

    suspend fun plan(now: Long, zone: ZoneId = ZoneId.systemDefault()) = e.tx { plan(now, zone) }

    /** Whether reminder [n] rings for [me] on this phone at all. */
    internal fun Tx.rings(n: Nudge, me: String): Boolean {
        if (n.gone || n.off || !n.forMe(me)) return false
        val c = chat(n.chat) ?: return false
        if (c.left || refused(n.chat)) return false
        if (n.maker != me && contact(n.maker)?.bond == Bond.BLOCKED) return false
        return c.kind != ChatKind.DIRECT || contact(c.id)?.bond != Bond.BLOCKED
    }

    /** What rings now, on this phone's clock: each with the time it was due for. Stops ringing what was missed by too long. */
    suspend fun due(now: Long, zone: ZoneId = ZoneId.systemDefault()): List<Due> = e.tx {
        val me = e.me.value?.id ?: return@tx emptyList()
        liveNudges().filter { rings(it, me) }.mapNotNull { n ->
            when {
                n.snooze in 1..now -> Due(n, n.rang, true)
                n.next in 1..now -> Due(n, n.slot, false)
                else -> null
            }
        }
    }

    /** After it rang (or was too late to ring): the next time is worked out. */
    suspend fun rung(d: Due, shown: Boolean, now: Long, zone: ZoneId = ZoneId.systemDefault()) = e.tx {
        val n = nudge(d.nudge.id) ?: return@tx
        // Nobody saw it here: it is among the missed ones, which the app tells of when it is opened.
        if (!shown) put(Reminder(text = n.text, at = Nudges.instant(d.slot, zone), chat = n.chat, missed = Missed.UNTOLD))
        val s = Nudges.upcoming(n, d.slot, now, zone)
        rang(n, d.slot, shown, s?.let { Nudges.instant(it, zone) } ?: 0, s ?: 0)
    }

    data class Due(val nudge: Nudge, val slot: Long, val again: Boolean)

    companion object {
        const val TITLE = 120
        const val NOTE = 10_000
        const val NUDGE_TEXT = 200
        /** Reminders one person may have running in one chat. */
        const val MOST_NUDGES = 30
        /** Times in one day, as 8:00 and 20:00 for medicine. */
        const val MOST_TIMES = 6
        private const val MOST_ANSWERS = 2_000
        /** The days a reminder can name, as days since 1970: the years 2000 to 2199. */
        internal val DAYS = LocalDate.of(2000, 1, 1).toEpochDay() until LocalDate.of(2200, 1, 1).toEpochDay()
        private const val KEEP_VERSIONS = 24
        internal const val LINE = "r-"
        /** The base of a note sent whole, as an answer to [SharedAsk]. */
        internal const val WHOLE = -1L
        internal const val REFUSED = "nudgesOff/"
        private const val FLAGS = "nudgeFlags"
        private const val ASKED = "sharedAsked"
    }
}

object Repeat { const val ONCE = 0; const val DAILY = 1; const val WEEKDAYS = 2; const val WEEKLY = 3; const val MONTHLY = 4 }

/** What a reminded phone tells. States of the last time; flags what keeps it from ringing. */
object Answer {
    const val NONE = 0; const val RANG = 1; const val DONE = 2; const val LATER = 3; const val UNSHOWN = 4
    const val OFF = 1; const val REFUSED = 2; const val NO_ALARM = 4; const val NO_NOTICE = 8
}

/** Times on the wall clock: a slot is the day since 1970 times 1440 plus the minute of the day, the same in every zone. */
object Nudges {
    fun slot(day: Long, minute: Int) = day * 1440 + minute
    fun day(slot: Long) = Math.floorDiv(slot, 1440L)
    fun minute(slot: Long) = Math.floorMod(slot, 1440L).toInt()

    /** The first slot after [after] at which a reminder rings, or null when it has ended. */
    fun next(repeat: Int, days: Int, start: Long, end: Long, times: List<Int>, after: Long): Long? {
        if (times.isEmpty()) return null
        val sorted = times.sorted()
        var d = maxOf(start, day(after))
        val last = if (repeat == Repeat.ONCE) start else if (end > 0) end else d + 400
        val first = LocalDate.ofEpochDay(start)
        while (d <= last && d <= start + 40_000) {
            val date = LocalDate.ofEpochDay(d)
            val fits = when (repeat) {
                Repeat.ONCE -> d == start
                Repeat.DAILY -> true
                Repeat.WEEKDAYS -> days and (1 shl (date.dayOfWeek.value - 1)) != 0
                Repeat.WEEKLY -> date.dayOfWeek == first.dayOfWeek
                Repeat.MONTHLY -> date.dayOfMonth == minOf(first.dayOfMonth, date.lengthOfMonth())
                else -> false
            }
            if (fits) sorted.firstOrNull { slot(d, it) > after }?.let { return slot(d, it) }
            d++
        }
        return null
    }

    /**
     * The first slot after [rang] whose moment is still to come. By the moment and not by the clock's face: when the clock jumps
     * from two to three, both 2:10 and 2:40 ring later than they say, and neither may be passed over because the clock shows more.
     */
    fun upcoming(n: Nudge, rang: Long, now: Long, zone: ZoneId): Long? {
        val z = Instant.ofEpochMilli(now).atZone(zone)
        var s = maxOf(rang, slot(z.toLocalDate().toEpochDay() - 1, z.hour * 60 + z.minute))
        while (true) { s = next(n.repeat, n.days, n.start, n.end, n.clock, s) ?: return null; if (instant(s, zone) > now) return s }
    }

    /** The moment of a slot in [zone]; a time that a change to summer time skips rings as much later as the clock jumped. */
    fun instant(slot: Long, zone: ZoneId): Long = ZonedDateTime.of(LocalDate.ofEpochDay(day(slot)).atTime(minute(slot) / 60, minute(slot) % 60), zone).toInstant().toEpochMilli()

    fun weekday(d: DayOfWeek) = 1 shl (d.value - 1)
}
