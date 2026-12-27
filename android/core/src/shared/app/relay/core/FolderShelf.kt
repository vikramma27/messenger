package app.relay.core

import java.io.File
import java.io.IOException

/** A folder instead of a person's cloud. It can be full, away, or take the permission back, as the real one does. */
class FolderShelf(val dir: File, override val place: String = "") : Shelf {
    init { dir.mkdirs() }
    /** What the next calls run into. */
    @Volatile var trouble: (() -> IOException)? = null
    /** After so many more files nothing goes up any more: the connection breaks in the middle. */
    @Volatile var breaksAfter = -1
    @Volatile var breaks: () -> IOException = { java.net.SocketException("broken off") }
    /** So many bytes find room, or -1. */
    @Volatile var limit = -1L
    /** Files that went up, by name; how often something was fetched. */
    val taken = java.util.concurrent.CopyOnWriteArrayList<String>()
    val given = java.util.concurrent.atomic.AtomicInteger()
    private var n = System.nanoTime()
    /** Whether this place says what the bytes there are, as Google does. */
    @Volatile var prints = true
    /** The list says what was read once, whatever became of it since, as a place does that keeps no fingerprints. */
    @Volatile var remembers = false
    private val read = HashMap<String, String>()
    /** Runs before the place answers for one file: what happens there at that very moment. */
    @Volatile var asked: (String) -> Unit = {}
    /** What some phone relies on. */
    val pinned = java.util.concurrent.CopyOnWriteArraySet<String>()
    @Volatile var room: Shelf.Room? = null
    private fun item(f: File) = Shelf.Item(f.name, f.name.substringAfter('_'), f.length(), if (prints) Attic.print(f) else "")

    private fun meet() { trouble?.let { throw it() } }
    // <number>_<name>: the same name may be there twice, as at Google
    override suspend fun list(): List<Shelf.Item> { meet(); return synchronized(this) { dir.listFiles().orEmpty().sortedByDescending { it.name.substringBefore('_').toLong() }.map(::item).map { i -> if (remembers) i.copy(print = read.getOrPut(i.id) { i.print }) else i } } }
    override suspend fun put(name: String, file: File, going: (Long) -> Unit): Shelf.Item {
        meet()
        if (breaksAfter == 0) throw breaks()
        if (limit >= 0 && dir.listFiles().orEmpty().sumOf { it.length() } + file.length() > limit) throw ShelfTrouble(ShelfTrouble.Why.FULL)
        if (breaksAfter > 0) breaksAfter--
        val to = synchronized(this) { File(dir, "${++n}_$name") }
        file.copyTo(to); going(to.length()); taken += name
        return item(to)
    }
    override suspend fun get(item: Shelf.Item, to: File, coming: (Long) -> Unit) {
        meet()
        val from = File(dir, item.id)
        if (!from.exists()) throw ShelfTrouble(ShelfTrouble.Why.GONE)
        val all = from.readBytes(); to.appendBytes(all.copyOfRange(to.length().toInt().coerceAtMost(all.size), all.size)); coming(to.length()); given.incrementAndGet()
    }
    override suspend fun drop(id: String) { meet(); File(dir, id).delete() }
    override suspend fun pin(id: String): Shelf.Item? { meet(); asked(id.substringAfter('_')); val f = File(dir, id); if (!f.exists()) return null; pinned += id; return item(f) }
    override suspend fun room(): Shelf.Room? { meet(); return room }

    fun names(start: String) = dir.listFiles().orEmpty().map { it.name.substringAfter('_') }.filter { it.startsWith(start) }
    fun files(start: String) = dir.listFiles().orEmpty().filter { it.name.substringAfter('_').startsWith(start) }.sortedByDescending { it.name.substringBefore('_').toLong() }
}
