package app.relay.core

import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Everything a person does with chats, people, groups, stories and lists. */
class Chats internal constructor(private val e: Engine) {

    // ---- building blocks, used inside transactions

    internal fun Tx.ensure(id: String): Chat = chat(id) ?: Chat(id, if (id == e.need().id) ChatKind.SELF else ChatKind.DIRECT, lastAt = e.now(), timer = e.settings.value.timer).also {
        put(it)
        if (id == e.need().id && contact(id) == null) put(Contact(id, e.need().name, e.need().handle, bond = Bond.ME))
    }

    internal fun Tx.notice(chat: String, n: Notice, guid: String = newId(), at: Long = e.now()) {
        add(Message(guid = "n-$guid", chat = chat, sender = n.who.firstOrNull() ?: e.need().id, mine = false, at = at, kind = MessageKind.NOTICE,
            extra = json.encodeToString(Notice.serializer(), n), state = SendState.READ, read = true))
        refresh(chat)
    }

    /** Everybody who gets what is written in this chat, without this account itself. */
    private fun Tx.audience(chat: Chat): List<String> = when (chat.kind) {
        ChatKind.DIRECT -> listOf(chat.id)
        ChatKind.GROUP -> members(chat.id).filter { it != e.need().id }
        else -> emptyList()
    }

    /** Queues content for a chat, with a copy for this person's other phones. */
    internal fun Tx.say(chat: Chat, body: Content, guid: String = newId(), shows: Boolean = false, ready: Boolean = true) {
        val to = audience(chat)
        with(e) { post(body, to, guid, chat.id.takeIf { chat.kind == ChatKind.GROUP }, chat.id, shows, ready = ready) }
    }

    private fun Tx.writable(id: String): Chat {
        val c = ensure(id)
        check(!c.left) { "left" }
        check(c.kind != ChatKind.DIRECT || contact(id)?.bond == Bond.FRIEND) { "not_connected" }
        return c
    }

    private fun Tx.show(c: Chat, guid: String, kind: Int, body: String, extra: String = "", reply: String = "", forwarded: Int = 0) {
        add(Message(guid = guid, chat = c.id, sender = e.need().id, mine = true, at = e.now(), kind = kind, body = body, extra = extra, reply = reply, forwarded = forwarded, timer = c.timer))
        if (c.archived || c.draft.isNotEmpty() || c.markedUnread) put(c.copy(archived = false, draft = "", markedUnread = false))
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
        forget(guid)
        dropReactions(guid); dropReceipts(guid); dropOldText(guid); dropBallots(guid); dropOutboxOf(guid); dropSent(guid); dropMessage(guid); dropKv(Engine.WHY + guid)
    }

    /** "This message was deleted": the place stays, the content goes. */
    internal fun Tx.tombstone(m: Message) {
        forget(m.guid, m.mine)
        dropReactions(m.guid); dropOldText(m.guid); dropBallots(m.guid); dropSent(m.guid)
        update(m.copy(body = "", extra = "", reply = "", deleted = true, starred = false, pinned = 0, read = true, kind = MessageKind.TEXT))
        refresh(m.chat)
    }

    internal fun Tx.eraseChat(id: String, whole: Boolean) {
        guids(id).forEach { erase(it) }
        laterOf(id).forEach { dropLater(it.guid); erase(it.guid) }
        if (whole) {
            dropMembers(id); dropItems(id); dropLists(id); dropCallsOf(id); dropRemindersOf(id); dropParked(id)
            dropChat(id)
        } else refresh(id)
        after { e.emit(Event.Quiet(id)) }
    }

    internal fun Tx.eraseStory(guid: String) {
        forget(guid, story(guid)?.who == e.need().id)
        dropOutboxOf(guid); dropSent(guid); dropViewers(guid); dropStory(guid)
    }

    // ---- messages

    suspend fun send(
        chat: String, text: String, files: List<FileRow> = emptyList(), reply: Message? = null, mentions: List<Mention> = emptyList(),
        link: LinkCard? = null, forwarded: Int = 0,
    ): String = e.tx {
        fits(text, files)
        val c = writable(chat)
        val guid = newId()
        files.forEach { add(it.copy(id = 0, message = guid, state = FileState.READY)) }
        deliver(c, guid, text, files, quote(reply), Extra(mentions, link), forwarded)
        guid
    }

    private fun fits(text: String, files: List<FileRow>) {
        require(text.isNotBlank() || files.isNotEmpty()) { "empty" }
        require(text.length <= MAX_TEXT) { "too_long" }
    }

    private fun Tx.quote(m: Message?) = m?.let { val f = files(it.guid).firstOrNull(); Quote(it.guid, it.sender, it.body.take(140), f?.kind ?: -1, f?.takeIf { x -> x.kind == FileKind.IMAGE || x.kind == FileKind.VIDEO }?.thumb?.b64().orEmpty(), story(it.guid) != null) }
    private fun Extra.text() = if (mentions.isEmpty() && link == null) "" else json.encodeToString(Extra.serializer(), this)
    private fun Quote?.text() = this?.let { json.encodeToString(Quote.serializer(), it) }.orEmpty()

    /** The attachments are in the database already. */
    private fun Tx.deliver(c: Chat, guid: String, text: String, files: List<FileRow>, quote: Quote?, extra: Extra, forwarded: Int = 0) {
        show(c, guid, MessageKind.TEXT, text, extra.text(), quote.text(), forwarded)
        val local = c.kind == ChatKind.SELF && devices(e.need().id).isEmpty() // a note to oneself on the only phone goes nowhere
        say(c, Text(text, files.map { it.ref() }, quote, extra.mentions, extra.link, forwarded, c.timer), guid, shows = true, ready = files.isEmpty() || local)
        if (files.isNotEmpty()) after { e.media.resume() }
    }

    // ---- stickers

    /** Keeps a copy of a sticker, so it stays when the message goes. */
    suspend fun keepSticker(f: FileRow) {
        val own = if (f.message.isEmpty()) f else e.media.copy(f)
        e.tx { add(own.copy(id = 0, message = SHELF, name = f.hash.ifEmpty { f.name }, state = FileState.READY)) }
    }

    suspend fun dropSticker(f: FileRow) = e.tx { dropFile(f.id); after { e.files.drop(f.path) } }

    suspend fun sendSticker(chat: String, f: FileRow, reply: Message? = null) = send(chat, "", listOf(e.media.copy(f)), reply)

    // ---- messages that wait for their time

    suspend fun schedule(chat: String, at: Long, text: String, files: List<FileRow> = emptyList(), reply: Message? = null, mentions: List<Mention> = emptyList(), link: LinkCard? = null): String = e.tx {
        fits(text, files)
        require(at > e.now()) { "past" }
        val c = writable(chat)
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
        later(guid)?.let { put(it.copy(at = at, failed = "")) }
        planned()
    }

    suspend fun rewriteLater(guid: String, text: String) = e.tx {
        val l = later(guid) ?: return@tx
        fits(text, files(guid))
        put(l.copy(body = text, extra = if (l.extra.isEmpty()) "" else json.decodeFromString(Extra.serializer(), l.extra).copy(mentions = emptyList()).text()))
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
        val c = writable(l.chat)
        dropLater(l.guid)
        val extra = if (l.extra.isEmpty()) Extra() else json.decodeFromString(Extra.serializer(), l.extra)
        deliver(c, l.guid, l.body, files(l.guid), if (l.reply.isEmpty()) null else json.decodeFromString(Quote.serializer(), l.reply), extra)
    }

    /** Sends what is due. One that cannot go, because the person left meanwhile, stays with the reason and does not stop the others. */
    internal fun Tx.releaseDue(now: Long) {
        val due = dueLater(now)
        fun stop(l: Later, why: String) { val x = l.copy(failed = why); put(x); after { e.emit(Event.Stuck(x)) } }
        due.forEach { l ->
            if (now - l.at > TOO_LATE) stop(l, "late") // the phone was off; "good morning" two days later is for the person to decide
            else try { release(l) } catch (x: IllegalStateException) { stop(l, x.message ?: "failed") }
        }
        if (due.isNotEmpty()) after { e.emit(Event.Planned) }
    }

    /** Sends a message again that did not go. When nothing of it waits to go any more, it is made anew from what is shown. */
    suspend fun retry(guid: String) = e.tx {
        val m = message(guid)?.takeIf { it.mine && !it.deleted } ?: return@tx
        dropKv(Engine.WHY + guid)
        val row = outboxOf(guid)
        if (row != null) update(row.copy(tries = 0, nextAt = 0))
        else if (m.kind == MessageKind.TEXT) {
            val c = writable(m.chat)
            val files = files(guid).filter { it.path != null }
            files.forEach { update(it.copy(blob = "")) } // what the service kept is gone after its days: up again
            val x = if (m.extra.isEmpty()) Extra() else json.decodeFromString(Extra.serializer(), m.extra)
            val q = if (m.reply.isEmpty()) null else json.decodeFromString(Quote.serializer(), m.reply)
            say(c, Text(m.body, files.map { it.ref() }, q, x.mentions, x.link, m.forwarded, c.timer), guid, shows = true, ready = files.isEmpty())
        } else return@tx
        update(m.copy(state = SendState.WAITING))
        refresh(m.chat)
        after { e.wakeSender(); e.media.resume() }
    }

    /** Why a message did not go, or still waits: one of the WHY_ words of [Engine], or null. */
    fun why(guid: String) = e.dao.kvFlow(Engine.WHY + guid).map { it?.decodeToString() }

    suspend fun edit(m: Message, text: String, mentions: List<Mention> = emptyList()) = e.tx {
        val now = message(m.guid) ?: return@tx
        if (!now.mine || now.deleted || now.kind != MessageKind.TEXT || now.body == text || text.isBlank() || text.length > MAX_TEXT || e.now() - now.at > EDIT_TIME) return@tx
        add(OldText(message = now.guid, body = now.body, at = maxOf(now.edited, now.at)))
        val old = if (now.extra.isEmpty()) Extra() else json.decodeFromString(Extra.serializer(), now.extra)
        update(now.copy(body = text, edited = e.now(), extra = json.encodeToString(Extra.serializer(), old.copy(mentions = mentions))))
        say(writable(now.chat), EditText(now.guid, text, mentions))
    }

    suspend fun delete(all: List<Message>, everywhere: Boolean) = e.tx {
        for (m in all.mapNotNull { message(it.guid) }) {
            val c = chat(m.chat) ?: continue
            val may = m.mine || c.kind == ChatKind.GROUP && member(c.id, e.need().id)?.admin == true
            val unsent = m.mine && m.state != SendState.SENT && outboxOf(m.guid)?.tries == 0
            if (everywhere && may && !m.deleted && !unsent) {
                dropOutboxOf(m.guid)
                tombstone(m)
                say(c, Delete(m.guid))
            } else {
                erase(m.guid)
            }
        }
        all.map { it.chat }.distinct().forEach { refresh(it) }
        if (!everywhere) sync(SyncErase(all.map { it.guid }))
    }

    suspend fun react(m: Message, emoji: String?) = e.tx {
        val c = writable(m.chat)
        if (emoji == null) dropReaction(m.guid, e.need().id) else put(Reaction(m.guid, e.need().id, emoji, e.now()))
        say(c, React(m.guid, emoji))
    }

    suspend fun pin(m: Message, on: Boolean) = e.tx {
        val now = message(m.guid)?.takeIf { !it.deleted } ?: return@tx
        val c = writable(m.chat)
        check(c.kind != ChatKind.GROUP || member(c.id, e.need().id)?.admin == true) { "admin_only" }
        update(now.copy(pinned = if (on) e.now() else 0))
        val guid = newId()
        if (on) notice(c.id, Notice("pinned", listOf(e.need().id), m.guid), guid)
        say(c, Pin(m.guid, on), guid)
    }

    suspend fun star(all: List<Message>, on: Boolean) = e.tx { all.forEach { m -> message(m.guid)?.let { update(it.copy(starred = on)) } }; with(e.mirror) { starred(all.map { it.guid }, on) } }

    /** Forwards messages, with their files, to several chats. */
    suspend fun forward(all: List<Message>, to: List<String>) {
        for (chat in to) for (m in all.sortedBy { it.at }) {
            if (m.deleted) continue
            if (m.kind == MessageKind.PLACE) { val p = json.decodeFromString(Content.serializer(), m.extra) as Place; sendPlace(chat, p.copy(until = 0)); continue } // where it was, not a live share
            if (m.kind == MessageKind.CARD) { sendCard(chat, json.decodeFromString(Content.serializer(), m.extra) as PersonCard); continue }
            if (m.kind != MessageKind.TEXT) continue
            val files = e.tx { files(m.guid) }.filter { it.state == FileState.READY && !it.once }.map { e.media.copy(it) }
            if (m.body.isBlank() && files.isEmpty()) continue
            val link = m.extra.ifEmpty { null }?.let { json.decodeFromString(Extra.serializer(), it).link }
            send(chat, m.body, files, link = link, forwarded = m.forwarded + 1)
        }
    }

    suspend fun search(text: String, chat: String? = null): List<Hit> {
        val words = text.split(Regex("[\\s\"*]+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        return e.tx { search(words.joinToString(" ") { "\"$it*\"" }, chat) }
    }

    // ---- reading

    private var reading: Job? = null

    /** Messages that arrive while the chat is on screen are read together, not one by one. */
    internal fun readSoon(chat: String) {
        reading?.cancel()
        reading = e.scope.launch { delay(400); if (e.open.value == chat) read(chat) }
    }

    suspend fun read(chat: String) = e.tx {
        val c = chat(chat) ?: return@tx
        val all = unread(chat)
        if (c.markedUnread || c.mentions > 0) put(c.copy(markedUnread = false, mentions = 0))
        if (all.isEmpty()) return@tx
        val upTo = all.maxOf { it.at }
        markRead(chat, upTo, e.now())
        refresh(chat)
        if (e.settings.value.readReceipts) all.filter { it.kind != MessageKind.NOTICE }.groupBy { it.sender }.forEach { (who, m) ->
            m.chunked(200).forEach { part -> with(e) { post(Receipts(true, part.map { it.guid }), listOf(who), group = chat.takeIf { c.kind == ChatKind.GROUP }) } }
        }
        sync(SyncRead(chat, upTo))
        after { e.upkeep(); e.emit(Event.Quiet(chat)) }
    }

    /** News for this person's other phones only. */
    internal fun Tx.sync(body: Content) {
        val me = e.need().id
        if (devices(me).isNotEmpty()) with(e) { post(body, listOf(me)) }
    }

    // ---- hints

    private var typingAt = 0L

    fun typing(chat: String, on: Boolean, voice: Boolean = false) {
        if (!e.settings.value.typing) return
        val t = e.now()
        if (on && t - typingAt < 3_000) return
        typingAt = if (on) t else 0
        e.scope.launch {
            val c = e.tx { chat(chat)?.let { it to audience(it) } } ?: return@launch
            val group = chat.takeIf { c.first.kind == ChatKind.GROUP }
            val to = c.second.filter { e.live.value[it]?.online == true } // nobody else could see it
            if (to.isNotEmpty()) e.whisper(to, Typing(on, voice), group)
        }
    }

    /** Asks a contact's phone whether it is there, and says that this one is. */
    fun hereIAm(who: Collection<String>, online: Boolean = true) {
        if (e.settings.value.presence) e.whisper(who, Presence(online, if (online) 0 else e.now()))
    }

    private val answered = HashMap<String, Long>()

    internal fun answerPresence(who: String) = synchronized(answered) {
        val t = e.now()
        if (e.settings.value.presence && t - (answered[who] ?: 0) > 5_000) {
            answered[who] = t
            e.whisper(listOf(who), Presence(true, t)) // "seen" is set: this is an answer and needs none itself
        }
    }

    // ---- chat settings

    suspend fun change(id: String, f: (Chat) -> Chat) = e.tx { val was = ensure(id); val now = f(was); put(now); with(e.mirror) { chatChanged(was, now) } }

    suspend fun setTimer(id: String, seconds: Int) = e.tx {
        val c = writable(id)
        if (c.kind == ChatKind.GROUP) {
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
        sync(SyncErase(chat = id))
    }

    suspend fun folder(name: String, chats: List<String>, id: Long = 0): Long = e.tx {
        val key = put(Folder(id, name, 0)).let { if (id != 0L) id else it }
        val were = this.chats().filter { it.folder == key }.map { it.id }
        emptyFolder(key)
        chats.forEach { c -> chat(c)?.let { put(it.copy(folder = key)) } }
        with(e.mirror) { foldersChanged((were + chats).distinct()) }
        key
    }

    suspend fun dropFolder(id: Long) = e.tx { val were = chats().filter { it.folder == id }.map { it.id }; emptyFolder(id); dropFolder(id); with(e.mirror) { foldersChanged(were) } }

    // ---- people

    internal fun card() = e.need().let { ProfileCard(it.name, it.handle, it.about, it.avatar?.takeIf { a -> a.blob.isNotEmpty() }, it.mark) }

    internal fun Tx.syncContact(c: Contact) =
        sync(SyncContact(Person(c.id, c.name, c.handle, e.crypto.identityOf(c.id)?.b64().orEmpty()), c.about, c.bond, c.alias, c.mark))

    /**
     * Asks to connect. [key] is the fingerprint from a friend code; when it does not match, somebody
     * is answering in the other person's place and nothing is sent.
     */
    suspend fun ask(id: String, name: String = "", handle: String = "", key: String? = null, secret: String? = null, scanned: Boolean = false, note: String = "") {
        val me = e.need()
        require(id != me.id) { "yourself" }
        if (!e.meet(id, emptyList())) throw Refused(404, "not_found")
        e.tx {
            val got = Crypto.fingerprint(e.crypto.identityOf(id)!!)
            check(key == null || key == got) { "wrong_key" }
            val c = contact(id) ?: Contact(id, name, handle)
            if (c.bond == Bond.FRIEND) { put(c.copy(verified = c.verified || scanned && key != null)); return@tx }
            val accept = c.bond == Bond.ASKING
            val next = c.copy(name = c.name.ifEmpty { name }, handle = c.handle.ifEmpty { handle }, bond = if (accept) Bond.FRIEND else Bond.ASKED, verified = scanned && key != null, profileAt = e.now())
            put(next)
            with(e) { post(Hello(card(), accept, secret, note), listOf(id)) }
            if (accept) { ensure(id); notice(id, Notice("friends", listOf(id))) }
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
            ensure(id)
            notice(id, Notice("friends", listOf(id)))
            with(e) { post(Hello(card(), accept = true), listOf(id)) }
        }
        syncContact(next)
    }

    suspend fun block(id: String, on: Boolean) = e.tx {
        val c = contact(id) ?: Contact(id)
        val next = c.copy(bond = if (on) Bond.BLOCKED else Bond.STRANGER)
        put(next)
        syncContact(next)
        after { e.emit(Event.Quiet(id)) }
    }

    suspend fun remove(id: String) = e.tx {
        val c = contact(id) ?: return@tx
        with(e) { post(Bye, listOf(id)) }
        put(c.copy(bond = Bond.STRANGER, favourite = false, verified = false))
        eraseChat(id, true)
        syncContact(c.copy(bond = Bond.STRANGER))
    }

    suspend fun changeContact(id: String, f: (Contact) -> Contact) = e.tx { contact(id)?.let { val n = f(it); put(n); syncContact(n); with(e.mirror) { personChanged(it, n) } } }

    // ---- groups

    suspend fun createGroup(title: String, people: List<String>, about: String = "", picture: FileRow? = null, until: Long = 0, dye: Int = -1): String = e.tx {
        require(title.isNotBlank()) { "empty" }
        require(people.size < Engine.MAX_GROUP) { "too_many" }
        val id = newId()
        val c = Chat(id, ChatKind.GROUP, title.trim().take(80), about.trim().take(500), avatar = picture?.let { "${it.path}:${it.key}" }, lastAt = e.now(), timer = e.settings.value.timer, until = until, hue = dye.takeIf { it in 0..7 } ?: -1)
        put(c)
        put(Member(id, e.need().id, true))
        people.distinct().filter { contact(it)?.bond == Bond.FRIEND }.forEach { put(Member(id, it, false)) }
        notice(id, Notice("created", listOf(e.need().id), title.trim()))
        publish(chat(id)!!, picture)
        if (until > 0) after { e.upkeep() }
        id
    }

    /** Sends the group as it now stands to everybody in it, and to [also], who were just removed. */
    internal fun Tx.publish(c: Chat, picture: FileRow? = null, also: List<String> = emptyList()) {
        val me = e.need()
        check(member(c.id, me.id)?.admin == true) { "admin_only" }
        val now = chat(c.id) ?: c // counters may have moved since [c] was read
        val next = now.copy(title = c.title, about = c.about, avatar = c.avatar, timer = c.timer, until = c.until, rev = maxOf(now.rev + 1, e.now()))
        put(next)
        val people = members(c.id).map { who ->
            val admin = member(c.id, who)!!.admin
            if (who == me.id) Person(me.id, me.name, me.handle, e.crypto.identityKey.b64(), admin)
            else (contact(who) ?: Contact(who)).let { Person(who, it.name, it.handle, e.crypto.identityOf(who)?.b64().orEmpty(), admin) }
        }.filter { it.key.isNotEmpty() }
        val avatar = picture?.ref() ?: kv("picture/${c.id}")?.let { json.decodeFromString(FileRef.serializer(), it.decodeToString()) }
        val state = GroupState(next.rev, next.title, people, next.about, avatar, next.timer, next.until, next.hue)
        val guid = newId()
        with(e) { post(state, people.map { it.id }.filter { it != me.id } + also, guid, c.id, c.id, ready = picture == null) }
        if (picture != null) { // the picture has to be on the server before the news about it
            add(picture.copy(id = 0, message = guid, state = FileState.READY))
            after { e.media.resume() }
        }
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

    suspend fun addPeople(id: String, people: List<String>) = e.tx {
        val c = writable(id)
        val now = members(id)
        val new = people.filter { it !in now && contact(it)?.bond == Bond.FRIEND }
        require(now.size + new.size <= Engine.MAX_GROUP) { "too_many" }
        if (new.isEmpty()) return@tx
        new.forEach { put(Member(id, it, false)) }
        notice(id, Notice("added", listOf(e.need().id) + new))
        publish(c)
    }

    suspend fun removePerson(id: String, who: String) = e.tx {
        val c = writable(id)
        dropMember(id, who)
        notice(id, Notice("removed", listOf(e.need().id, who)))
        publish(c, also = listOf(who))
    }

    suspend fun setAdmin(id: String, who: String, on: Boolean) = e.tx {
        val c = writable(id)
        check(member(id, e.need().id)?.admin == true) { "admin_only" }
        check(on || members(id).any { it != who && member(id, it)!!.admin }) { "last_admin" }
        // This phone may give up its own rights; the news still has to go out while it has them.
        if (who == e.need().id && !on) {
            put(Member(id, who, true))
            publish(c)
            return@tx
        }
        put(Member(id, who, on))
        publish(c)
    }

    suspend fun leave(id: String) = e.tx {
        val c = chat(id) ?: return@tx
        if (c.left) return@tx
        say(c, Leave)
        dropMember(id, e.need().id)
        notice(id, Notice("left", listOf(e.need().id)))
        put(chat(id)!!.copy(left = true))
    }

    internal fun Tx.memberLeft(chat: String, who: String, guid: String, at: Long) {
        if (chat(chat)?.kind != ChatKind.GROUP) return
        dropMember(chat, who)
        notice(chat, Notice("left", listOf(who)), guid, at)
        if (who == e.need().id) return put(chat(chat)!!.copy(left = true))
        // A group must not be left without somebody who can change it. Every phone picks the same person.
        val left = members(chat).sorted()
        if (left.isNotEmpty() && left.none { member(chat, it)!!.admin }) put(Member(chat, left.first(), true))
    }

    // ---- status

    suspend fun postStory(text: String, style: Int, file: FileRow?, hours: Int, hideFrom: Set<String>) = e.tx {
        val me = e.need()
        val guid = newId()
        val t = e.now()
        add(Story(guid, me.id, t, t + hours * Engine.HOUR, text, style, true))
        file?.let { add(it.copy(id = 0, message = guid, state = FileState.READY)) }
        if (contact(me.id) == null) put(Contact(me.id, me.name, me.handle, bond = Bond.ME, avatar = me.picture))
        with(e) { post(StoryPost(text, style, file?.ref(), hours), friends().map { it.id }.filter { it !in hideFrom }, guid, chat = me.id, ready = file == null) }
        after { e.media.resume(); e.upkeep() }
    }

    suspend fun seenStory(s: Story) = e.tx {
        if (s.seen || s.who == e.need().id) return@tx
        storySeen(s.guid)
        if (e.settings.value.readReceipts) with(e) { post(StorySeen(s.guid), listOf(s.who)) }
    }

    suspend fun deleteStory(s: Story) = e.tx {
        eraseStory(s.guid)
        if (s.who == e.need().id) with(e) { post(Delete(s.guid), friends().map { it.id }, chat = s.who) }
    }

    // ---- places, polls, games, lists

    suspend fun sendPlace(chat: String, p: Place): String = e.tx {
        val c = writable(chat)
        val guid = newId()
        show(c, guid, MessageKind.PLACE, p.label, json.encodeToString(Content.serializer(), p))
        say(c, p, guid, shows = true)
        guid
    }

    suspend fun movePlace(guid: String, lat: Double, lon: Double, accuracy: Float, until: Long) = e.tx {
        val m = message(guid)?.takeIf { it.mine && it.kind == MessageKind.PLACE && !it.deleted } ?: return@tx
        val old = json.decodeFromString(Content.serializer(), m.extra) as Place
        val next = old.copy(lat = lat, lon = lon, accuracy = accuracy, until = minOf(until, old.until))
        update(m.copy(extra = json.encodeToString(Content.serializer(), next)))
        chat(m.chat)?.takeIf { !it.left }?.let { say(it, PlaceMove(guid, lat, lon, accuracy, next.until)) }
    }

    suspend fun sendPoll(chat: String, p: Poll) = e.tx {
        require(p.question.isNotBlank() && p.options.size in 2..12) { "empty" }
        val c = writable(chat)
        val guid = newId()
        show(c, guid, MessageKind.POLL, p.question, json.encodeToString(Content.serializer(), p))
        say(c, p, guid, shows = true)
    }

    suspend fun sendCard(chat: String, k: PersonCard) = e.tx {
        require(k.name.isNotBlank() && (k.phones.isNotEmpty() || k.mails.isNotEmpty() || k.person != null)) { "empty" }
        val c = writable(chat)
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
        val c = writable(chat)
        val guid = newId()
        show(c, guid, MessageKind.MEET, x.title, json.encodeToString(Content.serializer(), x))
        put(Ballot(guid, e.need().id, "0")) // who calls a meeting comes to it
        say(c, x, guid, shows = true)
        guid
    }

    /** Moves or calls off a meeting. Answers given for another time no longer count. */
    suspend fun changeMeet(m: Message, x: Meet) = e.tx {
        val now = message(m.guid)?.takeIf { it.mine && it.kind == MessageKind.MEET && !it.deleted } ?: return@tx
        moveMeet(now, x)
        say(writable(now.chat), MeetMove(now.guid, x))
    }

    internal fun Tx.moveMeet(m: Message, x: Meet) {
        val old = json.decodeFromString(Content.serializer(), m.extra) as Meet
        if (old.from != x.from) { dropBallots(m.guid); put(Ballot(m.guid, m.sender, "0")) }
        update(m.copy(body = x.title, edited = e.now(), extra = json.encodeToString(Content.serializer(), x)))
    }

    suspend fun vote(m: Message, picks: List<Int>) = e.tx {
        put(Ballot(m.guid, e.need().id, picks.joinToString(",")))
        say(writable(m.chat), Vote(m.guid, picks))
    }

    suspend fun inviteToGame(chat: String, r: Room) = e.tx {
        val c = writable(chat)
        val g = GameInvite(r.id, r.kind, r.secret)
        val guid = newId()
        show(c, guid, MessageKind.GAME, "", json.encodeToString(Content.serializer(), g))
        say(c, g, guid, shows = true)
    }

    suspend fun createList(chat: String, title: String): String = e.tx {
        require(title.isNotBlank()) { "empty" }
        val c = writable(chat)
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
        say(writable(l.chat), ListState(n.id, n.title, n.at, n.gone))
    }

    suspend fun putItem(list: ListRow, x: ListItem) = e.tx {
        val n = x.copy(at = maxOf(e.now(), (item(x.id)?.at ?: 0) + 1), who = e.need().id)
        put(n)
        say(writable(list.chat), ListEntry(n.list, n.id, n.text, n.done, n.position, n.at, n.gone))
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
        }
    }

    companion object {
        const val MAX_TEXT = 20_000
        /** How long a message can be edited. */
        const val EDIT_TIME = 24 * 3_600_000L
        private const val TOO_LATE = 12 * 3_600_000L
    }
}

@kotlinx.serialization.Serializable data class CallNote(val video: Boolean, val end: Int, val millis: Long)
