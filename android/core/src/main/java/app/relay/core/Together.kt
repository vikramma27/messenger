package app.relay.core

import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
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

    /**
     * What somebody did with a reminder that rang, short of an answer: opened it ([Answer.SEEN]) or wiped it out of the notifications ([Answer.WIPED]).
     * Android tells no more than that. It is passed on like a read receipt, and not at all without read receipts.
     */
    suspend fun noticed(id: String, slot: Long, state: Int) = e.tx { noticed(id, slot, state) }

    private fun Tx.noticed(id: String, slot: Long, state: Int) {
        val n = nudge(id) ?: return
        val me = e.need().id
        if (n.gone || n.maker == me || !e.settings.value.readReceipts) return
        val was = seenOf(id).find { it.who == me } ?: return
        if (was.slot != slot || was.state != Answer.RANG && !(state == Answer.SEEN && was.state == Answer.WIPED)) return
        tell(n, slot, state)
    }

    /** The reminders of [chat], or only [id], are before somebody's eyes inside the app. */
    suspend fun looked(chat: String, id: String? = null) = e.tx {
        val me = e.need().id
        nudgesOf(chat).filter { !it.gone && it.maker != me && (id == null || it.id == id) }.forEach { n ->
            seenOf(n.id).find { it.who == me }?.takeIf { it.state in Answer.OPEN && e.now() - it.stateAt < Engine.DAY }?.let { noticed(n.id, it.slot, Answer.SEEN) }
        }
    }

    // ---- the one who set it hears what became of it

    fun tellFlow(id: String) = e.dao.kvFlow(TELL + id).map { v -> v?.let { parse(it) } ?: NudgeTell() }
    private fun parse(v: ByteArray) = runCatching { json.decodeFromString(NudgeTell.serializer(), v.decodeToString()) }.getOrNull()
    private fun Tx.told(id: String) = kv(TELL + id)?.let { parse(it) } ?: NudgeTell()
    private fun Tx.put(id: String, t: NudgeTell) = put(Kv(TELL + id, json.encodeToString(NudgeTell.serializer(), t).encodeToByteArray()))
    /** How much this person wants to hear of a reminder they set: [NudgeTell.ALL], [NudgeTell.OPEN] or [NudgeTell.NONE]. Only this phone knows it. */
    suspend fun tellMe(id: String, mode: Int) = e.tx { put(id, told(id).copy(mode = mode)); after { e.emit(Event.Planned) } }
    internal fun Tx.forget(chat: String) = nudgesOf(chat).forEach { dropKv(TELL + it.id); dropKv(AGAIN + it.id) }

    /** Whom reminder [n] of mine is for, other than me. */
    private fun Tx.others(n: Nudge, me: String): List<String> {
        val c = chat(n.chat)?.takeIf { !it.left } ?: return emptyList()
        if (c.kind != ChatKind.GROUP) return if (c.kind == ChatKind.DIRECT && contact(c.id)?.bond == Bond.FRIEND && n.forMe(c.id)) listOf(c.id) else emptyList()
        return members(c.id).filter { it != me && n.forMe(it) }
    }

    private class Wait(val who: String, val at: Long, val what: Int, val key: Long)

    /** Until when to wait for the phones of the others before silence is said to be one. [now] is the time of the service, as in the marks. */
    private fun Tx.waits(n: Nudge, me: String, now: Long): List<Wait> {
        if (n.gone || n.maker != me) return emptyList()
        val t = told(n.id); if (t.mode == NudgeTell.NONE) return emptyList()
        val rows = seenOf(n.id).associateBy { it.who }; val out = ArrayList<Wait>()
        for (p in others(n, me)) {
            val s = rows[p]
            if (s != null && s.flags and (Answer.OFF or Answer.REFUSED) != 0) continue // it does not ring there, and that was said
            if (s != null && s.state == Answer.RANG && s.stateAt > now - TOLD_LATE && t.quiet[p] != s.stateAt) out += Wait(p, s.stateAt + SILENCE, Told.QUIET, s.stateAt)
            val zone = runCatching { ZoneId.of(s?.zone.orEmpty()) }.getOrDefault(ZoneId.systemDefault())
            val from = Instant.ofEpochMilli(maxOf(now - TOLD_LATE, n.at)).atZone(zone)
            var x = maxOf(Nudges.slot(from.toLocalDate().toEpochDay(), from.hour * 60 + from.minute), s?.slot ?: 0, t.slot[p] ?: 0); var last: Wait? = null
            while (true) { // of several that have passed only the last one is said
                x = Nudges.next(n.repeat, n.days, n.start, n.end, n.clock, x) ?: break
                val w = Wait(p, Nudges.instant(x, zone) + SILENCE, Told.NO_WORD, x)
                if (last != null && w.at > now) break
                last = w; if (w.at > now) break
            }
            last?.let { out += it }
        }
        return out
    }

    /** When to look again whether a reminder was left without an answer. */
    suspend fun nextQuiet(now: Long): Long? = e.tx { val me = e.me.value?.id ?: return@tx null; liveNudges().flatMap { waits(it, me, now) }.minOfOrNull { it.at } }

    /** What has gone without an answer, or without any word, for a quarter of an hour. Each is said once. */
    suspend fun quiet(now: Long): List<Event.Nudged> = e.tx {
        val me = e.me.value?.id ?: return@tx emptyList(); val out = ArrayList<Event.Nudged>()
        for (n in liveNudges()) {
            val over = waits(n, me, now).filter { it.at <= now }; if (over.isEmpty()) continue
            val t = told(n.id)
            put(n.id, t.copy(quiet = t.quiet + over.filter { it.what == Told.QUIET }.associate { it.who to it.key }, slot = t.slot + over.filter { it.what == Told.NO_WORD }.associate { it.who to it.key }))
            over.groupBy { it.what }.forEach { (what, l) -> out += Event.Nudged(n.id, l.map { it.who }, what) }
        }
        out
    }

    /** Rings once more, now, for those who have not answered the last time. False: there is nobody, or it was asked a moment ago. */
    suspend fun ringAgain(id: String): Boolean = e.tx {
        val n = nudge(id)?.takeIf { !it.gone } ?: return@tx false
        val me = e.need().id; check(n.maker == me) { "not_yours" }
        val c = open(n.chat); val t = told(id); val now = e.now()
        if (now - t.again in 0 until AGAIN_PAUSE) return@tx false
        val folk = others(n, me); val left = seenOf(id).filter { it.who in folk && it.mayAgain(now) }; if (left.isEmpty()) return@tx false
        put(id, t.copy(again = now))
        left.forEach { s -> with(e) { post(NudgeAgain(id, s.slot, now), listOf(s.who), group = c.id.takeIf { c.kind == ChatKind.GROUP }, chat = c.id) } }
        true
    }

    /** The one who set it asks for another ringing. Three times for one time of day are enough, and an answered one stays answered. */
    internal fun Tx.oncemore(chat: String, from: String, b: NudgeAgain) {
        val me = e.need().id
        val n = nudge(b.id)?.takeIf { it.chat == chat && it.maker == from && from != me && rings(it, me) } ?: return
        val s = seenOf(n.id).find { it.who == me } ?: return
        if (b.slot != n.rang || s.slot != b.slot || s.state == Answer.DONE || e.now() - b.at !in -5 * 60_000L..Engine.HOUR) return
        val (slot, count) = kv(AGAIN + n.id)?.decodeToString()?.split('/')?.mapNotNull { it.toLongOrNull() }?.takeIf { it.size == 2 } ?: listOf(0L, 0L)
        val times = if (slot == b.slot) count else 0
        if (times >= AGAINS) return
        put(Kv(AGAIN + n.id, "${b.slot}/${times + 1}".encodeToByteArray())); put(n.copy(snooze = System.currentTimeMillis()))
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
        // Read receipts go both ways: without them this person does not hear of others what nobody hears of them.
        val state = if ((b.state == Answer.SEEN || b.state == Answer.WIPED) && !e.settings.value.readReceipts && from != e.need().id) Answer.RANG else b.state
        put(NudgeSeen(n.id, from, maxOf(b.seen, was?.seen ?: 0), b.slot, state, b.stateAt, b.flags, b.zone.take(60), b.offset, e.now()))
        if (from == e.need().id) { // my other phone answered: this one stops ringing for that time too
            if (b.flags and Answer.REFUSED != 0) put(Kv(REFUSED + chat, byteArrayOf(1))) else dropKv(REFUSED + chat)
            if (b.state == Answer.DONE || b.state == Answer.LATER) put(n.copy(rang = maxOf(n.rang, b.slot), snooze = 0))
            put((nudge(n.id) ?: n).copy(off = b.flags and Answer.OFF != 0))
            after { e.emit(Event.Planned) }
        } else if (n.maker == e.need().id && !n.gone) news(n, from, was, b, state)
        refresh(chat)
    }

    private fun Tx.news(n: Nudge, from: String, was: NudgeSeen?, b: NudgeMark, state: Int) {
        val t = told(n.id); val stops = Answer.OFF or Answer.REFUSED
        val new = e.now() - b.stateAt < TOLD_LATE && (was == null || was.state != state || was.slot != b.slot || was.stateAt != b.stateAt)
        val what = when {
            was != null && was.flags and stops == 0 && b.flags and stops != 0 -> Told.OFF
            new && state == Answer.RANG -> if (t.slot[from] == b.slot) Answer.RANG else 0 // it was said that no word had come
            new -> state
            else -> 0
        }
        after { e.emit(Event.Planned) } // from now on an answer is waited for, or no longer
        if (what != 0 && (t.mode == NudgeTell.ALL || t.mode == NudgeTell.OPEN && what !in Told.FINE)) after { e.emit(Event.Nudged(n.id, listOf(from), what)) }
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
        private const val TELL = "nudgeTell/"; private const val AGAIN = "nudgeAgain/"
        /** So long after its time, or after it rang, a reminder without an answer is said to be one. */
        const val SILENCE = 15 * 60_000L
        /** What is older than this is no news any more. */
        private const val TOLD_LATE = 6 * Engine.HOUR
        const val AGAIN_PAUSE = 60_000L; private const val AGAINS = 3
    }
}

object Repeat { const val ONCE = 0; const val DAILY = 1; const val WEEKDAYS = 2; const val WEEKLY = 3; const val MONTHLY = 4 }

/** What a reminded phone tells. States of the last time; flags what keeps it from ringing. */
object Answer {
    const val NONE = 0; const val RANG = 1; const val DONE = 2; const val LATER = 3; const val UNSHOWN = 4
    /** Opened, and wiped out of the notifications unanswered. */
    const val SEEN = 5; const val WIPED = 6
    /** Rang, and waits for an answer. */
    val OPEN = setOf(RANG, SEEN, WIPED)
    const val OFF = 1; const val REFUSED = 2; const val NO_ALARM = 4; const val NO_NOTICE = 8
}

/** What the one who set a reminder is told: a state of [Answer], or one of these. */
object Told {
    /** Rang, and nobody answers. */
    const val QUIET = 20
    /** Its time is over, and the phone has not said a word. */
    const val NO_WORD = 21
    /** Turned off on that phone. */
    const val OFF = 22
    /** Nobody needs to do anything about these. */
    val FINE = setOf(Answer.RANG, Answer.DONE, Answer.LATER, Answer.SEEN)
}

/** Beside a reminder this person set, on this phone only: how much to tell, and what was said already, for each person. */
@Serializable data class NudgeTell(val mode: Int = ALL, val quiet: Map<String, Long> = emptyMap(), val slot: Map<String, Long> = emptyMap(), val again: Long = 0) {
    companion object { const val ALL = 0; const val OPEN = 1; const val NONE = 2 }
}

/** Whether it makes sense to let it ring once more for this person. */
fun NudgeSeen.mayAgain(now: Long) = slot > 0 && state in Answer.OPEN && now - stateAt < 6 * Engine.HOUR && flags and (Answer.OFF or Answer.REFUSED or Answer.NO_NOTICE) == 0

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
