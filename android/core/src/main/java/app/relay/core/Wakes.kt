package app.relay.core

import java.time.Instant
import java.time.ZoneId

/**
 * One person wakes another. The one who asks ([WakeUp.maker]) sends a plan; nothing rings before the other ([WakeUp.sleeper]) has said yes on the phone
 * that shall ring. From then on that phone knows everything it needs: it rings by its own clock, also without the internet. What came of it goes back
 * to the one who asked, as soon as there is a connection. One can also wake oneself: then both are the same person, in the notes to oneself.
 */
class Wakes internal constructor(private val e: Engine) {

    /** A plan: a new one, or [id] changed. Times are those of the sleeper's own clock. */
    suspend fun ask(chat: String, minute: Int, repeat: Int, days: Int, start: Long, kind: Int = WakeKind.CALL, text: String = "", voice: String = "", id: String? = null): String = e.tx {
        require(minute in 0 until 1440) { "times" }
        require(repeat == Repeat.ONCE || repeat == Repeat.DAILY || repeat == Repeat.WEEKDAYS && days and 0x7f != 0) { "repeat" }
        require(kind in WakeKind.ALL) { "kind" }
        require(start in Together.DAYS) { "day" }
        val me = e.need().id
        val c = chat(chat) ?: with(e.chats) { ensure(chat) }
        check(c.kind != ChatKind.GROUP) { "two_people" }
        check(!c.left && (c.kind == ChatKind.SELF || contact(chat)?.bond == Bond.FRIEND)) { "not_connected" }
        val own = c.kind == ChatKind.SELF
        val old = id?.let { wake(it) }
        if (old != null) check(old.chat == chat && !old.gone && old.maker == me) { "not_yours" }
        else check(wakesOf(chat).count { !it.gone && it.maker == me && !over(it) } < MOST) { "too_many_wakes" }
        val t = maxOf(e.now(), (old?.at ?: 0) + 1)
        val b = WakeState(old?.id ?: newId(), minute, repeat, if (repeat == Repeat.WEEKDAYS) days and 0x7f else 0, start, kind, text.trim().take(TEXT), voice, t)
        put(row(chat, me, if (own) me else chat, b, old).let { if (own) it.copy(yes = Yes.YES, here = true) else it })
        val guid = b.id
        if (old == null) { add(Message(guid = guid, chat = c.id, sender = me, mine = true, at = t, kind = MessageKind.WAKE, body = b.text, extra = b.id, timer = 0)); refresh(c.id) }
        else line(guid)?.let { update(it.copy(body = b.text)); refresh(c.id) }
        with(e.chats) { if (old == null) say(c, b, guid, shows = true) else say(c, b) }
        after { e.emit(Event.Planned) }
        b.id
    }

    /** Takes a plan back, by either of the two and also while it rings. */
    suspend fun stop(id: String) = e.tx {
        val w = wake(id) ?: return@tx
        if (w.gone) return@tx
        val me = e.need().id
        if (w.maker != me) return@tx agreeTo(w, Yes.NO)
        val t = maxOf(e.now(), w.at + 1)
        put(w.copy(gone = true, at = t, next = 0, step = Step.IDLE))
        chat(w.chat)?.takeIf { !it.left }?.let { with(e.chats) { say(it, w.state().copy(at = t, gone = true)) } }
        refresh(w.chat)
        after { e.emit(Event.Planned) }
    }

    /** The answer of the one who is to be woken, on the phone that shall ring. [always]: also what this person asks for later. */
    suspend fun agree(id: String, yes: Boolean, always: Boolean = false) = e.tx {
        val w = wake(id) ?: return@tx
        check(w.sleeper == e.need().id) { "not_yours" }
        if (w.gone) return@tx
        if (yes && always) put(Kv(ALWAYS + w.chat, byteArrayOf(1)))
        if (!yes) dropKv(ALWAYS + w.chat)
        agreeTo(w, if (yes) Yes.YES else Yes.NO)
    }

    private fun Tx.agreeTo(w: WakeUp, yes: Int) {
        val x = w.copy(yes = yes, here = yes == Yes.YES, next = 0, step = Step.IDLE, round = 0, naps = 0, napped = 0)
        put(x); tell(x)
        after { e.emit(Event.Planned) }
    }

    /** May this person wake me without asking each time? Turning it off also ends what was agreed because of it. */
    suspend fun always(chat: String, on: Boolean) = e.tx {
        if (on) put(Kv(ALWAYS + chat, byteArrayOf(1))) else dropKv(ALWAYS + chat)
        if (!on) wakesOf(chat).filter { !it.gone && it.sleeper == e.need().id && it.maker != it.sleeper && it.yes == Yes.YES }.forEach { agreeTo(it, Yes.NO) }
    }
    fun alwaysFlow(chat: String) = e.dao.kvFlow(ALWAYS + chat)

    // ---- the morning, on the phone that rings. [now] is always the clock of the phone.

    /** Works out when each one rings next. After every change, a restart, an update, and when the clock or the zone changed. */
    suspend fun plan(now: Long, zone: ZoneId = ZoneId.systemDefault()) = e.tx {
        val me = e.me.value?.id ?: return@tx
        for (w in liveWakes()) {
            if (!rings(w, me)) { if (w.next != 0L || w.step != Step.IDLE) put(w.copy(next = 0, step = Step.IDLE)); continue }
            if (w.step != Step.IDLE) { // in the middle of a morning: it goes on, but not for longer than any morning lasts, whatever was done to the clock
                if (w.next > now + LONGEST) put(w.copy(next = now + 1_000))
                continue
            }
            val due = w.slot.takeIf { w.next in 1..now && it > w.rang && fits(w, it) && Nudges.instant(it, zone) <= now }
            val s = due ?: upcoming(w, now, zone)
            val next = s?.let { Nudges.instant(it, zone) } ?: 0
            if (next != w.next || (s ?: 0) != w.slot) put(w.copy(next = next, slot = s ?: 0))
        }
    }

    private fun fits(w: WakeUp, slot: Long) = Nudges.next(w.repeat, w.days, w.start, 0, listOf(w.minute), slot - 1) == slot
    private fun upcoming(w: WakeUp, now: Long, zone: ZoneId): Long? {
        val z = Instant.ofEpochMilli(now).atZone(zone)
        var s = maxOf(w.rang, Nudges.slot(z.toLocalDate().toEpochDay() - 1, z.hour * 60 + z.minute))
        while (true) { s = Nudges.next(w.repeat, w.days, w.start, 0, listOf(w.minute), s) ?: return null; if (Nudges.instant(s, zone) > now) return s }
    }

    /** Whether this phone rings for [w] at all: agreed here, and the two are still connected. */
    internal fun Tx.rings(w: WakeUp, me: String): Boolean = !w.gone && w.here && w.yes == Yes.YES && w.sleeper == me && (w.maker == me || contact(w.maker)?.bond == Bond.FRIEND)

    /** What is to be rung this moment. What is too late or has rung often enough is closed here and is not among them. */
    suspend fun due(now: Long, zone: ZoneId = ZoneId.systemDefault()): List<WakeUp> = e.tx {
        val me = e.me.value?.id ?: return@tx emptyList()
        val out = ArrayList<WakeUp>()
        for (w in liveWakes()) {
            if (w.next !in 1..now || !rings(w, me)) continue
            when {
                w.step == Step.IDLE && now - w.next > LATE -> close(w, Woken.OFF, now, zone) // the phone was off
                w.step != Step.IDLE && now - w.next > LATE -> close(w, Woken.MISSED, now, zone)
                w.round >= ROUNDS -> close(w, Woken.MISSED, now, zone)
                else -> out += w
            }
        }
        out
    }

    /** It begins to ring. The next round is set at once: should the app be ended while it rings, the alarm still comes back. */
    suspend fun ringing(id: String, now: Long): WakeUp? = e.tx {
        val w = wake(id)?.takeIf { rings(it, e.need().id) && it.next in 1..now && it.round < ROUNDS } ?: return@tx null
        val x = w.copy(step = Step.RINGS, round = w.round + 1, rang = maxOf(w.rang, w.slot), next = now + RING + PAUSE, state = Woken.RINGS, stateAt = now)
        put(x); if (w.round == 0) tell(x)
        after { e.emit(Event.Planned) }
        x
    }

    /** Accepted, and now asked "Are you awake?". Who falls asleep over it is rung again. */
    suspend fun accepted(id: String, now: Long, talk: Long = 0) = step(id) { it.copy(step = Step.ASKS, next = now + ANSWER + talk.coerceIn(0, 120_000), state = Woken.ANSWERED, stateAt = now) }

    /** Again in so many [minutes]. False: that was often enough for one morning; nothing has changed. */
    suspend fun nap(id: String, minutes: Int, now: Long): Boolean = e.tx {
        val w = wake(id)?.takeIf { it.step != Step.IDLE } ?: return@tx false
        if (minutes !in 1..MOST_NAP || w.naps >= NAPS || w.napped + minutes > MOST_NAP) return@tx false
        val x = w.copy(step = Step.NAPS, round = 0, naps = w.naps + 1, napped = w.napped + minutes, next = now + minutes * 60_000L, state = Woken.LATER, stateAt = now)
        put(x); tell(x)
        after { e.emit(Event.Planned) }
        true
    }

    suspend fun awake(id: String, now: Long, zone: ZoneId = ZoneId.systemDefault()) = e.tx { wake(id)?.takeIf { it.step != Step.IDLE }?.let { close(it, Woken.AWAKE, now, zone) } }
    /** Not today. */
    suspend fun skip(id: String, now: Long, zone: ZoneId = ZoneId.systemDefault()) = e.tx { wake(id)?.takeIf { it.step != Step.IDLE }?.let { close(it, Woken.SKIPPED, now, zone) } }

    private suspend fun step(id: String, change: (WakeUp) -> WakeUp) = e.tx {
        val w = wake(id)?.takeIf { it.step != Step.IDLE } ?: return@tx
        val x = change(w); put(x); tell(x)
        after { e.emit(Event.Planned) }
    }

    /** The morning is over, one way or the other; the next one is worked out. */
    private fun Tx.close(w: WakeUp, how: Int, now: Long, zone: ZoneId) {
        val done = w.copy(step = Step.IDLE, rang = maxOf(w.rang, w.slot), round = 0, naps = 0, napped = 0, state = how, stateAt = now)
        val s = upcoming(done, now, zone)
        val x = done.copy(next = s?.let { Nudges.instant(it, zone) } ?: 0, slot = s ?: 0, stateSlot = w.slot, steps = 0)
        put(x); tell(x)
        after { e.emit(Event.Planned) }
    }

    // ---- the morning list

    /** One thing of the morning list is done or not. The one who asked sees it only while [share] is on. */
    suspend fun tick(id: String, thing: Int, on: Boolean) = e.tx {
        val w = wake(id) ?: return@tx
        if (thing !in 0 until THINGS || w.sleeper != e.need().id) return@tx
        val x = w.copy(steps = if (on) w.steps or (1 shl thing) else w.steps and (1 shl thing).inv())
        put(x); if (x.shares) tell(x)
    }
    suspend fun share(id: String, on: Boolean) = e.tx { wake(id)?.takeIf { it.sleeper == e.need().id }?.let { val x = it.copy(shares = on); put(x); tell(x) } }

    // ---- between the two phones

    /** Whether this phone can ring as it should; when that changes, whoever counts on it hears it. */
    suspend fun able(flags: Int) = e.tx {
        val was = kv(FLAGS)?.decodeToString()?.toIntOrNull() ?: 0
        if (was == flags) return@tx
        put(Kv(FLAGS, "$flags".encodeToByteArray()))
        val me = e.me.value?.id ?: return@tx
        liveWakes().filter { rings(it, me) && it.maker != me }.forEach { tell(it) }
    }

    private fun Tx.tell(w: WakeUp) {
        refresh(w.chat)
        if (w.maker == w.sleeper || w.sleeper != e.need().id) return
        val c = chat(w.chat)?.takeIf { !it.left } ?: return
        val zone = ZoneId.systemDefault(); val flags = kv(FLAGS)?.decodeToString()?.toIntOrNull() ?: 0
        val ahead = e.now() - System.currentTimeMillis()
        // Each word is newer than the last one, also within one millisecond and when the clock is set back: the other phone leaves out what is not.
        val said = maxOf(e.now(), w.said + 1); if (wake(w.id) != null) put(w.copy(said = said))
        with(e.chats) { say(c, WakeMark(w.id, w.at, w.yes, w.state, w.stateAt.let { if (it > 0) it + ahead else 0 }, if (w.step == Step.NAPS) w.next + ahead else 0, flags, zone.id, zone.rules.getOffset(Instant.now()).totalSeconds / 60, if (w.shares) w.steps else 0, w.shares, said)) }
    }

    /** The line of a plan in its chat has the name of the plan. Another app could send any name: only a line that belongs to it is changed. */
    private fun Tx.line(id: String) = message(id)?.takeIf { it.kind == MessageKind.WAKE && it.extra == id && !it.deleted }
    internal fun WakeUp.state() = WakeState(id, minute, repeat, days, start, kind, text, voice, at, gone)
    private fun row(chat: String, maker: String, sleeper: String, b: WakeState, old: WakeUp?) = (old ?: WakeUp(b.id, chat, maker, sleeper, made = e.now()))
        .copy(minute = b.minute, repeat = b.repeat, days = b.days, start = b.start, kind = b.kind, text = b.text, voice = b.voice, at = b.at, gone = b.gone)
    private fun sameTime(a: WakeUp, b: WakeUp) = a.minute == b.minute && a.repeat == b.repeat && a.days == b.days && a.start == b.start

    /** A plan has come. True: it is new here, and the chat shows it. [from] me: my other phone made or changed it. */
    internal fun Tx.came(chat: String, from: String, b: WakeState): Boolean {
        val c = chat(chat) ?: return false
        val me = e.need().id
        if (c.kind == ChatKind.GROUP || b.minute !in 0 until 1440 || b.start !in Together.DAYS || b.kind !in WakeKind.ALL) return false
        if (b.repeat != Repeat.ONCE && b.repeat != Repeat.DAILY && (b.repeat != Repeat.WEEKDAYS || b.days and 0x7f == 0)) return false
        if (from != me && contact(from)?.bond != Bond.FRIEND) return false
        val old = wake(b.id)
        if (old != null && (old.chat != chat || old.maker != from || old.at >= b.at || old.gone)) return false
        if (old == null && (b.gone || wakesOf(chat).count { !it.gone && it.maker == from && !over(it) } >= MOST)) return false
        val own = c.kind == ChatKind.SELF
        var w = row(chat, from, if (own || from != me) me else chat, b.copy(text = b.text.take(TEXT), voice = b.voice.take(64), days = b.days and 0x7f), old)
        if (own) w = w.copy(yes = Yes.YES) // it rings on the phone where it was set
        else if (w.sleeper == me && !w.gone) {
            // Another time is another promise. It has to be agreed to anew, unless this person may always.
            val may = kv(ALWAYS + chat) != null
            if (old == null || !sameTime(old, w)) w = w.copy(yes = if (may) Yes.YES else Yes.OPEN, here = may, next = 0, slot = 0, step = Step.IDLE, round = 0, naps = 0, napped = 0)
        }
        if (w.gone) w = w.copy(next = 0, step = Step.IDLE)
        put(w)
        if (old != null) line(w.id)?.let { update(it.copy(body = w.text)) }
        if (w.sleeper == me && !w.gone) tell(w)
        refresh(chat)
        after { e.emit(Event.Planned) }
        return old == null
    }

    /** What the other phone says about a plan. */
    internal fun Tx.mark(chat: String, from: String, b: WakeMark) {
        val w = wake(b.id)?.takeIf { it.chat == chat && it.sleeper == from } ?: return
        if (b.said <= w.said) return // an older word, overtaken on the way
        val me = e.need().id
        if (from == me) { // agreed or refused on my other phone: that one rings now, not this one
            put(w.copy(yes = b.yes, here = false, next = 0, step = Step.IDLE, said = b.said, state = b.state, stateAt = b.stateAt)); refresh(chat); after { e.emit(Event.Planned) }; return
        }
        // Said about an older plan: an agreement to another time is none to this one.
        val yes = if (b.seen < w.at && b.yes == Yes.YES && w.yes == Yes.OPEN) Yes.OPEN else b.yes.coerceIn(Yes.OPEN, Yes.NO)
        put(w.copy(yes = yes, state = b.state, stateAt = b.stateAt, until = b.until, flags = b.flags, zone = b.zone.take(60), offset = b.offset, steps = b.steps, shares = b.shares, said = b.said))
        refresh(chat)
        val news = b.state != w.state || b.stateAt != w.stateAt || yes != w.yes
        if (news && (yes != w.yes && yes != Yes.OPEN || b.state in Woken.NEWS)) after { e.emit(Event.Woke(b.id)) }
    }

    /** The chat goes from this phone: whoever counts on being heard is told. */
    internal fun Tx.leave(chat: String) {
        val me = e.me.value?.id ?: return
        wakesOf(chat).filter { !it.gone }.forEach { w -> if (w.sleeper == me && w.yes == Yes.YES && w.maker != me) tell(w.copy(yes = Yes.NO, step = Step.IDLE)) else if (w.maker == me && w.sleeper != me) chat(w.chat)?.takeIf { !it.left }?.let { with(e.chats) { say(it, w.state().copy(at = maxOf(e.now(), w.at + 1), gone = true)) } } }
        dropWakesOf(chat); dropKv(ALWAYS + chat)
    }

    companion object {
        const val TEXT = 200
        /** Wake-ups one person may have waiting for another. */
        const val MOST = 10
        /** So long it rings, and so long it is quiet before the next round. */
        const val RING = 60_000L; const val PAUSE = 120_000L
        const val ROUNDS = 3
        /** The time to answer after accepting. */
        const val ANSWER = 180_000L
        const val NAPS = 5; const val MOST_NAP = 60
        /** Later than this nobody is woken any more: the phone was off, and it is said instead. */
        const val LATE = 30 * 60_000L
        private const val LONGEST = 2 * 3_600_000L
        /** The things of the morning list: water, teeth, freshening up, breakfast, leaving home. */
        const val THINGS = 5
        internal const val ALWAYS = "wakesFrom/"
        private const val FLAGS = "wakeFlags"
        /** A single one that has had its morning. */
        fun over(w: WakeUp) = w.gone || w.repeat == Repeat.ONCE && w.stateSlot != 0L && w.step == Step.IDLE || w.repeat == Repeat.ONCE && w.state in Woken.ENDS && w.step == Step.IDLE
    }
}

object WakeKind { const val CALL = 0; const val GENTLE = 1; const val VOICE = 2; const val WORDS = 3; val ALL = 0..3 }
object Yes { const val OPEN = 0; const val YES = 1; const val NO = 2 }
/** Where the morning stands on the phone that rings. */
object Step { const val IDLE = 0; const val RINGS = 1; const val ASKS = 2; const val NAPS = 3 }
/** What came of it, as the one who asked hears it. */
object Woken {
    const val NONE = 0; const val RINGS = 1; const val ANSWERED = 2; const val LATER = 3; const val AWAKE = 4; const val SKIPPED = 5; const val MISSED = 6; const val OFF = 7
    val ENDS = setOf(AWAKE, SKIPPED, MISSED, OFF); val NEWS = ENDS
}
/** What keeps a phone from ringing as it should. */
object Unable { const val ALARM = 1; const val NOTICE = 2; const val SCREEN = 4; const val BATTERY = 8; const val QUIET = 16 }
