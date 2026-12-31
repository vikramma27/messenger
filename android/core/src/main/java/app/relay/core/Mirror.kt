package app.relay.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** How a chat looks on the phones of one person: the same on all of them. [folder] is the name of its folder, "" for none. */
@Serializable data class ChatLook(
    val id: String, val at: Long, val pinned: Long = 0, val mutedUntil: Long = 0, val archived: Boolean = false, val locked: Boolean = false,
    val folder: String = "", val dye: Int = -1,
    /** All its folders by name; null from an older app, which knows only [folder]. */ val folders: List<String>? = null,
    /** When each of these was changed last, by the first letter of its name (p, m, a, l, f, d). Empty from an older app: all of them at [at]. */
    val times: Map<String, Long> = emptyMap(),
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
    val stars: List<String> = emptyList(), val unstars: List<String> = emptyList(), /** When a star was set or taken away. */ val starsAt: Map<String, Long> = emptyMap(),
    /** Group links of this admin, "" when switched off; groups this person asked to join, with the admin asked. */
    val links: Map<String, String> = emptyMap(), val waits: Map<String, String> = emptyMap(),
    /** Invitation codes and until when they work; codes used, and by whom. */
    val codes: Map<String, Long> = emptyMap(), val usedCodes: Map<String, String> = emptyMap(), /** The phone number a code was sent to. */ val codeNumbers: Map<String, String> = emptyMap(),
    /** How far the phone that says it is with getting the photos and files of its chats. */
    val copied: Copied? = null,
    /** A phone that was just linked: the pairing box through which it came. */
    val link: String? = null,
) : Content

/** [done] of [all] are there, as of [at]; all of them: it needs nothing more. */
@Serializable data class Copied(val done: Int, val all: Int, val at: Long)

internal class Mirror(private val e: Engine) {
    private fun Tx.at(key: String) = kv(AT + key)?.decodeToString()?.toLongOrNull() ?: 0
    private fun Tx.mark(key: String, t: Long) = put(Kv(AT + key, t.toString().encodeToByteArray()))

    private fun Tx.look(c: Chat, at: Long): ChatLook {
        val all = folders(); val into = foldersOf(c.id).toSet()
        return ChatLook(c.id, at, c.pinned, c.mutedUntil, c.archived, c.locked, all.firstOrNull { it.id == c.folder }?.name.orEmpty(), c.dye, all.filter { it.id in into }.map { it.name },
            PARTS.associateWith { at(c.id + "/" + it) }.filterValues { it > 0 })
    }
    /** What differs between two looks of a chat. */
    private fun changed(a: Chat, b: Chat) = listOfNotNull("p".takeIf { a.pinned != b.pinned }, "m".takeIf { a.mutedUntil != b.mutedUntil }, "a".takeIf { a.archived != b.archived },
        "l".takeIf { a.locked != b.locked }, "f".takeIf { a.folder != b.folder }, "d".takeIf { a.dye != b.dye })
    private fun Tx.look(p: Contact, at: Long) = PersonLook(p.id, at, p.alias, p.note, p.favourite, p.labels, p.hideStory)
    private fun Tx.folderList() = folders().map { FolderLook(it.name, it.position) }

    private fun Tx.send(s: SyncLooks) = with(e.chats) { sync(s) }

    /** After a change on this phone. Nothing is sent when nothing that is mirrored changed. */
    fun Tx.chatChanged(before: Chat?, after: Chat) {
        val parts = if (before == null) PARTS else changed(before, after)
        if (parts.isEmpty()) return
        val t = e.now(); mark(after.id, t); parts.forEach { mark(after.id + "/" + it, t) }
        send(SyncLooks(chats = listOf(look(after, t))))
    }

    fun Tx.personChanged(before: Contact, after: Contact) {
        if (look(before, 0) == look(after, 0)) return
        val t = e.now(); mark("p/" + after.id, t)
        send(SyncLooks(people = listOf(look(after, t))))
    }

    fun Tx.foldersChanged(ids: List<String>) {
        val t = e.now(); mark(FOLDERS, t)
        send(SyncLooks(chats = ids.mapNotNull { id -> chat(id)?.let { mark(id, t); mark("$id/f", t); look(it, t) } }, folders = folderList(), foldersAt = t))
    }

    fun Tx.starred(ids: List<String>, on: Boolean) {
        val t = e.now()
        ids.forEach { put(Kv(AT + STAR + it, "$t:$on".encodeToByteArray())) }
        val at = ids.associateWith { t }
        send(if (on) SyncLooks(stars = ids, starsAt = at) else SyncLooks(unstars = ids, starsAt = at))
    }

    /** Sends again what changed from [t] on: a phone linked at [t] did not hear it. */
    fun Tx.since(t: Long) {
        val all = chats()
        val looks = all.filter { at(it.id) >= t }.map { look(it, at(it.id)) }
        val people = all.mapNotNull { contact(it.id) }.filter { at("p/" + it.id) >= t }.map { look(it, at("p/" + it.id)) }
        val folderAt = at(FOLDERS).takeIf { it >= t }
        val stars = kvStarting(AT + STAR).mapNotNull { kv ->
            val (at, on) = kv.v.decodeToString().split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
            if ((at.toLongOrNull() ?: 0) >= t) Triple(kv.k.removePrefix(AT + STAR), on == "true", at.toLong()) else null
        }
        if (looks.isNotEmpty() || people.isNotEmpty() || folderAt != null || stars.isNotEmpty())
            send(SyncLooks(looks, people, if (folderAt != null) folderList() else null, folderAt ?: 0, stars.filter { it.second }.map { it.first }, stars.filter { !it.second }.map { it.first }, stars.associate { it.first to it.third }))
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
            val c = chat(l.id) ?: continue
            // Each thing by its own time: a chat that is muted there does not come out of hiding here.
            fun time(part: String) = if (l.times.isEmpty()) l.at else l.times[part] ?: 0
            val new = PARTS.filter { time(it) > 0 && time(it) >= at(l.id + "/" + it) && (l.times.isNotEmpty() || l.at >= at(l.id)) }.toSet()
            if (new.isEmpty()) continue
            var folder = c.folder
            val now = foldersOf(c.id).let { ids -> folders().filter { it.id in ids }.map { it.name } }
            // An older app knows only one folder of a chat: as long as that one is right, the others here are left alone.
            val same = l.folders == null && if (l.folder.isEmpty()) now.isEmpty() else l.folder in now
            if ("f" in new && !same) {
                val into = (l.folders ?: listOf(l.folder).filter { it.isNotEmpty() }).map { n -> folders().firstOrNull { it.name == n }?.id ?: put(Folder(0L, n, folders().size)) }
                dropFoldersOf(c.id); into.forEach { put(InFolder(c.id, it)) }
                folder = into.minOrNull() ?: 0L
            }
            put(c.copy(pinned = if ("p" in new) l.pinned else c.pinned, mutedUntil = if ("m" in new) l.mutedUntil else c.mutedUntil, archived = if ("a" in new) l.archived else c.archived,
                locked = if ("l" in new) l.locked else c.locked, folder = folder, dye = if ("d" in new) l.dye else c.dye))
            new.forEach { mark(l.id + "/" + it, time(it)) }
            mark(l.id, maxOf(l.at, at(l.id)))
        }
        for (l in s.people) {
            if (l.at < at("p/" + l.id)) continue
            val p = contact(l.id) ?: continue
            put(p.copy(alias = l.alias, note = l.note, favourite = l.favourite, labels = l.labels, hideStory = l.hideStory))
            mark("p/" + l.id, l.at)
        }
        for ((g, on) in s.stars.map { it to true } + s.unstars.map { it to false }) {
            val t = s.starsAt[g] ?: 0
            val here = kv(AT + STAR + g)?.decodeToString()?.substringBefore(':')?.toLongOrNull() ?: 0
            if (t in 1 until here) continue // changed here after it
            message(g)?.let { if (it.starred != on) update(it.copy(starred = on)) }
            if (t > 0) put(Kv(AT + STAR + g, "$t:$on".encodeToByteArray()))
        }
        with(e.joins) { mirror(s.links, s.waits) }
        with(e.account) { takeCodes(s.codes, s.usedCodes, s.codeNumbers) }
    }

    private companion object {
        const val AT = "look/"
        const val FOLDERS = "folders"
        const val STAR = "s/"
        val PARTS = listOf("p", "m", "a", "l", "f", "d")
    }
}
