package app.relay.core

import kotlinx.coroutines.launch

/**
 * Old files live on the phones of a chat, not on the service. A phone that misses one asks the
 * others: "who has it?" ([Want]), "I do" ([Have]), "then send it" ([Want] with a phone), "here it
 * is" ([Have] with its place on the service). Whoever is online first helps; the others wait on the
 * service like any message. What is sent again is the same encrypted file as before, and only
 * somebody who once got the message knows its id, the file's fingerprint and its key.
 */
internal class Finder(private val e: Engine) {
    private val served = HashMap<String, MutableList<Pair<Long, Long>>>() // account -> time and size of what was sent again

    // ---- the phone that misses a file

    /** Asks for a file that the service has no longer. Returns its new state. */
    fun Tx.ask(id: Long): Int {
        val f = file(id) ?: return FileState.GONE
        val m = message(f.message)?.takeIf { !it.deleted }
        val chat = m?.let { chat(it.chat) }
        val t = e.now()
        val old = question(id)
        if (old != null && (f.state == FileState.ASKED || f.state == FileState.GONE) && (t - old.at < AGAIN || old.source.isNotEmpty() && t - old.since < PATIENCE)) return f.state
        val people = if (f.once || chat == null || chat.left) emptyList() else when (chat.kind) {
            ChatKind.DIRECT -> listOf(chat.id).filter { contact(it)?.bond == Bond.FRIEND }
            // Of a large group only a few are asked, or a hundred would answer: who sent it, then whoever was heard of last.
            ChatKind.GROUP -> members(chat.id).filter { it != e.need().id }.let { all ->
                if (all.size < Engine.SMALL_GROUP) all else (listOf(m.sender) + all.sortedByDescending { contact(it)?.seenAt ?: 0 }).filter { it in all }.distinct().take(MANY)
            }
            else -> emptyList()
        }
        val own = !f.once && chat != null && devices(e.need().id).any { it.device != e.need().device }
        val asked = people + if (own) listOf(e.need().id) else emptyList()
        put(Ask(id, t, asked.joinToString(",")))
        if (asked.isEmpty()) return FileState.GONE.also { fileState(id, it) }
        fileState(id, FileState.ASKED)
        val q = Want(m!!.guid, f.hash)
        if (people.isNotEmpty()) with(e) { post(q, people, group = chat!!.id.takeIf { chat.kind == ChatKind.GROUP }) }
        if (own) with(e) { post(q, listOf(e.need().id)) }
        return FileState.ASKED
    }

    /** Whose phones may have [f]: the sender's and this person's own other ones; with [wide] those of everybody in the chat. */
    fun Tx.near(f: FileRow, wide: Boolean): List<String> {
        val m = message(f.message)?.takeIf { !it.deleted } ?: return emptyList()
        val chat = chat(m.chat) ?: return emptyList()
        val me = e.need()
        val people = when (chat.kind) {
            ChatKind.DIRECT -> listOf(chat.id).filter { contact(it)?.bond == Bond.FRIEND }
            ChatKind.GROUP -> if (chat.left) emptyList() else members(chat.id).filter { it != me.id }.let { all -> if (wide || m.sender !in all) all else listOf(m.sender) }
            else -> emptyList()
        }
        return if (devices(me.id).any { it.device != me.device }) people + me.id else people
    }

    fun Tx.found(from: String, device: Int, b: Have) {
        if (b.device != e.need().device) return
        val f = files(b.target).firstOrNull { it.hash == b.hash }
        val a = f?.let { question(it.id) }
        if (f == null || a == null || f.state != FileState.ASKED || from !in a.asked.split(',')) {
            if (b.blob.isNotEmpty()) with(e.media) { letGo(b.blob) } // it came by another way meanwhile
            return
        }
        if (b.blob.isNotEmpty()) {
            dropAsk(f.id)
            update(f.copy(blob = b.blob, state = FileState.REMOTE))
            after { e.scope.launch { e.media.fetch(f.id) } }
            return
        }
        val who = "$from.$device"
        val x = if (b.has) a.copy(yes = a.yes.with(who), no = a.no.without(who))
            else a.copy(yes = a.yes.without(who), no = a.no.with(who), source = if (a.source == who) "" else a.source)
        put(x); goOn(x)
    }

    /** Whoever has it is told to send it, unless somebody does already. */
    private fun Tx.goOn(a: Ask) {
        if (a.source.isNotEmpty()) return
        val next = a.yes.phones().firstOrNull()
        if (next != null) choose(a, next) else if (nobody(a)) fileState(a.file, FileState.GONE)
    }

    /** The question [b] could not go to [who]: their accounts are no longer there. That is their no, or the file would be looked for without end. */
    fun Tx.gone(b: Want, who: List<String>) {
        for (f in files(b.target)) {
            val a = question(f.id)?.takeIf { f.hash == b.hash && f.state == FileState.ASKED } ?: continue
            fun theirs(phone: String) = phone.substringBeforeLast('.') in who
            val x = a.copy(yes = a.yes.phones().filterNot(::theirs).joinToString(" "), no = who.filter { it in a.asked.split(',') }.fold(a.no) { no, w -> no.with("$w.$NO_PHONE") }, source = if (theirs(a.source)) "" else a.source)
            if (x != a) { put(x); goOn(x) }
        }
    }

    /** Every phone that was asked, as far as they are known, has answered no. */
    private fun Tx.nobody(a: Ask): Boolean {
        val me = e.need()
        val no = a.no.phones()
        return a.asked.split(',').all { who -> "$who.$NO_PHONE" in no || devices(who).filter { who != me.id || it.device != me.device }.let { d -> d.isNotEmpty() && d.all { "$who.${it.device}" in no } } }
    }

    private fun Tx.choose(a: Ask, who: String) {
        val f = file(a.file) ?: return
        val m = message(f.message) ?: return
        put(a.copy(source = who, since = e.now()))
        val account = who.substringBeforeLast('.')
        val group = m.chat.takeIf { account != e.need().id && chat(it)?.kind == ChatKind.GROUP }
        with(e) { post(Want(m.guid, f.hash, who.substringAfterLast('.').toInt()), listOf(account), group = group) }
    }

    /** Now and then: a phone that promised a file went quiet, or nobody has answered for weeks. */
    fun Tx.tick(t: Long) {
        for (a in slowAsks(t - PATIENCE)) { val all = a.yes.phones(); if (all.isNotEmpty()) choose(a, all[(all.indexOf(a.source) + 1) % all.size]) }
        for (a in oldAsks(t - 20 * Engine.DAY)) { dropAsk(a.file); ask(a.file) } // the service keeps an unread question for 30 days
        dropIdleAsks()
    }

    // ---- the phone that has it

    /** What this phone could send again. Never something that was to be seen once. */
    fun Tx.held(target: String, hash: String): FileRow? =
        message(target)?.takeIf { !it.deleted }?.let { files(target) }?.firstOrNull { it.hash == hash && !it.once && it.state == FileState.READY && it.path != null && e.files.file(it.path).exists() }

    /** [chat] is null when another phone of this account asks. */
    fun Tx.wanted(from: String, device: Int, chat: String?, group: String?, b: Want) {
        val me = e.need()
        if (device == 0 || b.device != 0 && b.device != me.device) return
        val f = held(b.target, b.hash)?.takeIf { (chat == null || message(b.target)?.chat == chat) && !e.straight.far(it.size) } // that does not fit through the service
        val answer = Have(b.target, b.hash, device, f != null)
        if (b.device == 0 || f == null) return with(e) { post(answer, listOf(from), group = group) }
        val same = againRows().any { it.targets == from && (json.decodeFromString(Packet.serializer(), it.packet).body as? Have)?.copy(blob = "") == answer }
        if (same || chat != null && !fair(from, f.size)) return
        with(e) { post(answer, listOf(from), group = group, ready = false, again = true) }
        after { e.media.resume() }
    }

    /** Asked again right before a file goes up: that can be hours after the question. */
    fun Tx.may(who: String, group: String?): Boolean = who == e.need().id || contact(who)?.bond.let { bond ->
        if (group == null) bond == Bond.FRIEND else bond != Bond.BLOCKED && chat(group)?.left == false && who in members(group)
    }

    /** Nobody can keep this phone busy or use up its share of the service for the day. */
    private fun fair(who: String, size: Long): Boolean {
        val t = e.now()
        val list = served.getOrPut(who) { ArrayList() }.apply { removeAll { t - it.first > Engine.DAY } }
        if (list.size >= 200 || list.sumOf { it.second } + size > 1024L shl 20) return false
        return list.add(t to size)
    }

    private fun String.phones() = split(' ').filter { it.isNotEmpty() }
    private fun String.with(x: String) = (phones() - x + x).joinToString(" ")
    private fun String.without(x: String) = (phones() - x).joinToString(" ")

    private companion object {
        const val AGAIN = 10 * 60_000L
        const val MANY = 10
        const val PATIENCE = Engine.HOUR
        /** Stands for a phone in the answers of somebody whose account is gone; the phones themselves count from one. */
        const val NO_PHONE = 0
    }
}
