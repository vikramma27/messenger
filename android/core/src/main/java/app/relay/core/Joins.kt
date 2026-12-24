package app.relay.core

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.security.MessageDigest

/** A person who opened a group's link asks the admin who shared it to be let in. [secret] is the link's, so that an old link no longer works. */
@Serializable @SerialName("joinAsk") data class JoinAsk(val me: ProfileCard, val group: String, val secret: String, val note: String = "") : Content

/** Somebody waiting to be let into a group, as an admin sees it. */
@Serializable data class Asking(val who: String, val name: String, val handle: String, val note: String, val at: Long)

/**
 * Joining a group with a link. An admin makes a link; whoever opens it asks to join; an admin lets them in or not. The admin can
 * make a new link, and the old one stops working, or switch it off. The link and the requests stay on the admin's own phones.
 */
class Joins internal constructor(private val e: Engine) {

    /** The group's link from this admin, or null when it is switched off. */
    fun link(group: String): Flow<Invite?> = e.dao.kvFlow(LINK + group).map { v -> v?.let { s -> e.tx { e.me.value?.let { m -> invite(m, group, s.decodeToString()) } } } }

    /** Who is waiting to be let in, oldest first. */
    fun asking(group: String): Flow<List<Asking>> = e.dao.kvStartingFlow(ASK + group + "/").map { all ->
        all.mapNotNull { runCatching { json.decodeFromString(Asking.serializer(), it.v.decodeToString()) }.getOrNull() }.sortedBy { it.at }
    }

    /** Makes the link, or with [renew] a new one in place of the old, which then stops working. */
    suspend fun make(group: String, renew: Boolean = false): Invite = e.tx {
        val m = e.need()
        check(member(group, m.id)?.admin == true) { "admin_only" }
        val secret = kv(LINK + group)?.takeIf { !renew }?.decodeToString() ?: randomBytes(16).b64().also { put(Kv(LINK + group, it.encodeToByteArray())) }
        with(e.chats) { sync(SyncLooks(links = mapOf(group to secret))) }
        invite(m, group, secret)
    }

    /** Switches the link off: nobody can ask with it any more. Who already asked can still be let in. */
    suspend fun stop(group: String) = e.tx {
        dropKv(LINK + group)
        with(e.chats) { sync(SyncLooks(links = mapOf(group to ""))) }
    }

    private fun Tx.invite(m: Me, group: String, secret: String) =
        Invite(m.server, null, m.id, m.name, Crypto.fingerprint(e.crypto.identityKey), secret, group, chat(group)?.title.orEmpty())

    /** Opened a group's link: asks the admin who shared it. */
    suspend fun ask(i: Invite, note: String = "") {
        val group = requireNotNull(i.group) { "not_a_group" }
        val admin = requireNotNull(i.user) { "not_a_group" }
        val secret = requireNotNull(i.secret) { "not_a_group" }
        require(admin != e.need().id) { "yourself" }
        val known = e.tx { e.crypto.identityOf(admin) != null && devices(admin).let { d -> d.isNotEmpty() && d.all { session(admin, it.device) != null } } }
        if (!known && !e.meet(admin, emptyList())) throw Refused(404, "not_found")
        e.tx {
            check(i.key == null || i.key == Crypto.fingerprint(e.crypto.identityOf(admin)!!)) { "wrong_key" }
            if (chat(group)?.left == false) return@tx // already in it
            if (contact(admin) == null) put(Contact(admin, i.who.take(60), ""))
            put(Kv(WAIT + group, admin.encodeToByteArray()))
            with(e.chats) { sync(SyncLooks(waits = mapOf(group to admin))) }
            with(e) { post(JoinAsk(e.chats.card(), group, secret, note.take(300)), listOf(admin)) }
        }
    }

    /** Lets a person in who asked. */
    suspend fun approve(group: String, who: String) {
        // Who asked has written to this phone: that session stays, or the next message from them could not be read.
        val known = e.tx { e.crypto.identityOf(who) != null && devices(who).let { d -> d.isNotEmpty() && d.all { session(who, it.device) != null } } }
        if (!known && !e.meet(who, emptyList())) { e.tx { dropKv(ASK + group + "/" + who) }; throw Refused(404, "not_found") }
        e.tx {
            val c = chat(group)
            check(c != null && !c.left) { "left" }
            val a = kv(ASK + group + "/" + who)?.let { json.decodeFromString(Asking.serializer(), it.decodeToString()) }
            dropKv(ASK + group + "/" + who)
            if (member(group, who) != null) return@tx
            require(members(group).size < Engine.MAX_GROUP) { "too_many" }
            if (contact(who) == null) put(Contact(who, a?.name.orEmpty(), a?.handle.orEmpty()))
            put(Member(group, who, false))
            with(e.chats) {
                notice(group, Notice("added", listOf(e.need().id, who)))
                publish(c)
            }
        }
    }

    /** Does not let a person in. They are not told. */
    suspend fun decline(group: String, who: String) = e.tx { dropKv(ASK + group + "/" + who) }

    /** An admin's phone: somebody opened the link and asks. Nothing happens when the link was renewed or switched off since. */
    internal fun Tx.asked(from: String, ts: Long, b: JoinAsk) {
        val secret = kv(LINK + b.group) ?: return
        if (!MessageDigest.isEqual(secret, b.secret.encodeToByteArray())) return
        val c = chat(b.group) ?: return
        if (c.left || member(b.group, e.need().id)?.admin != true || member(b.group, from) != null) return
        val key = ASK + b.group + "/" + from
        val fresh = kv(key) == null
        if (fresh && kvStarting(ASK + b.group + "/").size >= MAX_WAITING) return
        put(Kv(key, json.encodeToString(Asking.serializer(), Asking(from, b.me.name.take(60), b.me.handle.take(24), b.note.take(300), ts)).encodeToByteArray()))
        if (contact(from) == null) put(Contact(from, b.me.name.take(60), b.me.handle.take(24)))
        if (fresh) with(e.chats) { notice(b.group, Notice("joinAsk", listOf(from))) }
    }

    /** The asking phone accepts the group from the admin it asked, though they are not connected. */
    internal fun Tx.waiting(group: String, from: String) = kv(WAIT + group)?.decodeToString() == from

    /** Once in the group, nothing is waited for any more. */
    internal fun Tx.joined(group: String) { if (chat(group)?.left == false) dropKv(WAIT + group) }

    /** From another phone of this person. */
    internal fun Tx.mirror(links: Map<String, String>, waits: Map<String, String>) {
        links.forEach { (g, s) -> if (s.isEmpty()) dropKv(LINK + g) else put(Kv(LINK + g, s.encodeToByteArray())) }
        waits.forEach { (g, who) -> if (chat(g)?.left != false) put(Kv(WAIT + g, who.encodeToByteArray())) }
    }

    internal companion object {
        const val LINK = "glink/"
        const val ASK = "gask/"
        const val WAIT = "gwait/"
        const val MAX_WAITING = 100
    }
}
