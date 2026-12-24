package app.relay.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** How a chat looks on the phones of one person: the same on all of them. [folder] is the name of its folder, "" for none. */
@Serializable data class ChatLook(
    val id: String, val at: Long, val pinned: Long = 0, val mutedUntil: Long = 0, val archived: Boolean = false, val locked: Boolean = false,
    val folder: String = "", val dye: Int = -1,
)

/** What this person keeps about somebody else: the name they gave, labels, a note, favourite, a hidden status. */
@Serializable data class PersonLook(
    val id: String, val at: Long, val alias: String? = null, val note: String = "", val favourite: Boolean = false, val labels: String = "", val hideStory: Boolean = false,
)

@Serializable data class FolderLook(val name: String, val position: Int)

/**
 * Between the phones of one person: stars, pinned, muted, archived and hidden chats, folders, colours, names, labels, notes and
 * favourites. A linked phone starts with a copy of all of it; after that every change is sent. The last change wins: every item
 * carries the time it changed.
 * Older apps do not know it and leave it aside.
 */
@Serializable @SerialName("syncLooks") data class SyncLooks(
    val chats: List<ChatLook> = emptyList(), val people: List<PersonLook> = emptyList(), val folders: List<FolderLook>? = null, val foldersAt: Long = 0,
    val stars: List<String> = emptyList(), val unstars: List<String> = emptyList(),
    /** Group links of this admin, "" when switched off; groups this person asked to join, with the admin asked. */
    val links: Map<String, String> = emptyMap(), val waits: Map<String, String> = emptyMap(),
    /** Invitation codes and until when they work; codes used, and by whom. */
    val codes: Map<String, Long> = emptyMap(), val usedCodes: Map<String, String> = emptyMap(),
) : Content

internal class Mirror(private val e: Engine) {
    private fun Tx.at(key: String) = kv(AT + key)?.decodeToString()?.toLongOrNull() ?: 0
    private fun Tx.mark(key: String, t: Long) = put(Kv(AT + key, t.toString().encodeToByteArray()))

    private fun Tx.look(c: Chat, at: Long) = ChatLook(c.id, at, c.pinned, c.mutedUntil, c.archived, c.locked, folders().firstOrNull { it.id == c.folder }?.name.orEmpty(), c.dye)
    private fun Tx.look(p: Contact, at: Long) = PersonLook(p.id, at, p.alias, p.note, p.favourite, p.labels, p.hideStory)
    private fun Tx.folderList() = folders().map { FolderLook(it.name, it.position) }

    private fun Tx.send(s: SyncLooks) = with(e.chats) { sync(s) }

    /** After a change on this phone. Nothing is sent when nothing that is mirrored changed. */
    fun Tx.chatChanged(before: Chat?, after: Chat) {
        if (before != null && look(before, 0) == look(after, 0)) return
        val t = e.now(); mark(after.id, t)
        send(SyncLooks(chats = listOf(look(after, t))))
    }

    fun Tx.personChanged(before: Contact, after: Contact) {
        if (look(before, 0) == look(after, 0)) return
        val t = e.now(); mark("p/" + after.id, t)
        send(SyncLooks(people = listOf(look(after, t))))
    }

    fun Tx.foldersChanged(ids: List<String>) {
        val t = e.now(); mark(FOLDERS, t)
        send(SyncLooks(chats = ids.mapNotNull { id -> chat(id)?.let { mark(id, t); look(it, t) } }, folders = folderList(), foldersAt = t))
    }

    fun Tx.starred(ids: List<String>, on: Boolean) {
        val t = e.now()
        ids.forEach { put(Kv(AT + STAR + it, "$t:$on".encodeToByteArray())) }
        send(if (on) SyncLooks(stars = ids) else SyncLooks(unstars = ids))
    }

    /** Sends again what changed from [t] on: a phone linked at [t] did not hear it. */
    fun Tx.since(t: Long) {
        val all = chats()
        val looks = all.filter { at(it.id) >= t }.map { look(it, at(it.id)) }
        val people = all.mapNotNull { contact(it.id) }.filter { at("p/" + it.id) >= t }.map { look(it, at("p/" + it.id)) }
        val folderAt = at(FOLDERS).takeIf { it >= t }
        val stars = kvStarting(AT + STAR).mapNotNull { kv ->
            val (at, on) = kv.v.decodeToString().split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
            if ((at.toLongOrNull() ?: 0) >= t) kv.k.removePrefix(AT + STAR) to (on == "true") else null
        }
        if (looks.isNotEmpty() || people.isNotEmpty() || folderAt != null || stars.isNotEmpty())
            send(SyncLooks(looks, people, if (folderAt != null) folderList() else null, folderAt ?: 0, stars.filter { it.second }.map { it.first }, stars.filter { !it.second }.map { it.first }))
    }

    /** What another phone of this person changed. A change that is older than the one here stays aside. */
    fun Tx.take(s: SyncLooks) {
        if (s.folders != null && s.foldersAt >= at(FOLDERS)) {
            val have = folders()
            for (f in s.folders) { val old = have.firstOrNull { it.name == f.name }; put(Folder(old?.id ?: 0L, f.name, f.position)) }
            have.filter { h -> s.folders.none { it.name == h.name } }.forEach { emptyFolder(it.id); dropFolder(it.id) }
            mark(FOLDERS, s.foldersAt)
        }
        for (l in s.chats) {
            if (l.at < at(l.id)) continue
            val c = chat(l.id) ?: continue
            val folder = if (l.folder.isEmpty()) 0L else folders().firstOrNull { it.name == l.folder }?.id ?: put(Folder(0L, l.folder, folders().size))
            put(c.copy(pinned = l.pinned, mutedUntil = l.mutedUntil, archived = l.archived, locked = l.locked, folder = folder, dye = l.dye))
            mark(l.id, l.at)
        }
        for (l in s.people) {
            if (l.at < at("p/" + l.id)) continue
            val p = contact(l.id) ?: continue
            put(p.copy(alias = l.alias, note = l.note, favourite = l.favourite, labels = l.labels, hideStory = l.hideStory))
            mark("p/" + l.id, l.at)
        }
        s.stars.forEach { g -> message(g)?.let { if (!it.starred) update(it.copy(starred = true)) } }
        s.unstars.forEach { g -> message(g)?.let { if (it.starred) update(it.copy(starred = false)) } }
        with(e.joins) { mirror(s.links, s.waits) }
        with(e.account) { takeCodes(s.codes, s.usedCodes) }
    }

    private companion object {
        const val AT = "look/"
        const val FOLDERS = "folders"
        const val STAR = "s/"
    }
}
