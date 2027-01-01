package app.relay.core

/** Opens what arrives and files it. Nothing is acknowledged before it is stored. */
internal class Inbox(private val e: Engine) {
    private val owed = HashMap<Pair<String, String?>, MutableList<String>>() // delivery receipts: one message per person, chat and batch
    private val resets = HashMap<String, MutableList<Long>>()
    private val renewed = HashMap<String, Long>()

    suspend fun take(f: Frame, socket: Api.Socket) {
        when (f.type) {
            "msgs" -> {
                val was = e.caughtUp.value
                e.caughtUp.value = false
                e.settled()
                // A phone that cannot keep a message must not say that it has it, or nobody has it any more. What came before it counts;
                // the rest stays with the service, and the line opens again after a while (see [Engine.connectLoop]).
                val done = ArrayList<Long>()
                val stuck = try { for (d in f.msgs) { open(d); if (d.id > 0) done += d.id }; null } catch (x: Exception) { if (!Trouble.storage(x)) throw x; x }
                if (owed.isNotEmpty()) {
                    val all = owed.toMap()
                    try { e.tx { with(e) { all.forEach { (to, ids) -> post(Receipts(false, ids), listOf(to.first), group = to.second) } } }; owed.clear() }
                    catch (x: Exception) { if (stuck == null || !Trouble.storage(x)) throw x } // owed until there is room again
                }
                done.ifEmpty { null }?.let(socket::ack)
                if (stuck != null) throw stuck
                if (was) e.caughtUp.value = true // the service says "idle" only after what had waited there, not after each message on the open line
            }
            "room" -> f.room?.let { e.emit(Event.Table(it.copy(got = mono() - e.net().delay))); socket.fresh() }
            "live" -> if (f.id.isNotEmpty() && f.seat >= 0) e.emit(Event.Signal(f.id, f.seat, f.what, f.value))
            "clock" -> if (f.n != Api.PROBE) socket.clocked()
            "wake" -> e.wakeKnown.value = f.known
            "last" -> e.tx { f.of.forEach { (who, at) -> if (e.live.value[who]?.online != true) seenIs(who, at) } }
            "busy" -> e.inCalls(f.of)
            "idle" -> e.caughtUp.value = true
            "got" -> { e.tx { dropHeld(f.ids) }; if (f.ids.size >= 100) e.media.tell() }
        }
    }

    private suspend fun open(d: Delivery) {
        val m = e.need()
        e.atLeast(d.ts)
        try {
            e.tx {
                packetOf(e.crypto.open(m.id, m.device, d))?.let { p ->
                    handle(m, d, p)
                    if (d.id > 0) with(e.account) { missed(d.from, d.fromDevice, d.ts, d.guid, p) }
                }
            }
        } catch (_: Crypto.Seen) {
        } catch (x: Crypto.Broken) {
            e.onFault(x)
            if (d.id > 0) e.tx { askAgain(m, d) }
        } catch (x: Exception) {
            owed.values.forEach { it.remove(d.guid) }; owed.values.removeAll { it.isEmpty() }
            if (Trouble.storage(x)) throw x
            // Our own fault, not the message's: keep the encryption in step and go on.
            e.fault("message skipped", x)
            runCatching { e.tx { e.crypto.open(m.id, m.device, d) } }
        }
    }

    /** The two phones lost step, for example after a restore. Start over and ask for the message again. */
    private fun Tx.askAgain(m: Me, d: Delivery) {
        val c = contact(d.from)
        val known = d.from == m.id || c != null && c.bond != Bond.BLOCKED && (c.bond >= Bond.ASKED || sharedGroups(d.from) > 0)
        if (!known) return
        val t = e.now()
        val recent = resets.getOrPut("${d.from}/${d.fromDevice}") { ArrayList() }.apply { removeAll { t - it > Engine.HOUR } }
        if (recent.size < 5) { // a broken peer must not keep both phones busy
            recent += t
            e.crypto.renew(d.from, d.fromDevice)
        }
        with(e) { post(Resend(listOf(d.guid)), listOf(d.from)) }
        val guid = d.guid.trimEnd('~') // a repeat stands for the same message
        if (d.from != m.id && chat(d.from) != null && message(guid) == null) {
            add(Message(guid = guid, chat = d.from, sender = d.from, mine = false, at = d.ts, kind = MessageKind.LOST, state = SendState.DELIVERED))
            refresh(d.from)
        }
    }

    private fun Tx.handle(m: Me, d: Delivery, p: Packet) {
        message(p.id)?.takeIf { it.kind == MessageKind.LOST && it.sender == d.from }?.let { dropMessage(it.guid); refresh(it.chat) }
        if (d.from == m.id) return own(m, d, p)
        val c = contact(d.from)
        val b = p.body
        if (c?.bond == Bond.BLOCKED) {
            // Blocking leaves the shared groups as they are: who is in them must stay true, or what is written there reaches people
            // who were removed. A blocked person who ends the friendship is not a friend again after unblocking.
            if (p.group != null && (b is GroupState || b is Leave)) {
                if (b is GroupState) return with(e.joins) { groupState(m, d.from, false, p.group, b, d.ts); joined(p.group) }
                return with(e.chats) { memberLeft(p.group, d.from, p.id, d.ts, (b as Leave).quiet) }
            }
            if (b is Bye && p.group == null) dropKv(Chats.BLOCKED_FROM + d.from)
            return
        }
        // Nothing of this says that the person is there: a phone fetches messages and confirms them by itself. Only [Presence] does.
        if (b is Hello) return hello(d, b, c)
        if (b is JoinAsk) return with(e.joins) { asked(d.from, d.ts, b) }
        if (b is Moved) return with(e.moves) { heard(d.from, b) }
        if (b is Resend) return resend(d, b)
        if (p.group != null) {
            if (b is GroupState) return with(e.joins) { groupState(m, d.from, c?.bond == Bond.FRIEND || waiting(p.group, d.from, b), p.group, b, d.ts); joined(p.group) }
            val chat = chat(p.group)
            if (chat?.left == true) return
            if (chat == null || member(p.group, d.from) == null) {
                if (d.id > 0 && (c?.bond == Bond.FRIEND || chat != null)) add(Parked(group = p.group, who = d.from, packet = json.encodeToString(Packet.serializer(), p), at = d.ts))
                return
            }
            // Only admins write: something new from somebody else is left aside, whatever app sent it. Reacting, voting, editing or
            // deleting what was there before stays possible. What was written before the switch still counts.
            if (b.new && with(e.chats) { silenced(chat, d.from, d.ts) }) return
            return content(m, p.group, d.from, d.fromDevice, p, d.ts)
        }
        if (c?.bond != Bond.FRIEND && !(b is CallSignal && e.callOpen(b.call))) return
        if (b is Bye) { if (c?.bond != Bond.FRIEND) return; put(c.copy(bond = Bond.STRANGER)); with(e.faces) { bond(c.copy(bond = Bond.STRANGER)) }; return with(e.chats) { notice(c.id, Notice("bye", listOf(c.id))) } }
        content(m, d.from, d.from, d.fromDevice, p, d.ts)
    }

    /** A copy from another phone of the same person. */
    private fun Tx.own(m: Me, d: Delivery, p: Packet) {
        when (val b = p.body) {
            is SyncRead -> { markRead(b.chat, b.at, e.now()); refresh(b.chat); after { e.emit(Event.Quiet(b.chat, seen = true)); e.upkeep() } }
            is Past -> if (b.to == m.device && b.packet.body !is Past && !goneSince(b)) handle(m, Delivery(1, b.wire, b.from, b.device, "", "", b.at), b.packet)
            is SyncErase -> with(e.chats) { b.chat?.let { id -> eraseChat(id, b.whole && chat(id)?.let { it.kind != ChatKind.GROUP || it.left } == true) }; b.ids.forEach { id -> message(id)?.let { erase(id); refresh(it.chat) } } }
            is SyncLooks -> { with(e.mirror) { take(b) }; b.copied?.let { with(e.account) { heard(d.fromDevice, it) } }; b.link?.let { e.account.came(d.fromDevice, it) } }
            is SyncContact -> {
                val c = contact(b.person.id) ?: Contact(b.person.id)
                val was = b.was ?: if (c.bond == Bond.FRIEND) Bond.FRIEND else null
                if (b.state != Bond.BLOCKED || was == Bond.STRANGER) dropKv(Chats.BLOCKED_FROM + c.id) else if (was != null) put(Kv(Chats.BLOCKED_FROM + c.id, was.toString().encodeToByteArray()))
                put(c.copy(name = b.person.name, handle = b.person.handle, about = b.about, bond = b.state, alias = b.alias, mark = b.mark?.let(Mark::checked) ?: c.mark))
                with(e.faces) { bond(contact(c.id)!!, here = false) }
                if (b.person.key.isNotEmpty()) e.crypto.learn(b.person.id, b.person.key.unb64())
                if (b.state == Bond.FRIEND && c.bond != Bond.FRIEND) with(e.chats) { ensure(b.person.id) } // a new name for somebody brings no deleted chat back
            }
            is ProfileCard -> with(e) { saveMe(need().copy(name = b.name, handle = b.handle, about = b.about, avatar = b.avatar, mark = b.mark?.let(Mark::checked) ?: need().mark)); after { media.fetchAvatar(null, b.avatar) } }
            is OldFaces -> with(e.faces) { own(p.chat, b) }
            is Heard -> b.ids.take(50).forEach { id -> message(id)?.takeIf { !it.mine && !it.deleted }?.let { with(e.chats) { heardBy(id, m.id, d.ts) } } }
            is Resend -> resend(d, b)
            is Want -> with(e.finder) { wanted(m.id, d.fromDevice, null, null, b) }
            is Have -> with(e.finder) { found(m.id, d.fromDevice, b) }
            is Hand -> with(e.straight) { heard(m.id, d.fromDevice, null, null, b) }
            is GroupState -> groupState(m, d.from, true, p.group ?: return, b, d.ts)
            is ThreadOwn -> with(e.threads) { own(b) }
            is ThreadAsk -> with(e.threads) { asked(b.chat, m.id, b) }
            else -> p.chat?.let { chat ->
                if (p.group == null && contact(chat) == null && chat != m.id) return
                val story = b is StoryPost || chat == m.id && b is Delete
                if (p.group == null && !story && !b.touches) with(e.chats) { ensure(chat) }
                if (story || chat(chat) != null) content(m, chat, m.id, d.fromDevice, p, d.ts)
            }
        }
    }

    /** Told once more to a phone linked a moment ago, but taken away there since. */
    private fun Tx.goneSince(b: Past): Boolean = b.packet.let { p -> p.body.new && with(e.chats) { erasedAt(p.group ?: p.chat ?: b.from) >= b.at || erasedAt(p.id) > 0 } }

    private fun Tx.content(m: Me, chat: String, from: String, device: Int, p: Packet, ts: Long) {
        val mine = from == m.id
        // What others send keeps its files and its state here under the name they gave it. So only names as this app gives them count,
        // and none that something else here has already: a changed app could otherwise reach the stickers or another message's photos.
        if (!mine && (!OWN_FORM.matches(p.id) || p.body.new && (story(p.id) != null || later(p.id) != null))) return
        fun insert(kind: Int, body: String, extra: String = "", reply: String = "", timer: Int = 0, forwarded: Int = 0, mention: Boolean = false): Boolean {
            if (p.group == null) with(e.chats) { again(chat, timer.takeIf { kind == MessageKind.TEXT && Memory.MARK !in extra && Play.MARK !in extra && WorldCard.STAYS !in extra }) } // what is kept for a list never disappears, and says nothing about the chat
            val here = e.shows(chat)
            // Written on this person's other phone while the news that only admins write was on its way: nobody shows it, so it is not called sent here either.
            val aside = mine && p.group != null && p.body.new && chat(chat)?.let { with(e.chats) { silenced(it, from, ts) } } == true
            val x = Message(guid = p.id, chat = chat, sender = from, mine = mine, at = ts, kind = kind, body = body, extra = extra, reply = reply,
                state = if (aside) SendState.FAILED else if (mine) SendState.SENT else SendState.DELIVERED, read = mine, timer = timer, forwarded = forwarded,
                expiresAt = if (mine && !aside && timer > 0) ts + timer * 1000L else 0)
            // In a large group nobody hears from each phone that it came, only, gathered, that it was read (see [Chats.tellReads]).
            if (!mine && kind != MessageKind.NOTICE && (p.group == null || memberCount(p.group) <= Engine.SMALL_GROUP)) owed.getOrPut(from to p.group) { ArrayList() } += p.id
            if (add(x) < 0) {
                // The other phone sent it again, and now it went; or it still waited there when the chats were copied to this one.
                if (mine && !aside) message(p.id)?.takeIf { it.mine && !it.deleted && (it.state == SendState.FAILED || it.state == SendState.WAITING) }?.let { update(it.copy(state = SendState.SENT, at = ts, expiresAt = x.expiresAt)); dropKv(Engine.WHY + p.id); refresh(chat) }
                return false
            }
            if (aside) with(e) { because(p.id, Engine.WHY_ADMINS) }
            chat(chat)?.let { c -> if (c.archived && c.mutedUntil < e.now() && !mine) put(c.copy(archived = false)) }
            refresh(chat)
            if (p.group == null && kind != MessageKind.NOTICE) with(e.nears) { spoke(chat, mine) }
            if (mention) chat(chat)?.let { put(it.copy(mentions = it.mentions + 1)) }
            touchTyping(chat, from, p.at)
            after {
                if (x.expiresAt > 0) e.upkeep()
                if (!mine) e.emit(Event.Incoming(x, mention))
                if (!mine && here) e.chats.readSoon(chat)
            }
            return true
        }
        fun mineOrTheirs(target: String) = message(target)?.takeIf { it.chat == chat && it.sender == from && !it.deleted }

        when (val b = p.body.tidy()) {
            is Newer -> if (!mine && message(p.id) == null) insert(MessageKind.NEWER, "")
            is Text -> {
                // Named, named with everybody (where the sender may), or answered: all three count as being named.
                val mention = !mine && (b.mentions.any { it.who == m.id } || b.reply?.let { q -> q.who == m.id && message(q.id)?.mine == true } == true ||
                    b.mentions.any { it.who == Everyone.WHO } && chat(chat)?.let { with(e.chats) { mayNameAll(it, from) } } == true)
                val link = b.link?.safeIn(b.text)
                // The numbers of a walk belong to its one picture; without it, or with impossible ones, there are none.
                val walk = b.walk?.takeIf { b.files.singleOrNull()?.let { f -> f.kind == FileKind.IMAGE && !f.once } == true }?.safe(e.now())
                val play = if (p.group == null && chat != m.id) b.play?.safe() else null
                val world = b.world?.safe()?.takeIf { it.kind != WorldCard.THREAD || it.seed == p.id } // a countdown has the name of its message
                val extra = Extra(b.mentions, link, walk, b.memory?.safe(e.now()), play, world).let { if (it.bare) "" else json.encodeToString(Extra.serializer(), it) }
                if (insert(MessageKind.TEXT, play?.words ?: world?.takeIf { it.kind == WorldCard.THREAD }?.threadWords ?: b.text.removeSuffix(Play.OVER), extra, b.reply?.let { q -> if (q.thumb.isNotEmpty() && files(q.id).any { it.once }) q.copy(thumb = "") else q }.text(), b.timer, b.forwarded, mention)) {
                    if (p.group == null && b.memory != null) with(e.sos) { came(chat, mine, b.memory, p.id, b.text, ts) }
                    if (play != null) with(e.plays) { filed(chat, p.id, mine, play, ts) } else b.files.take(MAX_FILES).forEach { f ->
                        val id = add(f.row(p.id).let { if (Straight.marked(it.blob)) it.copy(blob = Straight.mark(from, device)) else it })
                        if (mine && f.once) with(e.media) { letGo(f.blob) } else after { e.media.offer(id) } // what one sent to be seen once is not seen on one's other phones
                    }
                }
            }
            is EditText -> mineOrTheirs(b.target)?.takeIf { it.kind == MessageKind.TEXT && it.play() == null && it.thread() == null && (it.chat == e.need().id || ts - it.at <= Chats.EDIT_TIME + 60_000) && it.edited != ts }?.let { x -> // the time of sending counts, not of arriving
                add(OldText(message = x.guid, body = x.body, at = maxOf(x.edited, x.at)))
                val old = if (x.extra.isEmpty()) Extra() else json.decodeFromString(Extra.serializer(), x.extra)
                update(x.copy(body = b.text, edited = ts, extra = old.edited(b.text, b.mentions)))
                after { e.emit(Event.Quiet(chat)) } // a notification that shows it says the new words
            }
            is Delete -> message(b.target)?.takeIf { it.chat == chat && (it.sender == from || member(chat, from)?.admin == true) }?.let {
                with(e.chats) { tombstone(it) }
                after { e.emit(Event.Quiet(chat)) }
            } ?: story(b.target)?.takeIf { it.who == from }?.let { with(e.chats) { eraseStory(it.guid) } } ?: with(e.threads) { deleted(chat, from, b.target) }
            is OnceOpened -> message(b.target)?.takeIf { it.chat == chat }?.let { x ->
                // On the sender's phone it reads "Opened"; on another phone of the one who looked, it goes there too.
                files(x.guid).filter { it.once && !it.opened }.forEach { f ->
                    if (x.mine && from != x.sender) update(f.copy(opened = true))
                    else if (!x.mine && mine) { update(f.copy(opened = true, path = null, state = FileState.GONE, thumb = null, key = "")); after { e.files.drop(f.path) } }
                }
            }
            is Pin -> message(b.target)?.takeIf { it.chat == chat && !it.deleted && (chat(chat)?.kind != ChatKind.GROUP || member(chat, from)?.admin == true) }?.let {
                update(it.copy(pinned = if (b.on) ts else 0, pinUntil = if (b.on && b.until > ts) b.until else 0))
                if (b.on && b.until > ts) after { e.chats.unpinAt(b.until) }
                if (b.on) with(e.chats) { notice(chat, Notice("pinned", listOf(from), it.guid), p.id, ts) }
            }
            is React -> message(b.target)?.takeIf { it.chat == chat && !it.deleted }?.let { x ->
                val emoji = b.emoji?.take(16)
                if (emoji.isNullOrEmpty()) { dropReaction(x.guid, from); with(e.chats) { unfelt(x, from) }; if (x.mine && !mine) after { e.emit(Event.Unreacted(x, from)) } } else {
                    if (!mine) with(e.chats) { felt(x, from, emoji) }
                    put(Reaction(x.guid, from, emoji, ts))
                    if (x.mine && !mine) after { e.emit(Event.Reacted(x, from, emoji)) }
                }
            }
            is Receipts -> { if (!mine && p.group == null) with(e.listens) { confirmed(chat, b.ids) }; b.ids.forEach { id -> message(id)?.takeIf { it.mine && it.chat == chat }?.let { receipt(it, from, b.read, ts) } } }
            // Whoever listened has read it too. Without own read receipts none of the others' are kept, as with reading.
            is Heard -> if (!mine && e.settings.value.readReceipts && (chat == from || member(chat, from) != null)) b.ids.take(50).forEach { id ->
                message(id)?.takeIf { it.mine && it.chat == chat && !it.deleted && files(id).any { f -> f.kind == FileKind.VOICE } }?.let { with(e.chats) { heardBy(id, from, ts) }; receipt(it, from, true, ts) }
            }
            is Typing -> if (e.settings.value.typing) e.touch(if (chat == from) from else "$chat/$from") { l -> // both ways: who shows none sees none
                if (b.on && p.at <= l.done) l // came after their message, on a slower way
                else l.copy(typingUntil = if (b.on) e.now() + 6_000 else 0, voice = b.voice, kind = Writes.of(b), pace = b.pace.coerceIn(0, 4), undo = b.on && b.undo, stitched = if (b.on) e.now() else l.stitched) // "online" is only what the other phone says itself: it may have that switched off
            }
            is Presence -> {
                // Somebody with two phones has gone only when both have.
                e.touch(from) { val on = if (b.online) it.phones + device else it.phones - device; it.copy(online = on.isNotEmpty(), seen = b.seen, phones = on) }
                seen(from, ts)
                if (b.online && !mine && e.watched.value) with(e.nears) { together(from) }
                if (b.online && b.seen == 0L && e.watched.value) after { e.chats.answerPresence(from) }
            }
            is ProfileCard -> if (!mine) contact(from)?.let {
                if (b.avatar == null) with(e.faces) { was(from, it.avatar, null) }
                put(it.copy(name = b.name.take(60), handle = b.handle.take(24), about = b.about.take(200), mark = b.mark?.let(Mark::checked) ?: it.mark, profileAt = ts, avatar = if (b.avatar == null) null else it.avatar))
                after { e.media.fetchAvatar(from, b.avatar) }
            }
            // In a group only an admin sets the timer; in a chat of two, either side. Two defaults for a new chat: the shorter counts on both sides.
            is Timer -> chat(chat)?.takeIf { it.kind != ChatKind.GROUP || member(chat, from)?.admin == true }?.let {
                val asked = b.seconds.coerceIn(0, 31_536_000)
                val next = if (b.default && it.timer > 0) minOf(it.timer, asked) else asked
                if (next != it.timer) {
                    put(it.copy(timer = next))
                    with(e.chats) { notice(chat, Notice("timer", listOf(from), next.toString()), p.id, ts) }
                }
            }
            is CallSignal -> after { e.emit(Event.Call(from, device, chat, b, ts)) }
            is StoryPost -> {
                if (p.group != null || message(p.id) != null || !mine && b.only != null && b.only != m.id) return // a status belongs to a person, never to a group
                val hours = b.hours.coerceIn(1, 72)
                if (e.now() < ts + hours * Engine.HOUR && add(Story(p.id, from, ts, ts + hours * Engine.HOUR, b.text.take(700), b.style, mine)) >= 0) {
                    b.only?.takeIf { !mine || contact(it) != null }?.let { onlyFor(p.id, it) }
                    b.file?.let { f -> add(f.row(p.id)).let { id -> after { e.media.offer(id) } } }
                    after { e.upkeep(); if (!mine) e.emit(Event.Story(from, ts + hours * Engine.HOUR)) }
                }
            }
            is StorySeen -> story(b.target)?.takeIf { s -> s.who == m.id && onlyFor(s.guid).let { it == null || it == from } }?.let { put(StoryViewer(it.guid, from, ts)) }
            is Place -> insert(MessageKind.PLACE, b.label.take(200), json.encodeToString(Content.serializer(), b.tidy().capped(ts)))
            is PersonCard -> insert(MessageKind.CARD, b.name.take(120), json.encodeToString(Content.serializer(), b.copy(name = b.name.take(120), phones = b.phones.take(10).map { it.take(40) }, mails = b.mails.take(10).map { it.take(120) })))
            is Meet -> if (insert(MessageKind.MEET, b.title.take(200), json.encodeToString(Content.serializer(), b.tidy()))) put(Ballot(p.id, from, "0"))
            is MeetMove -> mineOrTheirs(b.target)?.takeIf { it.kind == MessageKind.MEET }?.let { with(e.chats) { moveMeet(it, b.meet.tidy(), p.id, ts) } }
            is PlaceMove -> mineOrTheirs(b.target)?.takeIf { it.kind == MessageKind.PLACE && !it.deleted && ts >= it.edited }?.let { // an older position that arrives late is not shown over a newer one
                val old = runCatching { json.decodeFromString(Content.serializer(), it.extra) as Place }.getOrNull() ?: return@let
                // [edited] says when the position came: the others see how old it is.
                update(it.copy(extra = json.encodeToString(Content.serializer(), old.copy(lat = b.lat, lon = b.lon, accuracy = b.accuracy, until = minOf(b.until, old.until))), edited = ts))
            }
            is GameInvite -> insert(MessageKind.GAME, "", json.encodeToString(Content.serializer(), b))
            is Poll -> insert(MessageKind.POLL, b.question.take(300), json.encodeToString(Content.serializer(), b.copy(options = b.options.take(12).map { it.take(120) }, closed = false, until = b.until.coerceAtLeast(0))))
            is Vote -> message(b.target)?.takeIf { it.chat == chat && (it.kind == MessageKind.POLL || it.kind == MessageKind.MEET) && !e.chats.closed(it, ts) }?.let { x -> // chosen in time counts, also when it arrives after the end
                // Only choices the poll has, and one alone where it asks for one: another app could send anything.
                val poll = if (x.kind == MessageKind.POLL) runCatching { json.decodeFromString(Content.serializer(), x.extra) as Poll }.getOrNull() else null
                val picks = b.picks.distinct().filter { it in 0 until (poll?.options?.size ?: 12) }
                put(Ballot(x.guid, from, picks.take(if (poll?.many == false) 1 else 12).joinToString(",")))
            }
            is PollEnd -> message(b.target)?.takeIf { it.chat == chat && it.kind == MessageKind.POLL && it.sender == from && !it.deleted }?.let { with(e.chats) { endPoll(it) } }
            is ListState -> {
                val old = list(b.list)
                // The kind never changes once known; an older app sends none.
                val kind = b.kind?.takeIf { it in Shared.KINDS } ?: Shared.LIST
                if (old == null || old.chat == chat && old.at < b.at) {
                    put((old ?: ListRow(b.list, chat, "", 0)).copy(title = b.title.take(120), at = b.at, gone = b.gone, kind = if (old != null && old.kind != Shared.LIST) old.kind else kind))
                    if (old == null && !b.gone) insert(MessageKind.LIST, b.title.take(120), b.list)
                } else if (old.chat == chat && old.kind == Shared.LIST && kind != Shared.LIST) put(old.copy(kind = kind))
            }
            is NoteState -> with(e.together) { note(chat, from, b) }
            is NudgeState -> with(e.together) { if (p.group == null && !b.gone && nudge(b.id) == null) with(e.chats) { again(chat) }; nudge(chat, from, b, ts) }
            is NudgeMark -> with(e.together) { mark(chat, from, b) }
            is NudgeAgain -> with(e.together) { oncemore(chat, from, b) }
            is WakeState -> with(e.wakes) { if (p.group == null && wake(b.id) == null && !b.gone && (from == e.need().id || contact(from)?.bond == Bond.FRIEND)) with(e.chats) { again(chat) }; if (came(chat, from, b)) insert(MessageKind.WAKE, b.text.take(Wakes.TEXT), b.id) }
            is WakeMark -> with(e.wakes) { mark(chat, from, b) }
            is NearSign -> if (p.group == null) with(e.nears) { came(chat, mine, b) }
            is OldFaces -> if (p.group == null && !mine) with(e.faces) { came(from, b) }
            is ListenSign -> if (p.group == null) with(e.listens) { came(chat, mine, device, b) }
            is ChainMove -> if (p.group == null) with(e.plays) { came(chat, mine, b) }
            is ThreadState, is ThreadPart, is ThreadKey, is ThreadMark, is ThreadAnswer, is ThreadAsk -> with(e.threads) { came(chat, from, p.id, b, ts) }
            is SharedAsk -> with(e.together) { asked(chat, from) }
            is ListEntry -> if (list(b.list)?.chat == chat) {
                val old = item(b.item)
                if (old == null || old.list == b.list && old.at < b.at) put(ListItem(b.item, b.list, b.text.take(500), b.done, b.order, b.at, from, b.gone,
                    if (!b.done) 0 else b.doneAt.takeIf { it in 1..e.now() + Engine.DAY } ?: old?.takeIf { it.done }?.let { it.doneAt.takeIf { t -> t > 0 } ?: it.at } ?: b.at)) // an older app does not say when: then it is the moment the tick came
            }
            is Leave -> with(e.chats) { memberLeft(chat, from, p.id, ts, b.quiet) }
            is GroupDoor -> with(e.joins) { door(chat, from, b) }
            is Want -> with(e.finder) { wanted(from, device, chat, p.group, b) }
            is Have -> with(e.finder) { found(from, device, b) }
            is Hand -> with(e.straight) { heard(from, device, chat, p.group, b) }
            else -> Unit // belongs elsewhere, or a trick
        }
    }

    private fun touchTyping(chat: String, from: String, ts: Long) {
        val key = if (chat == from) from else "$chat/$from"
        e.touch(key) { it.copy(typingUntil = 0, done = maxOf(it.done, ts)) }
    }

    private fun Tx.receipt(x: Message, who: String, said: Boolean, ts: Long) {
        // Without own read receipts the others' do not count either: as the setting promises.
        val read = said && e.settings.value.readReceipts
        if (said && !read && receipt(x.guid, who) != null) return
        val group = who != x.chat
        if (group && member(x.chat, who) == null) return
        val old = receipt(x.guid, who)
        put(Receipt(x.guid, who, old?.delivered ?: ts, if (read) old?.read?.takeIf { it > 0 } ?: ts else old?.read ?: 0))
        val all = receipts(x.guid)
        val others = if (group) members(x.chat).count { it != x.sender } else 1
        if (all.count { it.read > 0 } >= others) advance(x.guid, SendState.READ)
        else if (all.size >= others) advance(x.guid, SendState.DELIVERED)
    }

    private fun Tx.hello(d: Delivery, b: Hello, old: Contact?) {
        val c = (old ?: Contact(d.from)).copy(name = b.me.name.take(60), handle = b.me.handle.take(24), about = b.me.about.take(200), mark = b.me.mark?.let(Mark::checked) ?: old?.mark.orEmpty(), profileAt = d.ts)
        val invited = b.secret != null && e.account.run { redeem(b.secret, d.from) }
        val yes = c.bond == Bond.FRIEND || c.bond == Bond.ASKED || invited
        if (!yes) {
            put(c.copy(bond = Bond.ASKING, hello = b.note.take(300)))
            after { e.emit(Event.Asked(c)) }
        } else {
            put(c.copy(bond = Bond.FRIEND))
            with(e.chats) {
                val fresh = c.bond != Bond.FRIEND
                val had = chat(c.id) != null
                ensure(c.id)
                if (fresh) notice(c.id, Notice("friends", listOf(c.id)), d.guid, d.ts)
                if (!b.accept) with(e) { post(Hello(e.chats.card(), accept = true), listOf(c.id)) }
                if (!had) begin(c.id) // after the answer: the other phone takes content only from a friend
                if (fresh) { syncContact(c.copy(bond = Bond.FRIEND)); after { e.emit(Event.Friends(c)) } }
            }
        }
        after { e.media.fetchAvatar(c.id, b.me.avatar) }
    }

    private fun Tx.resend(d: Delivery, b: Resend) {
        // They cannot read what this phone writes under the session it uses, so the same once more would not help: a new one. What was written
        // before the last new one, as with several messages lost in a row, needs no other.
        val who = "${d.from}/${d.fromDevice}"
        if (b.ids.take(50).any { id -> sent(id)?.let { it.at >= (renewed[who] ?: 0L) } == true }) { renewed[who] = e.now(); e.crypto.renew(d.from, d.fromDevice) }
        for (id in b.ids.take(50)) {
            val s = sent(id) ?: continue
            val copyForMe = d.from == e.need().id && s.chat != null
            if (!copyForMe && d.from !in s.targets.split(',') || id.count { it == '~' } >= 2) continue
            val packet = if (copyForMe) json.encodeToString(Packet.serializer(), json.decodeFromString(Packet.serializer(), s.packet).copy(chat = s.chat)) else s.packet
            add(Outbox(guid = s.guid, wire = "$id~", packet = packet, targets = d.from))
            after { e.wakeSender() }
        }
    }

    /** News about a group; the service got it [at] this time. See [Groups] for what happens when two admins write at once. */
    private fun Tx.groupState(m: Me, from: String, friend: Boolean, id: String, b: GroupState, at: Long) {
        if (b.people.size > Engine.MAX_GROUP || id.length !in 16..64 || contact(id) != null) return
        val old = chat(id)
        val all = with(e.chats) { known(id) }
        val told = with(e.chats) { Known(from, b.bare()) }
        val knows = b.knows.orEmpty()
        fun Known.heard() = with(Groups) { heardBy(b) }
        fun GroupState.admin(who: String) = people.any { it.id == who && it.admin }
        if (old == null || old.left) {
            if (b.until in 1..e.now()) return // a temporary group that is over does not come up again on a phone that was away
            // A newcomer only hears from a friend who is admin in it. A group this phone left counts too: news written before leaving
            // cannot bring it back, nor news of an admin who does not know yet that this person is out, only a new addition.
            if (from != m.id && !(friend && b.admin(from)) || old != null && b.rev <= old.rev) return
            val out = all.lastOrNull()?.takeIf { x -> x.by == m.id || x.state.people.none { it.id == m.id } }
            if (old != null && out != null && knows.isNotEmpty()) {
                val unaware = if (out.by == m.id) knows.max() < out.rev && knows.withIndex().all { (i, k) -> k < all.first().rev || all.any { it.rev == k && b.whose?.getOrNull(i).let { w -> w.isNullOrEmpty() || w == it.by } } } else !out.heard() && out.rev > knows.min()
                if (unaware) return
            }
            return take(m, from, id, b, old, false, b.rev, listOf(told), at)
        }
        if (all.any { it.rev == b.rev && it.by == from } || b.people.none { it.id == from }) return
        // What this phone changed and the service did not have yet when it got this news: for everybody else this news came first.
        val waiting = all.filter { it.mine && (it.sent == 0L || it.sent > at) }
        val sure = all - waiting.toSet()
        val before = if (waiting.isEmpty()) null else sure.lastOrNull()?.let { it.view ?: it.state }
        // An admin of the group may send news, also news that ends their own right.
        if (!(before?.admin(from) ?: (member(id, from)?.admin == true))) return
        // It ends this person's right to change the group: what this phone changed since then counts nowhere, so not here either.
        val void = before != null && from != m.id && (sure.lastOrNull { it.heard() }?.state ?: before).admin(m.id) && !b.admin(m.id)
        val line = if (void) sure else all
        val top = if (void) sure.last().rev else old.rev
        val missed = if (knows.isEmpty()) emptyList() else line.filter { !it.heard() && it.rev > knows.min() }
        val base = line.lastOrNull { it.heard() }
        val later = b.rev > top || b.rev == top && line.lastOrNull { it.rev == top }.let { it == null || Groups.ORDER.compare(told, it) > 0 }
        if (later && (missed.isEmpty() || base == null)) return take(m, from, id, b, old, true, b.rev, line + told, at)
        if (!later && (base == null || line.any { with(Groups) { told.heardBy(it.state) } })) return // older than what was made of it
        // Two who changed the group without knowing of each other: both changes count.
        val start = base!!.view?.takeIf { missed.none { x -> Groups.ORDER.compare(x, base) < 0 } } ?: base.state
        val now = if (void) before!! else with(e.chats) { asItIs(old) }
        val both = if (later) Groups.merge(start, b, now) else Groups.merge(start, now, b)
        val next = (line + told).sortedWith(Groups.ORDER)
        take(m, from, id, both, old, true, maxOf(b.rev, top), next.dropLast(1) + next.last().copy(view = with(e.chats) { both.bare() }), at)
        // Somebody who came in with one of the two has not heard of the other: the writer of the later one sends both together.
        val then = with(e.chats) { asItIs(chat(id)!!) }
        if (next.last().mine && then.copy(rev = 0) != now.copy(rev = 0) && then.admin(m.id)) {
            val out = (b.people + now.people).map { it.id }.distinct() - members(id).toSet()
            with(e.chats) { publish(chat(id)!!, also = out) }
        }
    }

    /** The group is from now on as [b] says; what is different from [old] is [from]'s doing. [active]: this person was in it. [at]: when the service got the news. */
    private fun Tx.take(m: Me, from: String, id: String, b: GroupState, old: Chat?, active: Boolean, rev: Long, known: List<Known>, at: Long) {
        // Nobody but the creator removes the creator or takes away their right; they can still leave.
        val creator = old?.creator?.ifEmpty { null } ?: b.creator.take(64)
        if (active && creator.isNotEmpty() && from != creator) member(id, creator)?.let { was ->
            val now = b.people.find { it.id == creator }
            if (now == null || was.admin && !now.admin) return
        }
        with(e.chats) { keep(id, known) }
        val ts = e.now()
        with(e.chats) {
            if (b.people.none { it.id == m.id }) {
                if (active) { put(old!!.copy(left = true, rev = rev)); notice(id, Notice("removedMe", listOf(from))) }
                return
            }
            val before = if (active) members(id).toSet() else emptySet()
            for (x in b.people) if (x.id != m.id) {
                val c = contact(x.id)
                if (c == null) put(Contact(x.id, x.name.take(60), x.handle.take(24)))
                if (x.key.isNotEmpty()) e.crypto.learn(x.id, x.key.unb64())
            }
            dropMembers(id)
            b.people.forEach { put(Member(id, it.id, it.admin)) }
            after { e.upkeep() } // who is new gets the countdowns of this phone
            val base = old ?: Chat(id, ChatKind.GROUP, lastAt = ts)
            // The same picture as before: what this phone shows stays, which may be a new one that is still on its way up.
            val same = kv("picture/$id")?.let { json.decodeFromString(FileRef.serializer(), it.decodeToString()).hash } == b.avatar?.hash
            if (!same) if (b.avatar == null) dropKv("picture/$id") else put(Kv("picture/$id", json.encodeToString(FileRef.serializer(), b.avatar).encodeToByteArray()))
            // A setting the sender's app does not know arrives as null and stays as it was.
            val was = old != null && Everyone.quiet(old.everyone)
            val quiet = b.quiet ?: was
            val naming = b.everyone?.let { if (it == Everyone.ADMINS) Everyone.ADMINS else Everyone.ALL } ?: old?.let { Everyone.naming(it.everyone) } ?: Everyone.ALL
            put(base.copy(title = b.title.take(80), about = b.about.take(500), timer = b.timer, until = b.until, hue = b.dye?.let { d -> d.takeIf { it in 0..7 } ?: -1 } ?: old?.hue ?: -1, rev = rev, left = false, avatar = if (same || b.avatar != null) base.avatar else null,
                creator = creator, everyone = naming or (if (quiet) Everyone.QUIET else 0)))
            if (quiet && (!was || !active)) {
                put(Kv(Chats.QUIET_AT + id, at.toString().encodeToByteArray()))
                // What this person wrote meanwhile, not knowing of it yet, nobody shows: it is not called sent.
                if (active) latest(id, 50).map { it.message }.filter { it.mine && it.kind != MessageKind.NOTICE && it.state in SendState.SENT..SendState.READ && silenced(chat(id)!!, m.id, it.at) }
                    .forEach { update(it.copy(state = SendState.FAILED)); with(e) { because(it.guid, Engine.WHY_ADMINS) } }
            }
            if (!quiet) dropKv(Chats.QUIET_AT + id)
            if (active && was != quiet) notice(id, Notice(if (quiet) "quiet" else "loud", listOf(from)))
            if (b.avatar != null && (!same || base.avatar == null)) after { e.media.fetchGroupPicture(id, b.avatar) }
            after { e.upkeep() }
            val now = b.people.map { it.id }.toSet()
            with(e.joins) { inside(id, now) }
            if (!active) { notice(id, Notice("added", listOf(from, m.id)), at = minOf(at, ts), news = from != m.id); if (from != m.id) with(e.together) { askFor(from, id) } } else { // what is shared in it comes from who added me
                (now - before).toList().ifEmpty { null }?.let { notice(id, Notice("added", listOf(from) + it)) }
                (before - now).toList().ifEmpty { null }?.let { notice(id, Notice("removed", listOf(from) + it)) }
                if (old!!.title != b.title) notice(id, Notice("title", listOf(from), b.title))
                if (old.about != b.about) notice(id, Notice("about", listOf(from)))
                if (old.timer != b.timer) notice(id, Notice("timer", listOf(from), b.timer.toString()))
            }
            parked(id).filter { it.who in now }.forEach { content(m, id, it.who, 0, json.decodeFromString(Packet.serializer(), it.packet), it.at) }
            dropParked(id)
        }
    }

    companion object {
        const val MAX_FILES = 30
        /** What [newId] makes. */
        internal val OWN_FORM = Regex("[A-Za-z0-9_-]{22}")
    }
}

/** What a text message carries besides the text. */
@kotlinx.serialization.Serializable data class Extra(val mentions: List<Mention> = emptyList(), val link: LinkCard? = null, val walk: WalkCard? = null, val memory: Memory? = null, val play: Play? = null, val world: WorldCard? = null) {
    val bare get() = mentions.isEmpty() && link == null && walk == null && memory == null && play == null && world == null
}

/** A line the app itself writes into a chat. Screens turn [what] into words. */
@kotlinx.serialization.Serializable data class Notice(val what: String, val who: List<String> = emptyList(), val value: String = "") {
    companion object {
        /** An event was called off, or is at another time or place. Both hold the event's message and, behind a space, its name. */
        const val OFF = "meetOff"; const val MOVED = "meetMoved"
        /** The value of "left" when only admins are told. */ const val QUIETLY = "quietly"
    }
}

internal fun FileRef.row(message: String) = FileRow(message = message, kind = kind, mime = mime.take(100), size = size, name = name.take(200), width = width, height = height, millis = millis,
    wave = wave.take(400), thumb = thumb.takeUnless { it.isEmpty() || once }?.let { runCatching { it.unb64() }.getOrNull() }, blob = blob, key = key, hash = hash, once = once)

internal fun FileRow.ref() = FileRef(kind, mime, size, blob, key, hash, name, width, height, millis, wave, thumb?.b64().orEmpty(), once)

// What others send is cut to sensible sizes before it is kept.
/** A live location from another app ends at the latest as long after it began as this app allows its own. */
internal fun Place.capped(at: Long) = if (until > 0) copy(until = minOf(until, at + LONGEST_LIVE)) else this
internal const val LONGEST_LIVE = 9 * 3_600_000L
/** Words no longer than this app lets anybody write them: a changed app could otherwise send so many that the chat takes minutes to draw. */
private fun Content.tidy(): Content = when (this) {
    is Text -> copy(text = text.take(Chats.MAX_TEXT), mentions = mentions.take(MAX_MENTIONS), reply = reply?.let { it.copy(text = it.text.take(140)) })
    is EditText -> copy(text = text.take(Chats.MAX_TEXT), mentions = mentions.take(MAX_MENTIONS))
    else -> this
}
private const val MAX_MENTIONS = 500
private fun Place.tidy() = copy(label = label.take(200), map = map.takeIf { it.length <= 60_000 }.orEmpty())
private fun Meet.tidy() = copy(title = title.take(200), where = where.take(200), note = note.take(2000), place = place?.tidy())

/** What makes something new in a chat, as opposed to answering what is there. */
internal val Content.new get() = this is Text || this is Place || this is PersonCard || this is Meet || this is GameInvite || this is Poll ||
    this is ListState || this is WakeState || this is Typing
/** It only changes something that is there already: where that is gone, nothing begins with it. */
internal val Content.touches get() = this is EditText || this is Delete || this is OnceOpened || this is Heard || this is Pin || this is React || this is Receipts || this is Typing ||
    this is Presence || this is PlaceMove || this is MeetMove || this is Vote || this is PollEnd || this is NudgeMark || this is NudgeAgain || this is WakeMark || this is NearSign || this is ListenSign || this is ChainMove || this is ListEntry || this is NoteState || this is SharedAsk ||
    this is ThreadState || this is ThreadPart || this is ThreadKey || this is ThreadMark || this is ThreadAnswer || this is ThreadAsk
