package app.relay.core

import java.io.IOException

/**
 * Room on this phone. Videos and files leave it once they lie whole in the person's own cloud ([Attic]), and a tap brings them back.
 *
 * Nothing goes because it should be there. Right before each single file goes, the cloud is asked for that file: it has to be there at
 * this moment, not in the bin, with the size of the file here and with the fingerprint of the bytes the message describes. The place works
 * the fingerprint out itself, so it is of what really arrived. The keys of the files stand in the chats: so there has to be a whole copy
 * of the chats, too, that knows the message, locked with the present recovery key. Whatever cannot be answered means: it stays.
 *
 * Recordings of calls are no files of a chat, and are never touched here.
 */
class Space internal constructor(private val e: Engine) {
    /** What went. [kept]: what stays, because its copy was not found whole. */
    data class Freed(val files: Int, val bytes: Long, val kept: List<Long> = emptyList())

    /** What could go now, the largest first, by the list of what lies there. Hidden chats are left out. Throws [Attic.NoCopy]. */
    suspend fun ready(s: Shelf, photos: Boolean): List<SpaceFile> = e.attic.relying(s) { sure -> e.tx { leaving(kinds(photos), Long.MAX_VALUE, false).filter { !awaited(it) } }.filter { sure.looks(it.file, it.number) != null } }

    /** Takes these files off this phone, each after its own check. Throws [Attic.NoCopy], or what went wrong on the way to the cloud: what has gone by then may go. */
    suspend fun clear(s: Shelf, ids: List<Long>): Freed = e.attic.relying(s) { sure ->
        var n = 0; var bytes = 0L; val kept = ArrayList<Long>()
        for (id in ids) {
            val x = e.tx { leavingOne(id) }
            val gone = if (x == null) 0 else let(x, sure, starred = true)
            if (gone > 0) { n++; bytes += gone } else kept += id
        }
        Freed(n, bytes, kept)
    }

    /** What the person chose once: videos and files leave after so many days. A file that was brought back stays as long again. */
    suspend fun byItself(s: Shelf, more: () -> Boolean = { true }): Freed {
        val set = e.settings.value
        if (set.clearAfter <= 0 || !set.attic) return Freed(0, 0)
        val long = set.clearAfter * Engine.DAY
        val since = System.currentTimeMillis() - long
        val old = e.tx { leaving(kinds(set.clearPhotos), e.now() - long, true).filter { !awaited(it) } }.filter { x -> e.files.file(x.file.path!!).lastModified().let { it in 1 until since } }
        if (old.isEmpty()) return Freed(0, 0)
        return e.attic.relying(s) { sure ->
            var n = 0; var bytes = 0L
            for (x in old) {
                if (!more() || e.settings.value.clearAfter <= 0) break
                val gone = let(x, sure, starred = false)
                if (gone > 0) { n++; bytes += gone }
            }
            Freed(n, bytes)
        }
    }

    /** A file that goes straight from phone to phone stays until everybody in the chat has it: they can get it only here. */
    private fun Tx.awaited(x: SpaceFile): Boolean {
        val m = message(x.file.message) ?: return false
        if (!m.mine || !e.straight.far(x.file.size)) return false
        val people = when (chat(x.chat)?.kind) { ChatKind.DIRECT -> listOf(x.chat); ChatKind.GROUP -> members(x.chat) - e.need().id; else -> emptyList() }
        return people.any { kv(Straight.GOT + m.guid + "/" + x.file.hash + "/" + it) == null }
    }

    /** Returns the bytes that became free; 0: it stays. The row is written first: an app that ends in between leaves a file too many, never one too few. */
    private suspend fun let(x: SpaceFile, sure: Attic.Sure, starred: Boolean): Long {
        val file = e.files.file(x.file.path!!)
        val size = file.length()
        if (e.tx { awaited(x) } || !sure.certain(x.file, x.number)) return 0
        return e.tx {
            val now = leavingOne(x.file.id)?.takeIf { it.file.path == x.file.path && it.file.hash == x.file.hash && (starred || message(it.file.message)?.starred == false) } ?: return@tx 0L
            update(now.file.copy(path = null, state = FileState.REMOTE))
            put(Kv(CLEARED + now.file.hash, ByteArray(0)))
            after { e.files.drop(now.file.path) }
            size
        }
    }

    /** Of what the person chose to take off: those that lie whole in the cloud. Without a cloud, or without a way to it, nothing goes here. */
    internal suspend fun known(all: List<FileRow>): Long {
        if (!e.settings.value.attic || all.isEmpty()) return 0
        return try { e.attic.shelf()?.let { clear(it, all.map(FileRow::id)).bytes } ?: 0 } catch (_: IOException) { 0 }
    }

    /**
     * Brings back what lies only in the cloud, before the person takes it away there. [free]: bytes that are free on this phone. Returns
     * how many could not be had. Throws when there is not enough room. [first], [second]: from which of the two places.
     */
    suspend fun bringBack(free: Long, first: Boolean = true, second: Boolean = true, going: (left: Int) -> Unit = {}): Int {
        val all = e.attic.onlyThere(first, second)
        if (all.sumOf { it.size } > free - SPARE) throw IOException("no_space")
        var left = all.size; var not = 0
        for (f in all) { going(left--); if (e.media.fetch(f.id) != FileState.READY) not++ }
        return not
    }

    /** Bytes that come into the chats each day, by the last three months; null while it is too early to say. */
    suspend fun pace(): Long? = e.tx {
        val since = maxOf(first() ?: return@tx null, e.now() - MONTHS * Engine.DAY)
        val days = (e.now() - since) / Engine.DAY
        if (days < EARLY) null else grown(since - 1, e.settings.value.atticKeep == Keep.ALL) / days
    }

    private fun kinds(photos: Boolean) = listOf(FileKind.VIDEO, FileKind.AUDIO, FileKind.FILE) + if (photos) listOf(FileKind.IMAGE) else emptyList()

    companion object {
        /** Under this name and the hash of a file: it was taken off this phone to make room, and does not come back by itself. */
        internal const val CLEARED = "cleared/"
        private const val SPARE = 200L shl 20
        private const val EARLY = 7L
        private const val MONTHS = 90L
        /** The cloud is nearly full: time to tell the person. */
        fun nearly(used: Long, all: Long?) = all != null && all > 0 && used >= all / 10 * 8
    }
}
