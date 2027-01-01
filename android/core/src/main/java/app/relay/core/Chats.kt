package app.relay.core

import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.builtins.ListSerializer

/** Somebody ([who]) reacted to the own message [guid], and nobody has seen it on this phone yet. [at]: when it came here; [sent]: when the message was written. */
data class Unseen(val chat: String, val guid: String, val who: String, val emoji: String, val at: Long, val sent: Long = 0)

/** Everything a person does with chats, people, groups, stories and lists. */
class Chats internal constructor(private val e: Engine) {

    // ---- building blocks, used inside transactions

    internal fun Tx.ensure(id: String): Chat = chat(id) ?: Chat(id, if (id == e.need().id) ChatKind.SELF else ChatKind.DIRECT, lastAt = e.now(), timer = if (id == e.need().id) 0 else e.settings.value.timer).also { // what one keeps for oneself does not vanish because new chats do
        put(it)
        if (id == e.need().id && contact(id) == null) put(Contact(id, e.need().name, e.need().handle, bond = Bond.ME))
    }

    /** Something new came in a chat of two that was deleted here: it is in the list again, as a new one. [timer]: what the other side writes with disappears after this time, so what is written back does too. */
    internal fun Tx.again(id: String, timer: Int? = null) {
        if (chat(id) != null) return
        val c = ensure(id)
        if (timer != null && timer != c.timer) put(c.copy(timer = timer))
    }

    /** A 1:1 that has just begun (the caller knows). A timer this phone sets for every new chat is told to the other side, so both follow it. */
    internal fun Tx.begin(id: String) {
        val c = chat(id) ?: return
        if (c.kind != ChatKind.DIRECT || c.timer <= 0) return
        val guid = newId()
        notice(id, Notice("timer", listOf(e.need().id), c.timer.toString()), guid)
        say(c, Timer(c.timer, default = true), guid)
    }

    /**
     * [news]: it matters as much as a message, so it is counted and told like one. Every other line is never unread.
     * What is read on one phone is read on the other up to a time: news carries the time the service got it, which is the same on both.
     */
    internal fun Tx.notice(chat: String, n: Notice, guid: String = newId(), at: Long = e.now(), news: Boolean = false) {
        val x = Message(guid = "n-$guid", chat = chat, sender = n.who.firstOrNull() ?: e.need().id, mine = false, at = at, kind = MessageKind.NOTICE,
            extra = json.encodeToString(Notice.serializer(), n), state = SendState.READ, read = !news)
        val new = add(x) >= 0
        refresh(chat)
        if (news && new) after { e.emit(Event.Incoming(x, false)); if (e.shows(chat)) readSoon(chat) }
    }

    /** Everybody who gets what is written in this chat, without this account itself. */
    private fun Tx.audience(chat: Chat): List<String> = when (chat.kind) {
        ChatKind.DIRECT -> listOf(chat.id)
        ChatKind.GROUP -> members(chat.id).filter { it != e.need().id }
        else -> emptyList()
    }

    /** Queues content for a chat, with a copy for this person's other phones. */
    internal fun Tx.say(chat: Chat, body: Content, guid: String = newId(), shows: Boolean = false, ready: Boolean = true, wire: String = guid) {
        val to = audience(chat)
        with(e) { post(body, to, guid, chat.id.takeIf { chat.kind == ChatKind.GROUP }, chat.id, shows, ready = ready, wire = wire) }
    }

    internal fun Tx.writable(id: String): Chat {
        val c = ensure(id)
        check(!c.left) { "left" }
        check(c.kind != ChatKind.DIRECT || contact(id)?.bond == Bond.FRIEND) { "not_connected" }
        return c
    }

    /** Where this person may write something new: in a group where only admins write, only admins. */
    internal fun Tx.speakable(id: String): Chat = writable(id).also { c -> check(!quietFor(c, e.need().id)) { "admins_write" } }

    /** Whether [who] may not write in [c] at the moment. */
    internal fun Tx.quietFor(c: Chat, who: String) = c.kind == ChatKind.GROUP && Everyone.quiet(c.everyone) && member(c.id, who)?.admin != true
    /** Whether something of [who] that the service took at [at] came after the news that only admins write. What came before it counts. */
    internal fun Tx.silenced(c: Chat, who: String, at: Long) = quietFor(c, who) && at >= (kv(QUIET_AT + c.id)?.decodeToString()?.toLongOrNull() ?: 0)

    private fun Tx.show(c: Chat, guid: String, kind: Int, body: String, extra: String = "", reply: String = "", forwarded: Int = 0, timer: Int = c.timer) {
        add(Message(guid = guid, chat = c.id, sender = e.need().id, mine = true, at = e.now(), kind = kind, body = body, extra = extra, reply = reply, forwarded = forwarded, timer = timer))
        // The draft stays: what is being written in the box is the composer's to clear, not a forward's, a shared file's or a planned message's.
        if (c.archived || c.markedUnread) put(c.copy(archived = false, markedUnread = false))
        refresh(c.id)
    }

    /** The files of a message leave this phone, and the service as far as this phone is concerned; with [everywhere], for everybody. */
    private fun Tx.forget(guid: String, everywhere: Boolean = false) {
        files(guid).forEach { f ->
            after { e.files.drop(f.path) }
            if (everywhere || f.state != FileState.READY) with(e.media) { letGo(f.blob, everywhere) }
        }
        dropFiles(guid)
    }

    internal fun Tx.erase(guid: String) {
        val t = e.now()
        val m = message(guid)
        if ((m?.at ?: 0) > t - Engine.HOUR) erased(guid, t)
        if (m?.mine == true) unfelt(m)
        forget(guid)
        dropReactions(guid); dropReceipts(guid); dropOldText(guid); dropBallots(guid); dropOutboxOf(guid); dropSent(guid); dropMessage(guid); dropKv(Engine.WHY + guid); dropKv(HEARD + guid); dropTracesOfMessage(guid)
        with(e.plays) { drop(m) }; with(e.threads) { drop(m, false) }; with(AtlasGuesses) { dropAtlas(m) }
        unremind(guid)
    }

    /** A phone that was linked a moment ago is told once more what was on its way meanwhile: what a person took away since does not come back with it, see [Inbox]. Forgotten after a day. */
    private fun Tx.erased(what: String, at: Long) = put(Kv(ERASED + what, at.toString().encodeToByteArray()))
    internal fun Tx.erasedAt(what: String): Long = kv(ERASED + what)?.decodeToString()?.toLongOrNull() ?: 0

    /** A reminder never outlives its message, nor keeps its words. */
    private fun Tx.unremind(guid: String) { if (dropRemindersOfMessage(guid) > 0) after { e.emit(Event.Planned) } }

    /** "This message was deleted": the place stays, the content goes. */
    internal fun Tx.tombstone(m: Message) {
        forget(m.guid, m.mine)
        if (m.mine) unfelt(m)
        dropReactions(m.guid); dropOldText(m.guid); dropBallots(m.guid); dropSent(m.guid); dropKv(HEARD + m.guid); dropTracesOfMessage(m.guid)
        with(e.plays) { drop(m) }; with(e.threads) { drop(m, true) }; with(AtlasGuesses) { dropAtlas(m) }
        update(m.copy(body = "", extra = "", reply = "", deleted = true, starred = false, pinned = 0, pinUntil = 0, read = true, kind = MessageKind.TEXT))
        unremind(m.guid)
        refresh(m.chat)
    }

    /** The people a draft names, kept with its words, so that "@Name" still reaches them after the app was ended. */
    suspend fun keepNames(chat: String, named: String) = e.tx { if (named.isEmpty()) dropKv(NAMES + chat) else put(Kv(NAMES + chat, named.encodeToByteArray())) }
    fun Tx.namesOf(chat: String): String = kv(NAMES + chat)?.decodeToString().orEmpty()

    internal fun Tx.eraseChat(id: String, whole: Boolean) {
        guids(id).forEach { erase(it) }
        laterOf(id).forEach { dropLater(it.guid); erase(it.guid) }
        dropTracesOf(id); with(e.threads) { leave(id) }
        if (whole) {
            with(e.wakes) { leave(id) }; with(e.nears) { leave(id) }; with(e.sos) { leave(id) }; with(e.listens) { forgetRoom(id) }; with(e.plays) { leave(id) }; with(AtlasGuesses) { leaveAtlas(id) }
            dropMembers(id); dropItems(id); dropLists(id); dropSeenOf(id); with(e.together) { forget(id) }; dropNudgesOf(id); dropCallsOf(id); dropRemindersOf(id); dropParked(id); dropFoldersOf(id); dropKv(NAMES + id); dropKv(KNOWN + id); dropKvStarting("$OLD$id/")
            after { e.emit(Event.Planned) }
            dropChat(id)
        } else refresh(id)
        erased(id, e.now())
        after { e.emit(Event.Quiet(id, seen = true)); e.emit(Event.Emptied(id)) }
    }

    internal fun Tx.eraseStory(guid: String) {
        forget(guid, story(guid)?.who == e.need().id)
        dropOutboxOf(guid); dropSent(guid); dropViewers(guid); dropStory(guid); dropKv(OnePerson.KEY + guid)
    }

    // ---- messages

    suspend fun send(
        chat: String, text: String, files: List<FileRow> = emptyList(), reply: Message? = null, mentions: List<Mention> = emptyList(),
        link: LinkCard? = null, forwarded: Int = 0, walk: WalkCard? = null, memory: Memory? = null, world: WorldCard? = null,
    ): String = e.tx {
        fits(text, files)
        val c = speakable(chat)
        everyone(c, mentions)
        val guid = newId()
        files.forEach { add(it.copy(id = 0, message = guid, state = FileState.READY)) }
        deliver(c, guid, text, files, quote(reply), Extra(mentions, link, walk, memory, world = world), forwarded)
        guid
    }

    /** Words alone, inside a step that writes more than this, see [Soses]. */
    internal fun Tx.write(chat: String, text: String, memory: Memory): String = newId().also { deliver(speakable(chat), it, text, emptyList(), null, Extra(memory = memory)) }

    /** Whether this person may name everybody in [c] at once. */
    internal fun Tx.mayNameAll(c: Chat, who: String) = c.kind == ChatKind.GROUP && (Everyone.naming(c.everyone) != Everyone.ADMINS || member(c.id, who)?.admin == true)
    private fun Tx.everyone(c: Chat, mentions: List<Mention>) = check(mentions.none { it.who == Everyone.WHO } || mayNameAll(c, e.need().id)) { "admin_only" }

    private fun fits(text: String, files: List<FileRow>) {
        require(text.isNotBlank() || files.isNotEmpty()) { "empty" }
        require(text.length <= MAX_TEXT) { "too_long" }
    }

    /** Read again: a message that was deleted or ran out while the answer was being written is not quoted any more. */
    // A status is no message: it is quoted as it was.
    private fun Tx.quote(was: Message?) = was?.let { w -> message(w.guid)?.takeIf { !it.deleted } ?: w.takeIf { message(w.guid) == null && story(w.guid) != null } }?.let { val f = if (it.play() != null) null else files(it.guid).firstOrNull(); Quote(it.guid, it.sender, it.body.take(140), f?.kind ?: -1, f?.takeIf { x -> !x.once && (x.kind == FileKind.IMAGE || x.kind == FileKind.VIDEO) }?.thumb?.b64().orEmpty(), story(it.guid) != null) }
    private fun Extra.text() = if (bare) "" else json.encodeToString(Extra.serializer(), this)

    /** The attachments are in the database already. */
    internal fun Tx.deliver(c: Chat, guid: String, text: String, files: List<FileRow>, quote: Quote?, extra: Extra, forwarded: Int = 0) {
        val timer = if (extra.stays) 0 else c.timer // the journal of a list stays, also where messages disappear
        show(c, guid, MessageKind.TEXT, text, extra.text(), quote.text(), forwarded, timer)
        if (c.kind == ChatKind.DIRECT) with(e.nears) { spoke(c.id, true) }
        val local = c.kind == ChatKind.SELF && devices(e.need().id).isEmpty() // a note to oneself on the only phone goes nowhere
        say(c, Text(text, files.map { it.ref() }, quote, extra.mentions, extra.link, forwarded, timer, walk = extra.walk, memory = extra.memory, play = extra.play, world = extra.world), guid, shows = true, ready = files.isEmpty() || local)
        if (files.isNotEmpty()) after { e.media.resume() }
    }

    // ---- stickers

    /** Keeps a copy of a sticker, so it stays when the message goes. */
    suspend fun keepSticker(f: FileRow) {
        if (f.hash.isNotEmpty() && e.tx { onShelf(f.hash) } > 0) return // kept already: once is enough
        val own = if (f.message.isEmpty()) f else e.media.copy(f)
        e.tx { add(own.copy(id = 0, message = SHELF, name = f.hash.ifEmpty { f.name }, state = FileState.READY)) }
    }

    suspend fun dropSticker(f: FileRow) = e.tx { dropFile(f.id); after { e.files.drop(f.path) } }

    /** [told]: what it says of itself on the way ([StickerName]); the name in the shelf is only for the shelf. */
    suspend fun sendSticker(chat: String, f: FileRow, reply: Message? = null, told: String = "") = send(chat, "", listOf(e.media.copy(f).copy(name = told)), reply)

    // ---- messages that wait for their time

    suspend fun schedule(chat: String, at: Long, text: String, files: List<FileRow> = emptyList(), reply: Message? = null, mentions: List<Mention> = emptyList(), link: LinkCard? = null): String = e.tx {
        fits(text, files)
        require(at > e.now()) { "past" }
        val c = speakable(chat)
        everyone(c, mentions)
        val guid = newId()
        files.forEach { add(it.copy(id = 0, message = guid, state = FileState.READY)) }
        put(Later(guid, chat, at, text, Extra(mentions, link).text(), quote(reply).text(), e.now()))
        if (c.draft.isNotEmpty()) put(c.copy(draft = ""))
        planned()
        guid
    }

    private fun Tx.planned() = after { e.upkeep(); e.emit(Event.Planned) }

    suspend fun reschedule(guid: String, at: Long) = e.tx {
        require(at > e.now()) { "past" }
        val l = later(guid) ?: error("already_sent") // it went out while the time was being chosen
        put(l.copy(at = at, failed = ""))
        planned()
    }

    suspend fun rewriteLater(guid: String, text: String) = e.tx {
        val l = later(guid) ?: error("already_sent")
        fits(text, files(guid))
        // Who it names stays named where the name is still in the words; a link card goes with its link.
        val old = if (l.extra.isEmpty()) Extra() else json.decodeFromString(Extra.serializer(), l.extra)
        val kept = old.mentions.mapNotNull { m -> l.body.takeIf { m.from >= 0 && m.from < m.to && m.to <= it.length }?.substring(m.from, m.to)?.let { tag -> text.indexOf(tag).takeIf { it >= 0 }?.let { Mention(m.who, it, it + tag.length) } } }
        put(l.copy(body = text, extra = old.edited(text, kept)))
        planned()
    }

    suspend fun sendLaterNow(guid: String) = e.tx { later(guid)?.let { release(it) }; planned() }

    suspend fun cancelLater(guid: String) = e.tx {
        later(guid) ?: return@tx
        dropLater(guid)
        erase(guid)
        planned()
    }

    private fun Tx.release(l: Later) {
        val c = speakable(l.chat)
        dropLater(l.guid)
        val extra = if (l.extra.isEmpty()) Extra() else json.decodeFromString(Extra.serializer(), l.extra)
        deliver(c, l.guid, l.body, files(l.guid), if (l.reply.isEmpty()) null else json.decodeFromString(Quote.serializer(), l.reply), extra)
    }

    /** Sends what is due. One that cannot go, because the person left meanwhile, stays with the reason and does not stop the others. */
    internal fun Tx.releaseDue(now: Long) {
        sweep(now)
        // Without a connection it waits here, where the twelve hours still count, rather than in the outbox for days.
        val online = e.online.value == Online.ON
        val due = dueLater(now) + if (online) laterFailed(OFFLINE) else emptyList()
        fun stop(l: Later, why: String) { val x = l.copy(failed = why); put(x); after { e.emit(Event.Stuck(x)) } }
        due.forEach { l ->
            if (now - l.at > TOO_LATE) stop(l, "late") // the phone was off; "good morning" two days later is for the person to decide
            else if (!online) { if (l.failed != OFFLINE) put(l.copy(failed = OFFLINE)) }
            else try { release(l) } catch (x: IllegalStateException) { stop(l, x.message ?: "failed") }
        }
        if (due.isNotEmpty()) after { e.emit(Event.Planned) }
    }

    /** Sends a message again that did not go. When nothing of it waits to go any more, it is made anew from what is shown. */
    suspend fun retry(guid: String) = e.tx {
        val m = message(guid)?.takeIf { it.mine && !it.deleted } ?: return@tx
        val row = outboxOf(guid)
        // Without its photo or file it would arrive empty: it is said instead.
        val files = files(guid)
        check(row?.ready == true || files.all { it.path != null && e.files.file(it.path).exists() }) { "files_gone" }
        dropKv(Engine.WHY + guid)
        e.noPause()
        if (row != null) update(row.copy(tries = 0, nextAt = 0))
        else if (m.kind == MessageKind.TEXT) {
            val c = speakable(m.chat)
            files.forEach { update(it.copy(blob = "")) } // what the service kept is gone after its days: up again
            val x = if (m.extra.isEmpty()) Extra() else json.decodeFromString(Extra.serializer(), m.extra)
            val q = if (m.reply.isEmpty()) null else json.decodeFromString(Quote.serializer(), m.reply)
            say(c, Text(m.body, files.map { it.copy(blob = "").ref() }, q, x.mentions, x.link, m.forwarded, if (x.stays) 0 else c.timer, walk = x.walk, memory = x.memory, play = x.play, world = x.world), guid, shows = true, ready = files.isEmpty(), wire = freshWire(guid))
        } else {
            // A place, a poll, a card, a date, a game: what is shown is what was sent. Of a list, what it is now; its lines went by themselves.
            val b = if (m.kind == MessageKind.LIST) list(m.extra)?.let { ListState(it.id, it.title, it.at, it.gone, it.kind) } else if (m.kind == MessageKind.WAKE) wake(m.extra)?.let { w -> with(e.wakes) { state(w) } } else runCatching { json.decodeFromString(Content.serializer(), m.extra) }.getOrNull()
            say(speakable(m.chat), checkNotNull(b) { "gone" }, guid, shows = true, wire = freshWire(guid))
        }
        update(m.copy(state = SendState.WAITING))
        refresh(m.chat)
        after { e.wakeSender(); e.media.resume() }
    }

    /**
     * The name under which a message goes out once more. What the service has taken under a name it takes for a repeat within the hour,
     * and hands it to nobody; the marks say to a phone that it is the same message.
     */
    private fun Tx.freshWire(guid: String) = generateSequence(guid) { "$it~" }.first { sent(it) == null }

    /** Why a message did not go, or still waits: one of the WHY_ words of [Engine], or null. */
    fun why(guid: String) = e.dao.kvFlow(Engine.WHY + guid).map { it?.decodeToString() }

    /** The chat with oneself, made when it is first opened. */
    fun Tx.notes(): Chat = ensure(e.need().id)

    /** Words that others have read are changed for a day; a note to oneself always. */
    fun mayEdit(m: Message) = m.chat == e.me.value?.id || e.now() - m.at <= EDIT_TIME

    suspend fun edit(m: Message, text: String, mentions: List<Mention> = emptyList()) = e.tx {
        // Said, never silent: the composer gives the words back when this fails.
        val now = message(m.guid)?.takeIf { !it.deleted } ?: error("gone")
        if (!now.mine || now.kind != MessageKind.TEXT || now.body == text || now.play() != null || now.thread() != null) return@tx // a question that is sealed stays as it was asked
        require(text.isNotBlank()) { "empty" }
        require(text.length <= MAX_TEXT) { "too_long" }
        check(mayEdit(now)) { "too_late" }
        val old = if (now.extra.isEmpty()) Extra() else json.decodeFromString(Extra.serializer(), now.extra)
        val c = writable(now.chat)
        everyone(c, mentions)
        // Its photo is still on the way up, or it waits for the network: nobody has it yet, so it goes with the new words at once. The
        // change sent on its own would overtake it, and the others would never see it.
        val row = outboxOf(now.guid)
        if (row != null && (!row.ready || with(e) { stillHere(now) })) {
            val p = json.decodeFromString(Packet.serializer(), row.packet)
            val extra = old.edited(text, mentions)
            val x = if (extra.isEmpty()) Extra() else json.decodeFromString(Extra.serializer(), extra)
            (p.body as? Text)?.let { update(row.copy(packet = json.encodeToString(Packet.serializer(), p.copy(body = it.copy(text = text, mentions = x.mentions, link = x.link))))) }
            update(now.copy(body = text, extra = extra))
            return@tx
        }
        add(OldText(message = now.guid, body = now.body, at = maxOf(now.edited, now.at)))
        update(now.copy(body = text, edited = e.now(), extra = old.edited(text, mentions)))
        say(c, EditText(now.guid, text, mentions))
    }

    /**
     * Deletes for everybody, or for this person only. "For me" can be taken back for [UNDO] milliseconds with [undoDelete];
     * only then the messages leave this phone and the person's other phones.
     */
    suspend fun delete(all: List<Message>, everywhere: Boolean) = e.tx {
        val mine = ArrayList<String>()
        for (m in all.mapNotNull { message(it.guid) }) {
            val c = chat(m.chat) ?: continue
            val may = m.mine || c.kind == ChatKind.GROUP && member(c.id, e.need().id)?.admin == true
            val unsent = m.mine && with(e) { stillHere(m) }
            if (everywhere && may && !m.deleted && !unsent) {
                writable(c.id) // whoever left, or is connected no more, reaches nobody: said, instead of a message that only looks deleted here
                dropOutboxOf(m.guid)
                tombstone(m)
                say(c, Delete(m.guid))
            } else if (everywhere) {
                erase(m.guid)
            } else mine += m.guid
        }
        if (mine.isNotEmpty()) {
            away(mine, e.now())
            after { e.scope.launch { delay(UNDO + 200); e.tx { sweep(e.now()) } } }
        }
        all.map { it.chat }.distinct().forEach { refresh(it) }
        after { all.map { it.chat }.distinct().forEach { e.emit(Event.Quiet(it)) } }
    }

    /** Brings back what was just deleted for this person, if it is still here. */
    suspend fun undoDelete(all: List<Message>) = e.tx {
        val guids = all.map { it.guid }
        away(guids, 0)
        chatsOf(guids).forEach { refresh(it) }
    }

    /** What was deleted for me and not taken back leaves for good, here and on the person's other phones. Pins that ended go too. */
    private fun Tx.sweep(now: Long) {
        val gone = goneAway(now - UNDO)
        if (gone.isNotEmpty()) {
            val chats = chatsOf(gone)
            gone.forEach { erase(it) }
            chats.forEach { refresh(it) }
            gone.chunked(200).forEach { sync(SyncErase(it)) }
        }
        pinsOver(now).forEach { update(it.copy(pinned = 0, pinUntil = 0)) }
    }

    suspend fun react(m: Message, emoji: String?) = e.tx {
        if (message(m.guid)?.let { it.deleted || it.away > 0 } != false) return@tx // deleted (also only here) or run out while the sheet was open: nothing to react to
        val c = writable(m.chat)
        if (emoji == null) dropReaction(m.guid, e.need().id) else put(Reaction(m.guid, e.need().id, emoji, e.now()))
        say(c, React(m.guid, emoji))
    }

    // Reactions to own messages that nobody has seen on this phone yet. One small entry each, "felt/chat/message/who", with the moment it came
    // here; what the reaction is stands in its own table. So one that was changed counts once, with its last sign, and one that was taken back is gone.

    /** [who] reacted to [m], a message of this person. The same sign once more is nothing new. */
    internal fun Tx.felt(m: Message, who: String, emoji: String) {
        if (m.mine && reaction(m.guid, who)?.emoji != emoji) put(Kv(feltKey(m.chat, m.guid) + who, e.now().toString().encodeToByteArray()))
    }
    private fun feltKey(chat: String, guid: String) = "$FELT$chat/$guid/"
    /** Taken back, or its message is gone: there is nothing to show any more. */
    internal fun Tx.unfelt(m: Message, who: String) = dropKv(feltKey(m.chat, m.guid) + who)
    private fun Tx.unfelt(m: Message) = feltKey(m.chat, m.guid).let { dropKvBetween(it, past(it)) }
    /** The first key after all that begin with [prefix], which ends in "/". */
    private fun past(prefix: String) = prefix.dropLast(1) + '0'

    /** What in [chat] was reacted to own messages and has not been seen here, in the order in which it came. */
    fun unseen(chat: String): kotlinx.coroutines.flow.Flow<List<Unseen>> = "$FELT$chat/".let { p -> e.dao.kvBetween(p, past(p)).distinctUntilChanged { a, b -> a.map { it.k to it.v.decodeToString() } == b.map { it.k to it.v.decodeToString() } }.map { l -> if (l.isEmpty()) emptyList() else e.tx { l.mapNotNull { k ->
        val (guid, who) = k.k.removePrefix(p).split('/').takeIf { it.size == 2 } ?: return@mapNotNull null
        still(Unseen(chat, guid, who, "", k.v.decodeToString().toLongOrNull() ?: 0))
    }.sortedBy { it.at } } } }
    /** [x] with the sign it has now; null when there is nothing of it any more. */
    private fun Tx.still(x: Unseen): Unseen? = message(x.guid)?.takeIf { it.chat == x.chat && it.mine && !it.deleted && it.away == 0L }?.let { m -> reaction(x.guid, x.who)?.let { x.copy(emoji = it.emoji, sent = m.at) } }

    /** These are shown now, and never again. The answer: those that are really there still. One that changed in this very moment stays for the next time. */
    suspend fun seen(all: List<Unseen>): List<Unseen> = e.tx { all.mapNotNull { x ->
        val key = feltKey(x.chat, x.guid) + x.who
        if (kv(key)?.decodeToString() != x.at.toString()) return@mapNotNull null
        dropKv(key); still(x)
    } }

    /** Pins for everybody in the chat; with [until] the pin ends by itself at that time. */
    suspend fun pin(m: Message, on: Boolean, until: Long = 0) = e.tx {
        val now = message(m.guid)?.takeIf { !it.deleted } ?: return@tx
        val c = writable(m.chat)
        check(c.kind != ChatKind.GROUP || member(c.id, e.need().id)?.admin == true) { "admin_only" }
        require(!on || until == 0L || until > e.now()) { "past" }
        update(now.copy(pinned = if (on) e.now() else 0, pinUntil = if (on) until else 0))
        val guid = newId()
        if (on) notice(c.id, Notice("pinned", listOf(e.need().id), m.guid), guid)
        say(c, Pin(m.guid, on, if (on) until else 0), guid)
        if (on && until > 0) after { unpinAt(until) }
    }

    internal fun unpinAt(until: Long) { e.scope.launch { delay((until - e.now()).coerceAtLeast(0) + 100); e.tx { sweep(e.now()) } } }

    suspend fun star(all: List<Message>, on: Boolean) = e.tx { all.forEach { m -> message(m.guid)?.let { update(it.copy(starred = on)) } }; with(e.mirror) { starred(all.map { it.guid }, on) } }

    /**
     * What forwarding did: [sent] messages per chat; [lost] files that no phone has any more, by [FileKind], and
     * [messages] that went nowhere because nothing of them was left.
     */
    data class Forwarded(val sent: Int, val lost: Map<Int, Int> = emptyMap(), val messages: Int = 0, val refused: Int = 0)

    /**
     * Forwards messages, with their files, to several chats. Files that are not on this phone are fetched first;
     * [getting] tells how many are still on their way. What cannot be had is counted, never sent as if it were there.
     * [words] of one's own go before it as a message of their own, and only where something follows them.
     */
    suspend fun forward(all: List<Message>, to: List<String>, words: String = "", getting: (Int) -> Unit = {}): Forwarded {
        val list = e.tx { all.mapNotNull { message(it.guid) } }.filter { !it.deleted }.sortedBy { it.at } // as they are now: deleted or run out meanwhile, they stay here
        // first everything that has to come from elsewhere, once for all chats
        val wanted = e.tx { list.filter { it.kind == MessageKind.TEXT && it.play() == null }.flatMap { files(it.guid) } }.filter { !it.once && it.state != FileState.READY }
        val lost = HashMap<Int, Int>()
        var left = wanted.size
        if (left > 0) getting(left)
        for (f in wanted) {
            var state = runCatching { e.media.fetch(f.id) }.getOrDefault(FileState.FAILED)
            if (state == FileState.ASKED) state = withTimeoutOrNull(FETCH_WAIT) { // another phone of the chat sends it
                e.dao.fileFlow(f.id).first { it == null || it.state == FileState.READY || it.state == FileState.GONE }?.state ?: FileState.GONE
            } ?: FileState.FAILED
            if (state != FileState.READY) lost[f.kind] = (lost[f.kind] ?: 0) + 1
            getting(--left)
        }
        // Each chat gets copies of its own. Without room for all of them nothing goes, rather than to some of the chats.
        val copies = e.tx { list.filter { it.kind == MessageKind.TEXT && it.play() == null }.flatMap { files(it.guid) } }.filter { it.state == FileState.READY && !it.once }.sumOf { it.size } * to.size
        if (copies > 0 && copies > e.straight.room()) throw java.io.IOException("no_space")
        var sent = 0
        var empty = 0
        var refused = 0
        val own = words.trim().take(MAX_TEXT).takeIf { it.isNotEmpty() && e.tx { list.any { m -> m.kind == MessageKind.PLACE || m.kind == MessageKind.CARD || m.kind == MessageKind.POLL || m.kind == MessageKind.TEXT && (m.body.isNotBlank() || files(m.guid).any { f -> f.state == FileState.READY && !f.once }) } } }
        for (chat in to) try { if (own != null) send(chat, own); for (m in list) {
            if (m.kind == MessageKind.PLACE) { val p = json.decodeFromString(Content.serializer(), m.extra) as Place; sendPlace(chat, p.copy(until = 0)); sent++; continue } // where it was, not a live share
            if (m.kind == MessageKind.CARD) { sendCard(chat, json.decodeFromString(Content.serializer(), m.extra) as PersonCard); sent++; continue }
            if (m.kind == MessageKind.POLL) { val p = json.decodeFromString(Content.serializer(), m.extra) as Poll; sendPoll(chat, p.copy(closed = false, until = if (p.over(e.now())) 0 else p.until)); sent++; continue } // the question anew: who chose what stays where it was asked
            if (m.kind != MessageKind.TEXT) continue
            if (m.play() != null) { send(chat, m.body, forwarded = m.forwarded + 1); sent++; continue } // only what was asked: neither the answer nor its photo
            val files = e.tx { files(m.guid) }.filter { it.state == FileState.READY && !it.once }.map { e.media.copy(it) }
            if (m.body.isBlank() && files.isEmpty()) { if (chat == to.first()) empty++; continue }
            val link = m.extra.ifEmpty { null }?.let { json.decodeFromString(Extra.serializer(), it).link }
            send(chat, m.body, files, link = link, forwarded = m.forwarded + 1)
            sent++
        } } catch (x: IllegalStateException) { refused++ } // left or no longer connected: the other chats still get theirs
        val took = to.size - refused
        return Forwarded(if (took <= 0) 0 else sent / took, lost, empty, refused)
    }

    /** Finds words in all shown chats, or in one; [who] keeps only what that person wrote, also without words. */
    /** The newest [most] matches. */
    suspend fun search(text: String, chat: String? = null, who: String? = null, most: Int = 200): List<Hit> {
        val words = text.split(Regex("[\\s\"*]+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return if (who == null) emptyList() else e.tx { bySender(who, chat) }
        return e.tx { search(words.joinToString(" ") { "\"$it*\"" }, chat, who, most) }
    }

    /** The newest messages that hold any of [words], each at the beginning of a word. */
    suspend fun searchAny(words: Collection<String>, chat: String? = null, most: Int = 300): List<Hit> {
        val all = words.map { w -> w.replace(Regex("[\"*]+"), " ").trim() }.filter { it.isNotEmpty() }.distinct()
        return if (all.isEmpty()) emptyList() else e.tx { search(all.joinToString(" OR ") { "\"$it*\"" }, chat, null, most) }
    }

    /** The days of a chat that have messages, as days since 1970 by the clock of [zone] on that day: summer time counts where it was. */
    suspend fun days(chat: String, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): Set<Long> =
        e.tx { quarters(chat) }.mapTo(HashSet()) { java.time.Instant.ofEpochMilli(it * 900_000).atZone(zone).toLocalDate().toEpochDay() }

    /** The first message of a chat on or after a time, to jump there. */
    suspend fun firstFrom(chat: String, at: Long): String? = e.tx { firstFrom(chat, at) }

    // ---- reading

    private var reading: Job? = null

    /** Messages that arrive while the chat is on screen are read together, not one by one. */
    internal fun readSoon(chat: String) {
        reading?.cancel()
        reading = e.scope.launch { delay(400); if (e.shows(chat)) read(chat) }
    }

    /** What came after the message [from] was read on another page, as during a call. Reading reaches back to the start: with older messages unread it is left for the chat itself. */
    suspend fun readFrom(chat: String, from: Long): Boolean {
        if (e.tx { unread(chat).any { it.id <= from } }) return false
        read(chat)
        return true
    }

    suspend fun read(chat: String) = e.tx {
        val c = chat(chat) ?: return@tx
        val all = unread(chat)
        if (c.markedUnread || c.mentions > 0) put(c.copy(markedUnread = false, mentions = 0))
        if (all.isEmpty()) { after { e.emit(Event.Quiet(chat, seen = true)) }; return@tx } // a missed call or a reaction may still stand outside
        val upTo = all.maxOf { it.at }
        markRead(chat, upTo, e.now())
        refresh(chat)
        if (e.settings.value.readReceipts) {
            val large = c.kind == ChatKind.GROUP && memberCount(chat) > Engine.SMALL_GROUP
            all.filter { it.kind != MessageKind.NOTICE }.groupBy { it.sender }.forEach { (who, m) ->
                if (large) (READS + chat + "/" + who).let { k -> put(Kv(k, ((kv(k)?.let { it.decodeToString() + " " } ?: "") + m.joinToString(" ") { it.guid }).encodeToByteArray())) }
                else m.chunked(200).forEach { part -> with(e) { post(Receipts(true, part.map { it.guid }), listOf(who), group = chat.takeIf { c.kind == ChatKind.GROUP }) } }
            }
            if (large) after { if (telling?.isActive != true) telling = e.scope.launch { delay(GATHER); e.tx { tellReads() } } }
        }
        sync(SyncRead(chat, upTo))
        after { e.upkeep(); e.emit(Event.Quiet(chat, seen = true)) }
    }

    /** Who has listened to a voice message, and when: on the phone of the sender everybody who said so, on another phone only its own person. */
    fun heardFlow(guid: String): kotlinx.coroutines.flow.Flow<Map<String, Long>> = e.dao.kvFlow(HEARD + guid).map(::heardIn)
    private fun heardIn(v: ByteArray?): Map<String, Long> = v?.let { runCatching { json.decodeFromString(HEARERS, it.decodeToString()) }.getOrNull() }.orEmpty()

    /** The first time counts. */
    internal fun Tx.heardBy(guid: String, who: String, at: Long) { val old = heardIn(kv(HEARD + guid)); if (who !in old) put(Kv(HEARD + guid, json.encodeToString(HEARERS, old + (who to at)).encodeToByteArray())) }

    /** A voice message begins to play here. Its sender hears so once, if this person sends read receipts; their other phones always, so that it is not marked as new there. */
    suspend fun heard(guid: String) = e.tx {
        val m = message(guid)?.takeIf { !it.mine && !it.deleted } ?: return@tx
        if (kv(HEARD + guid) != null || files(guid).none { it.kind == FileKind.VOICE && !it.once }) return@tx
        heardBy(guid, e.need().id, e.now())
        val c = chat(m.chat); val group = c?.takeIf { it.kind == ChatKind.GROUP }
        val near = contact(m.sender)?.bond.let { if (group == null) it == Bond.FRIEND else it != Bond.BLOCKED && !group.left && member(group.id, m.sender) != null }
        if (e.settings.value.readReceipts && near) with(e) { post(Heard(listOf(guid)), listOf(m.sender), group = group?.id, chat = m.chat) } else sync(Heard(listOf(guid)))
    }

    private var telling: Job? = null

    /**
     * In a large group what was read is told together, a few seconds later: a hundred phones that each answer each line at once would use up
     * more of the service than the messages do. What waits when the app ends is told the next time.
     */
    internal fun Tx.tellReads() = kvStarting(READS).forEach { x ->
        val (chat, who) = x.k.removePrefix(READS).split('/', limit = 2)
        dropKv(x.k)
        if (chat(chat)?.left == false && e.settings.value.readReceipts) x.v.decodeToString().split(' ').chunked(200).forEach { ids -> with(e) { post(Receipts(true, ids), listOf(who), group = chat) } }
    }

    /** News for this person's other phones only. */
    internal fun Tx.sync(body: Content) {
        val me = e.need().id
        // Not asked yet since the connection came, or none there: a phone linked a moment ago does not know the other one. It waits and asks first (see [Engine.push]).
        if (devices(me).isNotEmpty() || !e.account.known) with(e) { post(body, listOf(me)) }
        else with(e.account) { missed(me, e.need().device, e.now(), newId(), Packet(newId(), e.now(), body)) }
    }

    // ---- hints

    private var typingAt = 0L
    private var typingIn = ""
    private var edits = 0
    private var undos = 0
    private var typingKind = Writes.TEXT

    /** Words were changed in [chat]; [undo] when some were taken away. Only a coarse rhythm leaves, once in [Rhythm.GAP] at most. */
    fun typed(chat: String, undo: Boolean = false): Unit = synchronized(this) {
        if (!e.settings.value.typing) return
        val t = e.now()
        if (chat != typingIn || typingKind != Writes.TEXT) { typingIn = chat; typingAt = 0; edits = 0; undos = 0; typingKind = Writes.TEXT }
        edits++; if (undo) undos++
        if (typingAt != 0L && t - typingAt < Rhythm.GAP) return
        val pace = if (typingAt == 0L) Rhythm.STEADY else Rhythm.step(edits, t - typingAt)
        val back = typingAt != 0L && undos * 2 > edits
        typingAt = t; edits = 0; undos = 0
        hint(chat, Typing(true, pace = pace, undo = back))
    }

    /** Something else is being made in [chat]: a voice message, a photo, a drawing, a sticker. Said again at most every [Rhythm.GAP]. */
    fun making(chat: String, kind: Writes): Unit = synchronized(this) {
        if (!e.settings.value.typing) return
        if (kind == Writes.TEXT) return typed(chat)
        val t = e.now()
        if (chat == typingIn && kind == typingKind && typingAt != 0L && t - typingAt < Rhythm.GAP) return
        typingIn = chat; typingAt = t; edits = 0; undos = 0; typingKind = kind
        hint(chat, Typing(true, voice = kind == Writes.VOICE, pace = Rhythm.STEADY, kind = kind.wire))
    }

    /** The older way, kept for what calls it: on is words being written, off ends any kind. */
    fun typing(chat: String, on: Boolean, voice: Boolean = false) {
        if (on) return if (voice) making(chat, Writes.VOICE) else typed(chat)
        synchronized(this) {
            if (!e.settings.value.typing) return
            val was = typingAt != 0L && typingIn == chat
            typingAt = 0; edits = 0; undos = 0
            if (was) hint(chat, Typing(false))
        }
    }

    private fun hint(chat: String, body: Typing) {
        e.scope.launch {
            val c = e.tx { chat(chat)?.let { it to audience(it) } } ?: return@launch
            val group = chat.takeIf { c.first.kind == ChatKind.GROUP }
            if (c.second.size >= Engine.SMALL_GROUP) return@launch // a hundred phones would be told with each line that somebody writes
            val to = c.second.filter { e.live.value[it]?.online == true } // nobody else could see it
            if (to.isNotEmpty()) e.whisper(to, body, group)
        }
    }

    /** Asks a contact's phone whether it is there, and says that this one is. */
    fun hereIAm(who: Collection<String>, online: Boolean = true) {
        val to = synchronized(told) { if (online) { told += who; who } else (told + who).also { told.clear() } }
        tellHere(to, Presence(online, if (online) 0 else e.now()))
    }

    private fun tellHere(to: Collection<String>, body: Presence) {
        val s = e.settings.value
        val may = to.filter { s.shows(it, true) }.ifEmpty { return }
        e.scope.launch { e.tx { may.filter { s.shows(it, contact(it)?.bond == Bond.FRIEND) } }.let { if (it.isNotEmpty()) e.whisper(it, body) } }
    }

    /** Another choice of who sees it, while somebody looks: whoever may not any more sees this person go at once, whoever may now sees them come. */
    internal suspend fun sightChanged(was: Settings, now: Settings) {
        val who = synchronized(told) { told.toList() }
        val (gone, come) = e.tx { who.map { Triple(it, was.shows(it, contact(it)?.bond == Bond.FRIEND), now.shows(it, contact(it)?.bond == Bond.FRIEND)) } }.let { all -> all.filter { it.second && !it.third }.map { it.first } to all.filter { !it.second && it.third }.map { it.first } }
        if (gone.isNotEmpty()) e.whisper(gone, Presence(false, e.now()))
        if (come.isNotEmpty() && e.watched.value) e.whisper(come, Presence(true))
    }

    /** Who was told since the person came. What is said before a connection stands is lost, and a break wipes what this phone knew of them. */
    private val told = LinkedHashSet<String>()

    /** With every new connection, for as long as the person is there: both sides see each other again at once, and typing shows. */
    internal suspend fun hereAgain() {
        val who = synchronized(told) { told.toList() }.ifEmpty { return }
        hereIAm(e.tx { who.filter { id -> contact(id)?.let { it.bond != Bond.BLOCKED } == true } }) // whoever was blocked meanwhile hears nothing more
    }

    private val answered = HashMap<String, Long>()
    private val owed = HashSet<String>()

    /** At most one answer in five seconds. Who asks again sooner had a break and forgot the last one: theirs comes when the time is over. */
    internal fun answerPresence(who: String): Unit = synchronized(answered) {
        if (!e.settings.value.showsAny || e.settings.value.presenceOf[who] == false) return
        val t = e.now()
        val wait = (answered[who] ?: 0) + 5_000 - t
        if (wait in 1..5_000) {
            if (owed.add(who)) e.scope.launch { delay(wait + 1); synchronized(answered) { owed -= who }; if (e.watched.value) answerPresence(who) }
            return
        }
        answered[who] = t
        tellHere(listOf(who), Presence(true, t)) // "seen" is set: this is an answer and needs none itself
    }

    // ---- chat settings

    suspend fun change(id: String, f: (Chat) -> Chat) = e.tx { val was = ensure(id); val now = f(was); put(now); with(e.mirror) { chatChanged(was, now) } }

    suspend fun setTimer(id: String, seconds: Int) = e.tx {
        val c = writable(id)
        if (c.kind == ChatKind.GROUP) {
            check(member(id, e.need().id)?.admin == true) { "admin_only" }
            notice(id, Notice("timer", listOf(e.need().id), seconds.toString()))
            publish(c.copy(timer = seconds))
        } else {
            put(c.copy(timer = seconds))
            val guid = newId()
            notice(id, Notice("timer", listOf(e.need().id), seconds.toString()), guid)
            say(c, Timer(seconds), guid)
        }
    }

    suspend fun clear(id: String, whole: Boolean) = e.tx {
        eraseChat(id, whole)
        sync(SyncErase(chat = id, whole = whole))
    }

    /** A folder with these chats. A chat may be in several folders. */
    suspend fun folder(name: String, chats: List<String>, id: Long = 0): Long = e.tx {
        val key = put(Folder(id, name, 0)).let { if (id != 0L) id else it }
        val were = this.chats().filter { it.folder == key }.map { it.id } + inFolder(key)
        dropInFolder(key)
        emptyFolder(key)
        chats.forEach { c -> chat(c)?.let { put(InFolder(it.id, key)); if (it.folder == 0L) put(it.copy(folder = key)) } }
        with(e.mirror) { foldersChanged((were + chats).distinct()) }
        key
    }

    /** Puts one chat in exactly these folders. */
    suspend fun folders(chat: String, ids: Set<Long>) = e.tx {
        val c = chat(chat) ?: return@tx
        dropFoldersOf(chat)
        ids.forEach { put(InFolder(chat, it)) }
        put(c.copy(folder = ids.minOrNull() ?: 0))
        with(e.mirror) { foldersChanged(listOf(chat)) }
    }

    suspend fun dropFolder(id: Long) = e.tx { val were = chats().filter { it.folder == id }.map { it.id } + inFolder(id); dropInFolder(id); emptyFolder(id); dropFolder(id); with(e.mirror) { foldersChanged(were.distinct()) } }

    // ---- people

    internal fun card() = e.need().let { ProfileCard(it.name, it.handle, it.about, it.avatar?.takeIf { a -> a.blob.isNotEmpty() }, it.mark) }

    internal fun Tx.syncContact(c: Contact) {
        with(e.faces) { bond(c) }
        sync(SyncContact(Person(c.id, c.name, c.handle, e.crypto.identityOf(c.id)?.b64().orEmpty()), c.about, c.bond, c.alias, c.mark, kv(BLOCKED_FROM + c.id)?.decodeToString()?.toIntOrNull() ?: Bond.STRANGER))
    }

    /**
     * Asks to connect. [key] is the fingerprint from a friend code; when it does not match, somebody
     * is answering in the other person's place and nothing is sent.
     */
    suspend fun ask(id: String, name: String = "", handle: String = "", key: String? = null, secret: String? = null, scanned: Boolean = false, note: String = "", mark: String = "") {
        val me = e.need()
        require(id != me.id) { "yourself" }
        if (!e.meet(id, emptyList())) throw Refused(404, "not_found")
        e.tx {
            val got = Crypto.fingerprint(e.crypto.identityOf(id)!!)
            check(key == null || key == got) { "wrong_key" }
            val c = contact(id) ?: Contact(id, name, handle)
            if (c.bond == Bond.FRIEND) { // known already; the invitation still tells the other one that it arrived at this number
                put(c.copy(verified = c.verified || scanned && key != null)); if (secret != null) with(e) { post(Hello(card(), accept = true, secret), listOf(id)) }; return@tx
            }
            val accept = c.bond == Bond.ASKING
            val next = c.copy(name = c.name.ifEmpty { name }, handle = c.handle.ifEmpty { handle }, mark = c.mark.ifEmpty { Mark.checked(mark) }, bond = if (accept) Bond.FRIEND else Bond.ASKED, verified = scanned && key != null, profileAt = e.now())
            put(next)
            with(e) { post(Hello(card(), accept, secret, note), listOf(id)) }
            if (accept) { val had = chat(id) != null; ensure(id); notice(id, Notice("friends", listOf(id))); if (!had) begin(id) }
            syncContact(next)
        }
    }

    suspend fun find(handle: String): Found = e.net().find(handle.trim().removePrefix("@").lowercase())

    suspend fun answer(id: String, yes: Boolean) = e.tx {
        val c = contact(id) ?: return@tx
        if (c.bond != Bond.ASKING) return@tx
        val next = c.copy(bond = if (yes) Bond.FRIEND else Bond.STRANGER)
        put(next)
        if (yes) {
            val had = chat(id) != null
            ensure(id)
            notice(id, Notice("friends", listOf(id)))
            with(e) { post(Hello(card(), accept = true), listOf(id)) }
            if (!had) begin(id) // after the answer: the other phone takes content only from a friend
        }
        syncContact(next)
    }

    suspend fun block(id: String, on: Boolean) = e.tx {
        val c = contact(id) ?: Contact(id)
        if (on == (c.bond == Bond.BLOCKED)) return@tx
        // A contact who was blocked is a contact again after unblocking, as before: they were never told.
        val was = kv(BLOCKED_FROM + id)?.decodeToString()?.toIntOrNull()
        if (on && c.bond == Bond.FRIEND) put(Kv(BLOCKED_FROM + id, c.bond.toString().encodeToByteArray())) else dropKv(BLOCKED_FROM + id)
        val next = c.copy(bond = if (on) Bond.BLOCKED else if (was == Bond.FRIEND) Bond.FRIEND else Bond.STRANGER)
        put(next)
        if (next.bond == Bond.FRIEND) ensure(id)
        if (on) takeBackFrom(id, e)
        syncContact(next)
        after { e.emit(Event.Quiet(id, seen = on)) }
    }

    suspend fun remove(id: String) = e.tx {
        val c = contact(id) ?: return@tx
        takeBackFrom(id, e) // before the farewell: after it they take nothing from here
        with(e) { post(Bye, listOf(id)) }
        put(c.copy(bond = Bond.STRANGER, favourite = false, verified = false))
        dropKv(BLOCKED_FROM + id); dropTracesOf(id)
        // The chat stays readable, as the question before said; deleting it is a choice of its own.
        syncContact(c.copy(bond = Bond.STRANGER))
    }

    suspend fun changeContact(id: String, f: (Contact) -> Contact) = e.tx { contact(id)?.let { val n = f(it); put(n); syncContact(n); with(e.mirror) { personChanged(it, n) } } }

    // ---- groups

    /**
     * Does [change] once everybody [who] names, and this person, can be in one group. Up to fifty people always can. An app from before leaves aside all
     * news of a larger group: it would miss who is new and go on writing to whoever was removed. So first the service says whose app is that old; it can
     * not say so without a connection. [who] is asked again right before the change, for others may have been added in between.
     */
    internal suspend fun <T> together(group: String?, title: String, who: Tx.() -> Collection<String>, change: Tx.() -> T): T {
        class Done(val value: T)
        var sure = emptySet<String>()
        while (true) {
            val done = e.tx {
                val all = who().toSet() + e.need().id
                require(all.size <= Engine.MAX_GROUP) { "too_many" }
                if (all.size <= Engine.SMALL_GROUP || sure.containsAll(all)) Done(change()) else null.also { sure = all }
            }
            if (done != null) return done.value
            val old = e.net().older(sure).filter { it in sure }
            if (old.isNotEmpty()) throw OldApps(old, group, title)
        }
    }

    /** What somebody with an app from before is told: why, and where the newest one is. */
    private fun oldWords(title: String) = "your app is too old for a group of more than ${Engine.SMALL_GROUP} people" + (if (title.isEmpty()) "" else " (“${title.take(60)}”)") +
        ". Please get the newest one here and open it once: ${e.need().server.url}"

    /** Tells those of [x] whose app is too old where the newest one is: who is in the group by one message there that names them, the others by one of their own. */
    suspend fun askToUpdate(x: OldApps) {
        val me = e.need().id
        val (inside, outside) = e.tx { val now = x.group?.let { members(it) }.orEmpty().toSet(); (x.who - me).partition { it in now } }
        if (inside.isNotEmpty()) {
            val names = e.tx { inside.map { w -> w to "@" + contact(w).let { it?.name?.ifEmpty { it.handle } }.orEmpty().ifEmpty { "Somebody" } } } // the name they gave themselves, not the one this person keeps for them
            val text = StringBuilder(); val mentions = ArrayList<Mention>()
            for ((w, n) in names) { if (text.isNotEmpty()) text.append(", "); mentions += Mention(w, text.length, text.length + n.length); text.append(n) }
            send(x.group!!, text.append(": ").append(oldWords("")).toString(), mentions = mentions)
        }
        if (outside.isNotEmpty()) e.tx { tellOld(x.group, x.title, outside, again = true) }
    }

    /**
     * The answer to people whose app is too old for the group, each at most once a day unless this person asks for it [again]. A contact gets a message.
     * Somebody else, who came with the group's link, gets it as the line of a question to connect: that is all an app from before shows of a stranger. This
     * person does not become their contact by that: should they say yes, this phone asks first. Returns who knows it now: not somebody whose own question to
     * connect waits here, for whose app this would be a yes.
     */
    internal fun Tx.tellOld(group: String?, title: String, who: List<String>, again: Boolean = false): List<String> = who.filter { w ->
        val bond = contact(w)?.bond ?: Bond.STRANGER
        if (bond == Bond.ASKING || bond == Bond.BLOCKED) return@filter false
        val k = OLD + group.orEmpty() + "/" + w
        if (!again && e.now() - (kv(k)?.decodeToString()?.toLongOrNull() ?: 0) < Engine.DAY) return@filter true
        put(Kv(k, e.now().toString().encodeToByteArray()))
        val words = oldWords(title).replaceFirstChar { it.uppercase() }
        if (bond == Bond.FRIEND) deliver(ensure(w), newId(), words, emptyList(), null, Extra(), 0)
        else with(e) { post(Hello(card(), note = words.take(300)), listOf(w)) }
        true
    }

    suspend fun createGroup(title: String, people: List<String>, about: String = "", picture: FileRow? = null, until: Long = 0, dye: Int = -1): String {
        require(title.isNotBlank()) { "empty" }
        return together(null, title.trim(), { people.filter { contact(it)?.bond == Bond.FRIEND } }) { create(title, people, about, picture, until, dye) }
    }

    private fun Tx.create(title: String, people: List<String>, about: String, picture: FileRow?, until: Long, dye: Int): String {
        val id = newId()
        val c = Chat(id, ChatKind.GROUP, title.trim().take(80), about.trim().take(500), avatar = picture?.let { "${it.path}:${it.key}" }, lastAt = e.now(), timer = e.settings.value.timer, until = until, hue = dye.takeIf { it in 0..7 } ?: -1, creator = e.need().id)
        put(c)
        put(Member(id, e.need().id, true))
        people.distinct().filter { contact(it)?.bond == Bond.FRIEND }.forEach { put(Member(id, it, false)) }
        notice(id, Notice("created", listOf(e.need().id), title.trim()))
        publish(chat(id)!!, picture)
        if (until > 0) after { e.upkeep() }
        return id
    }

    /**
     * Sends the group as it now stands to everybody in it, and to [also], who were just removed. [checked]: the caller has made
     * sure that this phone may, for when it has just given up its own right.
     */
    internal fun Tx.publish(c: Chat, picture: FileRow? = null, also: List<String> = emptyList(), checked: Boolean = false) {
        val me = e.need()
        check(checked || member(c.id, me.id)?.admin == true) { "admin_only" }
        after { e.upkeep() } // who is new gets the countdowns that run here
        val now = chat(c.id) ?: c // counters may have moved since [c] was read
        val past = known(c.id)
        val next = now.copy(title = c.title, about = c.about, avatar = c.avatar, timer = c.timer, until = c.until, everyone = c.everyone,
            rev = Groups.revision(maxOf(now.rev, past.lastOrNull()?.rev ?: 0), e.now(), Groups.place(me.id, past.lastOrNull()?.let { it.view ?: it.state }?.people?.map { it.id } ?: (members(c.id) + also).distinct())))
        put(next)
        val people = members(c.id).map { who ->
            val admin = member(c.id, who)!!.admin
            if (who == me.id) Person(me.id, me.name, me.handle, e.crypto.identityKey.b64(), admin)
            else (contact(who) ?: Contact(who)).let { Person(who, it.name, it.handle, e.crypto.identityOf(who)?.b64().orEmpty(), admin) }
        }.filter { it.key.isNotEmpty() }
        val avatar = picture?.ref() ?: kv("picture/${c.id}")?.let { json.decodeFromString(FileRef.serializer(), it.decodeToString()) }
        val told = past.map { it.rev to it.by }.ifEmpty { listOf(now.rev to "") }.filter { it.first > 0 }
        val state = GroupState(next.rev, next.title, people, next.about, avatar, next.timer, next.until, next.hue, next.creator, Everyone.naming(next.everyone), Everyone.quiet(next.everyone),
            told.map { it.first }.ifEmpty { null }, told.map { it.second }.ifEmpty { null })
        keep(c.id, past + Known(me.id, state.bare(), mine = true))
        val guid = newId()
        with(e) { post(state, people.map { it.id }.filter { it != me.id } + also, guid, c.id, c.id, ready = picture == null) }
        if (picture != null) { // the picture has to be on the server before the news about it
            add(picture.copy(id = 0, message = guid, state = FileState.READY))
            after { e.media.resume() }
        }
    }

    /** The last changes of a group, the newest last. A group from before there was this memory begins with how it is now. */
    internal fun Tx.known(id: String): List<Known> = kv(KNOWN + id)?.let { json.decodeFromString(ListSerializer(Known.serializer()), it.decodeToString()) }.orEmpty()

    internal fun Tx.keep(id: String, all: List<Known>) = put(Kv(KNOWN + id, json.encodeToString(ListSerializer(Known.serializer()), all.sortedWith(Groups.ORDER).takeLast(Groups.KEEP)).encodeToByteArray()))

    /** Without what every phone has of the people anyway. */
    internal fun GroupState.bare() = copy(people = people.map { Person(it.id, "", "", "", it.admin) }, avatar = avatar?.copy(thumb = ""))

    /** How a group is on this phone. */
    internal fun Tx.asItIs(c: Chat, rev: Long = c.rev) = GroupState(rev, c.title, members(c.id).map { Person(it, "", "", "", member(c.id, it)!!.admin) }, c.about,
        kv("picture/${c.id}")?.let { json.decodeFromString(FileRef.serializer(), it.decodeToString()) }, c.timer, c.until, c.hue, c.creator, Everyone.naming(c.everyone), Everyone.quiet(c.everyone))

    /** The service has taken this phone's change of a group: from now on it stands before whatever comes later. */
    internal fun Tx.reached(id: String, b: GroupState, at: Long) {
        val all = known(id)
        if (all.any { it.rev == b.rev && it.mine && it.sent == 0L }) keep(id, all.map { if (it.rev == b.rev && it.mine) it.copy(sent = at) else it })
        if (b.quiet == true && kv(QUIET_AT + id)?.decodeToString() == NOT_YET) put(Kv(QUIET_AT + id, at.toString().encodeToByteArray()))
    }

    suspend fun editGroup(id: String, title: String, about: String, picture: FileRow? = null, dropPicture: Boolean = false, hue: Int? = null) = e.tx {
        require(title.isNotBlank()) { "empty" }
        val c = writable(id)
        if (dropPicture) dropKv("picture/$id")
        val next = c.copy(title = title.trim().take(80), about = about.trim().take(500), avatar = picture?.let { "${it.path}:${it.key}" } ?: if (dropPicture) null else c.avatar, hue = hue?.coerceIn(-1, 7) ?: c.hue)
        if (c.title != next.title) notice(id, Notice("title", listOf(e.need().id), next.title))
        if (c.about != next.about) notice(id, Notice("about", listOf(e.need().id)))
        publish(next, picture)
    }

    suspend fun addPeople(id: String, people: List<String>) = together(id, e.tx { chat(id)?.title.orEmpty() }, { writable(id); members(id) + people.filter { contact(it)?.bond == Bond.FRIEND } }) {
        val c = writable(id)
        val now = members(id)
        val new = people.distinct().filter { it !in now && contact(it)?.bond == Bond.FRIEND }
        if (new.isEmpty()) return@together
        new.forEach { put(Member(id, it, false)) }
        notice(id, Notice("added", listOf(e.need().id) + new))
        publish(c)
    }

    suspend fun removePerson(id: String, who: String) = e.tx {
        val c = writable(id)
        check(who != c.creator || who == e.need().id) { "creator" }
        check(member(id, e.need().id)?.admin == true) { "admin_only" }
        dropMember(id, who)
        notice(id, Notice("removed", listOf(e.need().id, who)))
        publish(c, also = listOf(who))
    }

    suspend fun setAdmin(id: String, who: String, on: Boolean) = e.tx {
        val c = writable(id)
        check(member(id, e.need().id)?.admin == true) { "admin_only" }
        member(id, who) ?: error("gone")
        check(on || members(id).any { it != who && member(id, it)!!.admin }) { "last_admin" }
        check(on || who != c.creator || who == e.need().id) { "creator" }
        put(Member(id, who, on))
        // This phone may give up its own right; it was an admin a moment ago, so the news still goes out.
        publish(c, checked = true)
        if (on) with(e.joins) { handTo(id, listOf(who)) } // the link and who asks to join
    }

    /** Who may name everybody at once, see [Everyone]. */
    suspend fun setEveryone(id: String, mode: Int) = e.tx {
        val c = writable(id)
        require(mode == Everyone.ALL || mode == Everyone.ADMINS) { "mode" }
        val next = mode or (c.everyone and Everyone.QUIET)
        if (c.kind == ChatKind.GROUP && c.everyone != next) publish(c.copy(everyone = next))
    }

    /** Only admins write, or everybody again. The others can still read, react, vote and leave. */
    suspend fun setQuiet(id: String, on: Boolean) = e.tx {
        val c = writable(id)
        check(c.kind == ChatKind.GROUP && member(id, e.need().id)?.admin == true) { "admin_only" }
        val next = if (on) c.everyone or Everyone.QUIET else c.everyone and Everyone.QUIET.inv()
        if (next == c.everyone) return@tx
        notice(id, Notice(if (on) "quiet" else "loud", listOf(e.need().id)))
        publish(c.copy(everyone = next))
        // It counts from the moment the service has it ([reached]): what others write until then is for everybody else a message like any other.
        if (on) put(Kv(QUIET_AT + id, NOT_YET.encodeToByteArray())) else dropKv(QUIET_AT + id)
    }

    /** [quiet]: the others see it in the list of members only; the admins, who keep the group, get a line in the chat. */
    suspend fun leave(id: String, quiet: Boolean = false) = e.tx {
        val c = chat(id) ?: return@tx
        if (c.left) return@tx
        // An admin who leaves hands the link and the waiting people on: to the other admins, or to whom every phone makes admin.
        val me = e.need().id
        if (c.kind == ChatKind.GROUP && member(id, me)?.admin == true) {
            val rest = members(id).filter { it != me }.sorted()
            with(e.joins) { handTo(id, rest.filter { member(id, it)?.admin == true }.ifEmpty { rest.take(1) }) }
        }
        say(c, Leave(quiet))
        dropMember(id, e.need().id)
        notice(id, parting(e.need().id, quiet))
        // No news written before this moment may put this phone back, nor what an admin writes who has not heard of it: only a new
        // addition. The others file the leaving under the service's time, which may be a little earlier than this phone's.
        chat(id)!!.let { x ->
            known(id).let { all -> keep(id, all + Known(me, asItIs(x, maxOf(x.rev + 1, (all.lastOrNull()?.rev ?: 0) + 1, e.now() - 5_000)))) }
            // A revision may be a few milliseconds ahead of the clock (see [Groups.revision]): leaving is always later than what was there.
            put(x.copy(left = true, rev = maxOf(x.rev + 1, e.now())))
        }
    }

    private fun parting(who: String, quiet: Boolean) = Notice("left", listOf(who), if (quiet) Notice.QUIETLY else "")

    internal fun Tx.memberLeft(chat: String, who: String, guid: String, at: Long, quiet: Boolean = false) {
        if (chat(chat)?.kind != ChatKind.GROUP) return
        dropMember(chat, who)
        if (!quiet || who == e.need().id) notice(chat, parting(who, quiet), guid, at)
        val all = known(chat)
        if (who == e.need().id) return chat(chat)!!.let { keep(chat, all + Known(who, asItIs(it, at))); put(it.copy(left = true, rev = maxOf(it.rev, at))) }
        // A group must not be left without somebody who can change it. Every phone picks the same person.
        val left = members(chat).sorted()
        if (left.isNotEmpty() && left.none { member(chat, it)!!.admin }) put(Member(chat, left.first(), true))
        if (quiet && member(chat, e.need().id)?.admin == true) notice(chat, parting(who, true), guid, at) // also whoever keeps the group only from now on
        // An admin who has not heard of it does not bring them back with the next change.
        val now = asItIs(chat(chat)!!)
        // A revision may be a little ahead of the clock (see [Groups.revision]), so a change of the group can have this very time already.
        // The leaving then stands right after it, on every phone: left out, the next admin would seem not to know of it, and whoever
        // left could never be added again.
        var t = at
        while (true) { val same = all.filter { it.rev == t }; if (same.isEmpty()) break; if (same.any { it.by == who }) return; t++ } // heard already
        if (all.none { it.rev > t }) return keep(chat, all + Known(who, now.copy(rev = t)))
        val before = (all.lastOrNull { it.rev < t }?.state ?: now).let { s -> s.copy(rev = t, knows = null, people = s.people.filter { it.id != who }) }
        keep(chat, all.dropLast(1) + all.last().copy(view = now) + Known(who, before))
    }

    // ---- status

    /** [among]: who was there to choose from. Somebody who has become a contact since then does not get it: nobody could have left them out. */
    suspend fun postStory(text: String, style: Int, file: FileRow?, hours: Int, hideFrom: Set<String>, among: Set<String>? = null, /** For this person alone, see [OnePerson]: the others are not asked about then. */ only: String? = null) = e.tx {
        check(only == null || contact(only)?.bond == Bond.FRIEND) { "not_connected" } // blocked or removed since it was chosen: then nobody gets it
        val me = e.need()
        val guid = newId()
        val t = e.now()
        add(Story(guid, me.id, t, t + hours * Engine.HOUR, text, style, true))
        only?.let { onlyFor(guid, it) }
        file?.let { add(it.copy(id = 0, message = guid, state = FileState.READY)) }
        if (contact(me.id) == null) put(Contact(me.id, me.name, me.handle, bond = Bond.ME, avatar = me.picture))
        with(e) { post(StoryPost(text, style, file?.ref(), hours, only), only?.let { listOf(it) } ?: friends().map { it.id }.filter { it !in hideFrom && (among == null || it in among) }, guid, chat = me.id, ready = file == null) }
        after { e.media.resume(); e.upkeep() }
    }

    suspend fun seenStory(s: Story) = e.tx {
        if (s.seen || s.who == e.need().id) return@tx
        storySeen(s.guid)
        if (e.settings.value.readReceipts) with(e) { post(StorySeen(s.guid), listOf(s.who)) }
    }

    suspend fun deleteStory(s: Story) = e.tx { takeBack(s) }

    internal fun Tx.takeBack(s: Story) {
        val only = onlyFor(s.guid)
        eraseStory(s.guid)
        if (s.who == e.need().id) with(e) { post(Delete(s.guid), only?.let { listOf(it) } ?: friends().map { it.id }, chat = s.who) }
    }

    // ---- places, polls, games, lists

    suspend fun sendPlace(chat: String, p: Place): String = e.tx { place(chat, p) }
    internal fun Tx.place(chat: String, p: Place): String {
        val c = speakable(chat)
        val guid = newId()
        show(c, guid, MessageKind.PLACE, p.label, json.encodeToString(Content.serializer(), p))
        say(c, p, guid, shows = true)
        return guid
    }

    /** False when this share is over for good: its message was deleted, or nobody may get it any more (left, blocked, removed). */
    suspend fun movePlace(guid: String, lat: Double, lon: Double, accuracy: Float, until: Long): Boolean = e.tx {
        val m = message(guid)?.takeIf { it.mine && it.kind == MessageKind.PLACE && !it.deleted } ?: return@tx false
        val old = runCatching { json.decodeFromString(Content.serializer(), m.extra) as Place }.getOrNull() ?: return@tx false
        val next = old.copy(lat = lat, lon = lon, accuracy = accuracy, until = minOf(until, old.until))
        update(m.copy(extra = json.encodeToString(Content.serializer(), next), edited = e.now()))
        val to = runCatching { writable(m.chat) }.getOrNull() ?: return@tx false
        outboxMoves(guid).forEach { dropOutbox(it) } // offline for hours: the newest position goes, not a pile of old ones
        say(to, PlaceMove(guid, lat, lon, accuracy, next.until))
        true
    }

    /** Live locations this phone is sharing now: message to the time the sharing ends. They outlast a restart of the app. */
    suspend fun liveShares(): Map<String, Long> = e.tx {
        val t = e.now()
        ownPlaces(t - MAX_LIVE).mapNotNull { m -> (runCatching { json.decodeFromString(Content.serializer(), m.extra) }.getOrNull() as? Place)?.until?.takeIf { it > t }?.let { m.guid to it } }.toMap()
    }

    suspend fun sendPoll(chat: String, p: Poll) = e.tx {
        require(p.question.isNotBlank() && p.options.size in 2..12) { "empty" }
        val c = speakable(chat)
        val guid = newId()
        show(c, guid, MessageKind.POLL, p.question, json.encodeToString(Content.serializer(), p))
        say(c, p, guid, shows = true)
    }

    suspend fun sendCard(chat: String, k: PersonCard) = e.tx {
        require(k.name.isNotBlank() && (k.phones.isNotEmpty() || k.mails.isNotEmpty() || k.person != null)) { "empty" }
        val c = speakable(chat)
        val guid = newId()
        show(c, guid, MessageKind.CARD, k.name, json.encodeToString(Content.serializer(), k))
        say(c, k, guid, shows = true)
    }

    /** A card of somebody in the circle. The other side still has to ask that person. */
    suspend fun cardOf(id: String): PersonCard = e.tx {
        val c = contact(id) ?: error("gone")
        PersonCard(c.name.ifBlank { c.handle }, person = Person(c.id, c.name, c.handle, e.crypto.identityOf(c.id)?.b64().orEmpty()))
    }

    suspend fun sendMeet(chat: String, x: Meet): String = e.tx {
        require(x.title.isNotBlank() && x.from > 0 && (x.to == 0L || x.to >= x.from)) { "empty" }
        val c = speakable(chat)
        val guid = newId()
        show(c, guid, MessageKind.MEET, x.title, json.encodeToString(Content.serializer(), x))
        put(Ballot(guid, e.need().id, "0")) // who calls a meeting comes to it
        say(c, x, guid, shows = true)
        guid
    }

    /** Moves or calls off a meeting. Answers given for another time no longer count. */
    suspend fun changeMeet(m: Message, x: Meet) = e.tx {
        val now = message(m.guid)?.takeIf { it.mine && it.kind == MessageKind.MEET && !it.deleted } ?: return@tx
        val guid = newId()
        moveMeet(now, x, guid)
        say(writable(now.chat), MeetMove(now.guid, x), guid)
    }

    internal fun Tx.moveMeet(m: Message, x: Meet, guid: String, at: Long = e.now()) {
        val old = json.decodeFromString(Content.serializer(), m.extra) as Meet
        if (old.from != x.from) { dropBallots(m.guid); put(Ballot(m.guid, m.sender, "0")) }
        update(m.copy(body = x.title, edited = e.now(), extra = json.encodeToString(Content.serializer(), x)))
        // The card changed somewhere above. Whoever means to come has to hear of it, not find it by chance: a line of its own says so.
        val what = if (x.off && !old.off) Notice.OFF else if (x.from != old.from || x.where != old.where) Notice.MOVED else null
        if (what != null && maxOf(old.from, x.from) > e.now()) notice(m.chat, Notice(what, listOf(m.sender), "${m.guid} ${x.title}"), guid, at, news = !m.mine)
        // Reminders move with the meeting, by as much as it moved, and go when it is called off.
        val reminders = remindersOf(m.guid)
        if (reminders.isEmpty()) return
        if (x.off) dropRemindersOfMessage(m.guid)
        else reminders.forEach { r -> put(r.copy(text = x.title, at = r.at + (x.from - old.from), missed = Missed.NO)) }
        after { e.emit(Event.Planned) }
    }

    /** One tap on a choice, against what is stored: two quick taps both count, whatever the screen showed between them. */
    suspend fun pick(m: Message, option: Int) = e.tx {
        val now = message(m.guid)?.takeIf { !it.deleted && it.kind == MessageKind.POLL } ?: return@tx
        val poll = runCatching { json.decodeFromString(Content.serializer(), now.extra) as Poll }.getOrNull() ?: return@tx
        if (option !in poll.options.indices) return@tx
        val my = ballot(now.guid, e.need().id)?.picks.orEmpty().split(',').mapNotNull { it.toIntOrNull() }.filter { it in poll.options.indices }.distinct()
        val next = if (poll.many) { if (option in my) my - option else my + option } else if (option in my) emptyList() else listOf(option)
        check(!closed(now)) { "closed" }
        put(Ballot(now.guid, e.need().id, next.joinToString(",")))
        say(writable(now.chat), Vote(now.guid, next))
    }

    suspend fun vote(m: Message, picks: List<Int>) = e.tx {
        val now = message(m.guid) ?: return@tx
        check(!closed(now)) { "closed" }
        put(Ballot(m.guid, e.need().id, picks.joinToString(",")))
        say(writable(m.chat), Vote(m.guid, picks))
    }

    /** Closes a poll this person asked: the answers stand as they are. */
    suspend fun closePoll(m: Message) = e.tx {
        val now = message(m.guid)?.takeIf { it.mine && it.kind == MessageKind.POLL && !it.deleted } ?: return@tx
        if (closed(now)) return@tx
        endPoll(now)
        say(writable(now.chat), PollEnd(now.guid))
    }

    internal fun Tx.endPoll(m: Message) {
        val p = json.decodeFromString(Content.serializer(), m.extra) as? Poll ?: return
        update(m.copy(extra = json.encodeToString(Content.serializer(), p.copy(closed = true))))
    }

    internal fun closed(m: Message, at: Long = e.now()) = m.kind == MessageKind.POLL && (runCatching { json.decodeFromString(Content.serializer(), m.extra) }.getOrNull() as? Poll)?.over(at) == true

    suspend fun inviteToGame(chat: String, r: Room) = e.tx {
        val c = speakable(chat)
        val g = GameInvite(r.id, r.kind, r.secret, r.clock)
        val guid = newId()
        show(c, guid, MessageKind.GAME, "", json.encodeToString(Content.serializer(), g))
        say(c, g, guid, shows = true)
    }

    suspend fun createList(chat: String, title: String): String = e.tx {
        require(title.isNotBlank()) { "empty" }
        val c = speakable(chat)
        val id = newId()
        val guid = newId()
        val t = e.now()
        put(ListRow(id, chat, title.trim().take(120), t))
        show(c, guid, MessageKind.LIST, title.trim().take(120), id)
        say(c, ListState(id, title.trim().take(120), t), guid, shows = true)
        id
    }

    suspend fun changeList(l: ListRow) = e.tx {
        val n = l.copy(at = maxOf(e.now(), l.at + 1))
        put(n)
        say(writable(l.chat), ListState(n.id, n.title, n.at, n.gone, n.kind))
    }

    /**
     * [change] is made to the item as it is now, read in the same step: words changed while somebody ticked it off keep the tick.
     * A new item is [x] itself.
     */
    suspend fun putItem(list: ListRow, x: ListItem, change: (ListItem) -> ListItem = { x }) = e.tx {
        val was = item(x.id)
        val n = (if (was == null) x else change(was)).copy(at = maxOf(e.now(), (was?.at ?: 0) + 1), who = e.need().id).let { it.copy(doneAt = if (!it.done) 0 else if (was?.done == true) was.doneAt.takeIf { t -> t > 0 } ?: was.at else it.doneAt.takeIf { t -> t > 0 } ?: it.at) }
        put(n)
        say(writable(list.chat), ListEntry(n.list, n.id, n.text, n.done, n.position, n.at, n.gone, n.doneAt))
    }

    // ---- calls: the app reports, the history remembers

    suspend fun saveCall(c: CallRow) = e.tx {
        val old = call(c.id)
        put(c)
        if (c.endedAt > 0 && (old == null || old.endedAt == 0L)) {
            ensure(c.chat)
            add(Message(guid = "c-${c.id}", chat = c.chat, sender = c.caller, mine = c.mine, at = c.startedAt, kind = MessageKind.CALL,
                extra = json.encodeToString(CallNote.serializer(), CallNote(c.video, c.end, if (c.answeredAt > 0) c.endedAt - c.answeredAt else 0)), state = SendState.READ, read = true))
            refresh(c.chat)
            if (c.answeredAt > 0 && chat(c.chat)?.kind == ChatKind.DIRECT) with(e.nears) { talked(c.chat, c.answeredAt, c.endedAt) }
        }
    }

    companion object {
        const val MAX_TEXT = 20_000
        /** How long a message can be edited. */
        const val EDIT_TIME = 24 * 3_600_000L
        /** Before a group id: from when on only admins write, in the time of the service. */
        internal const val QUIET_AT = "quietAt/"
        internal const val NOT_YET = "9223372036854775807"
        /** What this phone knows of the last changes of a group, see [Groups]. */ internal const val KNOWN = "known/"
        internal const val NAMES = "draftNames/"
        /** Before a message or a chat that was taken away here: when. */
        internal const val ERASED = "erased/"
        /** What was read in a large group and not told yet: by group and writer, the messages. */
        private const val READS = "reads/"
        private const val GATHER = 8_000L
        /** When somebody was told that their app is too old for a group. */
        private const val OLD = "oldApp/"
        /** A planned message whose time came without a connection: it goes once there is one. */
        const val OFFLINE = "offline"
        /** Before an account id: what the person was before they were blocked. */
        internal const val BLOCKED_FROM = "blockedFrom/"
        /** Who has listened to a voice message, under the name of the message. */
        internal const val HEARD = "heard/"
        private const val FELT = "felt/"
        private val HEARERS = kotlinx.serialization.builtins.MapSerializer(kotlinx.serialization.serializer<String>(), kotlinx.serialization.serializer<Long>())
        private const val TOO_LATE = 12 * 3_600_000L
        /** How long "Delete for me" can be taken back. */
        const val UNDO = 6_000L
        /** How long forwarding waits for a file that another phone of the chat sends. */
        internal var FETCH_WAIT = 30_000L
        /** The longest live location that can be chosen, with room to spare. */
        private const val MAX_LIVE = 9 * 3_600_000L
    }
}

/** The extra of a text after an edit: the card of a link goes when the link is no longer in the words. */
internal fun Extra.edited(text: String, mentions: List<Mention>): String {
    val next = copy(mentions = mentions, link = link?.takeIf { text.contains(it.url) })
    return if (next.bare) "" else json.encodeToString(Extra.serializer(), next)
}

@kotlinx.serialization.Serializable data class CallNote(val video: Boolean, val end: Int, val millis: Long)
