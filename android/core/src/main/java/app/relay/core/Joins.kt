package app.relay.core

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.security.MessageDigest

/** A person who opened a group's link asks the admins to be let in. [secret] is the link's, so that an old link no longer works. */
@Serializable @SerialName("joinAsk") data class JoinAsk(val me: ProfileCard, val group: String, val secret: String, val note: String = "") : Content

/** Somebody waiting to be let into a group, as an admin sees it. */
@Serializable data class Asking(val who: String, val name: String, val handle: String, val note: String, val at: Long)

/**
 * Between the admins of a group, inside the group: the link's secret ("" when switched off, null when unchanged), who asks to be
 * let in, and who was answered. So every admin can answer, also when the one who shared the link is away, has left or was removed.
 * Older apps leave it aside.
 */
@Serializable @SerialName("door") data class GroupDoor(val secret: String? = null, val asks: List<Asking> = emptyList(), val gone: List<String> = emptyList()) : Content

/**
 * Joining a group with a link. An admin makes a link; whoever opens it asks the admins named in it; any admin lets them in or not,
 * and the others hear of it. The admin can make a new link, and the old one stops working, or switch it off.
 */
class Joins internal constructor(private val e: Engine) {

    /** The group's link, or null when it is switched off. */
    fun link(group: String): Flow<Invite?> = e.dao.kvFlow(LINK + group).map { v -> v?.let { s -> e.tx { e.me.value?.let { m -> invite(m, group, s.decodeToString()) } } } }

    /** Who is waiting to be let in, oldest first. */
    fun asking(group: String): Flow<List<Asking>> = e.dao.kvStartingFlow(ASK + group + "/").map { all ->
        all.mapNotNull { runCatching { json.decodeFromString(Asking.serializer(), it.v.decodeToString()) }.getOrNull() }.sortedBy { it.at }
    }

    /** Makes the link, or with [renew] a new one in place of the old, which then stops working. */
    suspend fun make(group: String, renew: Boolean = false): Invite = e.tx {
        val m = e.need()
        check(member(group, m.id)?.admin == true) { "admin_only" }
        val old = kv(LINK + group)?.decodeToString()
        val secret = old?.takeIf { !renew } ?: randomBytes(16).b64().also { put(Kv(LINK + group, it.encodeToByteArray())) }
        with(e.chats) { sync(SyncLooks(links = mapOf(group to secret))) }
        if (secret != old) tell(group, GroupDoor(secret))
        invite(m, group, secret)
    }

    /** Switches the link off: nobody can ask with it any more. Who already asked can still be let in. */
    suspend fun stop(group: String) = e.tx {
        dropKv(LINK + group)
        with(e.chats) { sync(SyncLooks(links = mapOf(group to ""))) }
        if (member(group, e.need().id)?.admin == true) tell(group, GroupDoor(""))
    }

    /** The link names the other admins as well: whoever opens it reaches the one who is there. */
    private fun Tx.invite(m: Me, group: String, secret: String) =
        Invite(m.server, null, m.id, m.name, Crypto.fingerprint(e.crypto.identityKey), secret, group, chat(group)?.title.orEmpty(), admins(group).filter { it != m.id }.take(MAX_NAMED))

    private fun Tx.admins(group: String) = members(group).filter { member(group, it)?.admin == true }.sorted()

    /** To the other admins of [group], and to this person's other phones. */
    private fun Tx.tell(group: String, d: GroupDoor, to: List<String> = admins(group)) {
        val m = e.need()
        if (chat(group)?.left != false) return
        with(e) { post(d, to.filter { it != m.id }.ifEmpty { listOf(m.id) }, group = group, chat = group) }
    }

    /** Everything an admin knows about the door, for somebody who is or becomes an admin. */
    private fun Tx.whole(group: String) = GroupDoor(kv(LINK + group)?.decodeToString().orEmpty(),
        kvStarting(ASK + group + "/").mapNotNull { runCatching { json.decodeFromString(Asking.serializer(), it.v.decodeToString()) }.getOrNull() })

    /** Opened a group's link: asks the admins named in it. */
    suspend fun ask(i: Invite, note: String = "") {
        val group = requireNotNull(i.group) { "not_a_group" }
        val admin = requireNotNull(i.user) { "not_a_group" }
        val secret = requireNotNull(i.secret) { "not_a_group" }
        require(admin != e.need().id) { "yourself" }
        suspend fun reach(who: String) = e.tx { e.crypto.identityOf(who) != null && devices(who).let { d -> d.isNotEmpty() && d.all { e.crypto.ready(who, it.device) } } } || e.meet(who, emptyList())
        if (!reach(admin)) throw Refused(404, "not_found")
        // The other admins are asked as well; one that cannot be found is left out.
        val others = i.admins.filter { it != admin && it != e.need().id }.filter { runCatching { reach(it) }.getOrDefault(false) }
        e.tx {
            check(i.key == null || i.key == Crypto.fingerprint(e.crypto.identityOf(admin)!!)) { "wrong_key" }
            if (chat(group)?.left == false) return@tx // already in it
            if (contact(admin) == null) put(Contact(admin, i.who.take(60), ""))
            val asked = (listOf(admin) + others).joinToString(",")
            put(Kv(WAIT + group, asked.encodeToByteArray()))
            with(e.chats) { sync(SyncLooks(waits = mapOf(group to asked))) }
            with(e) { post(JoinAsk(e.chats.card(), group, secret, note.take(300)), listOf(admin) + others) }
        }
    }

    /** Lets a person in who asked. Another admin who answers at the same moment changes nothing: in is in. */
    suspend fun approve(group: String, who: String): LetIn = approve(group, listOf(who))

    /** [inside]: who is in now. The apps of [old] are too old for a group of more than fifty people; of them, [told] were told why and where the newest one is. */
    class LetIn(val inside: List<String>, val old: List<String> = emptyList(), val told: List<String> = emptyList())

    /**
     * Lets all of [who] in with one piece of news: it names everybody in the group, and must not go out once for each of them. Whose app is too old for it
     * stays outside, still asking. When it is somebody in the group already whose app is too old, nobody comes in, see [OldApps].
     */
    suspend fun approve(group: String, who: List<String>): LetIn {
        // Who asked has written to this phone: that session stays, or the next message from them could not be read.
        val strangers = e.tx { who.filter { w -> e.crypto.identityOf(w) == null || devices(w).let { d -> d.isEmpty() || d.any { !e.crypto.ready(w, it.device) } } } }
        val gone = LinkedHashSet<String>(); val bad = LinkedHashSet<String>()
        for (w in strangers) try { if (!e.meet(w, emptyList())) gone += w } catch (x: Engine.BadKeys) { if (who.size == 1) throw x; bad += w } // with bad keys they go on asking
        if (gone.isNotEmpty()) e.tx { gone.forEach { dropKv(ASK + group + "/" + it) }; tell(group, GroupDoor(gone = gone.toList())) }
        if (gone.size == who.size) throw Refused(404, "not_found")
        val title = e.tx { chat(group)?.title.orEmpty() }
        val old = LinkedHashSet<String>()
        var new = emptyList<String>()
        while (true) {
            new = who - gone - bad - old
            if (new.isEmpty()) break
            try {
                e.chats.together(group, title, { members(group) + new }) { letIn(group, new) }
                break
            } catch (x: OldApps) {
                val outside = e.tx { val now = members(group).toSet(); x.who.filter { it in new && it !in now } }
                if (outside.size < x.who.size) throw OldApps(x.who - outside.toSet(), group, title)
                old += outside
            }
        }
        return if (old.isEmpty()) LetIn(new) else LetIn(new, old.toList(), e.tx { with(e.chats) { tellOld(group, title, old.toList()) } })
    }

    private fun Tx.letIn(group: String, who: List<String>) {
        val c = chat(group)
        check(c != null && !c.left) { "left" }
        check(member(group, e.need().id)?.admin == true) { "admin_only" }
        val asks = who.associateWith { w -> kv(ASK + group + "/" + w)?.let { json.decodeFromString(Asking.serializer(), it.decodeToString()) } }
        who.forEach { dropKv(ASK + group + "/" + it) }
        val now = members(group).toSet()
        val new = who.distinct().filter { it !in now }.ifEmpty { return }
        for (w in new) {
            if (contact(w) == null) put(Contact(w, asks[w]?.name.orEmpty(), asks[w]?.handle.orEmpty()))
            put(Member(group, w, false))
        }
        with(e.chats) {
            notice(group, Notice("added", listOf(e.need().id) + new))
            publish(c)
        }
        tell(group, GroupDoor(gone = new))
    }

    /** Does not let a person in. They are not told; the other admins no longer see the request. */
    suspend fun decline(group: String, who: String) = e.tx {
        dropKv(ASK + group + "/" + who)
        tell(group, GroupDoor(gone = listOf(who)))
    }

    /** An admin's phone: somebody opened the link and asks. Nothing happens when the link was renewed or switched off since. */
    internal fun Tx.asked(from: String, ts: Long, b: JoinAsk) {
        val secret = kv(LINK + b.group) ?: return
        if (!MessageDigest.isEqual(secret, b.secret.encodeToByteArray())) return
        val c = chat(b.group) ?: return
        if (c.left || member(b.group, e.need().id)?.admin != true || member(b.group, from) != null) return
        val a = Asking(from, b.me.name.take(60), b.me.handle.take(24), b.note.take(300), ts)
        if (keep(b.group, a)) tell(b.group, GroupDoor(asks = listOf(a))) // admins the link did not name hear it too
        if (contact(from) == null) put(Contact(from, b.me.name.take(60), b.me.handle.take(24)))
    }

    /** True when it is new here. */
    private fun Tx.keep(group: String, a: Asking): Boolean {
        val key = ASK + group + "/" + a.who
        val fresh = kv(key) == null
        if (fresh && kvStarting(ASK + group + "/").size >= MAX_WAITING) return false
        put(Kv(key, json.encodeToString(Asking.serializer(), a).encodeToByteArray()))
        if (fresh) with(e.chats) { notice(group, Notice("joinAsk", listOf(a.who)), at = minOf(a.at, e.now()), news = true) }
        return fresh
    }

    /** From an admin of the group, or from this person's other phone. */
    internal fun Tx.door(group: String, from: String, d: GroupDoor) {
        val c = chat(group) ?: return
        if (c.kind != ChatKind.GROUP || c.left || from != e.need().id && member(group, from)?.admin != true) return
        d.secret?.let { s -> if (s.isEmpty()) dropKv(LINK + group) else put(Kv(LINK + group, s.encodeToByteArray())) }
        d.asks.take(MAX_WAITING).filter { member(group, it.who) == null && it.who != e.need().id }.forEach { a ->
            if (contact(a.who) == null) put(Contact(a.who, a.name.take(60), a.handle.take(24)))
            keep(group, a.copy(name = a.name.take(60), handle = a.handle.take(24), note = a.note.take(300)))
        }
        d.gone.forEach { dropKv(ASK + group + "/" + it) }
    }

    /** An admin hands what they know to who becomes an admin. */
    internal fun Tx.handTo(group: String, who: List<String>) { if (who.isNotEmpty() && (kv(LINK + group) != null || kvStarting(ASK + group + "/").isNotEmpty())) tell(group, whole(group), who) }

    /** Who was let in, by whichever admin, is no longer asking. */
    internal fun Tx.inside(group: String, people: Collection<String>) = people.forEach { dropKv(ASK + group + "/" + it) }

    /**
     * The asking phone accepts the group it asked for from an admin it asked, though they are not connected; or from any admin of
     * that group who lets it in, for the admins it asked may have left meanwhile.
     */
    internal fun Tx.waiting(group: String, from: String, b: GroupState? = null): Boolean {
        val asked = kv(WAIT + group)?.decodeToString()?.split(',')?.filter { it.isNotEmpty() } ?: return false
        return from in asked || b != null && b.people.any { it.id == from && it.admin } && b.people.any { it.id == e.need().id }
    }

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
        /** Admins named in a link besides the one who shares it: enough, and the link stays short. */
        const val MAX_NAMED = 8
    }
}
