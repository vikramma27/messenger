package app.relay.core

import java.io.File
import java.io.IOException

/** A folder instead of a person's cloud. It can be full, away, or take the permission back, as the real one does. */
class FolderShelf(val dir: File) : Shelf {
    init { dir.mkdirs() }
    /** What the next calls run into. */
    @Volatile var trouble: (() -> IOException)? = null
    /** After so many more files nothing goes up any more: the connection breaks in the middle. */
    @Volatile var breaksAfter = -1
    /** Files that went up, by name; how often something was fetched. */
    val taken = java.util.concurrent.CopyOnWriteArrayList<String>()
    val given = java.util.concurrent.atomic.AtomicInteger()
    private var n = System.nanoTime()

    private fun meet() { trouble?.let { throw it() } }
    // <number>_<name>: the same name may be there twice, as at Google
    override suspend fun list(): List<Shelf.Item> { meet(); return synchronized(this) { dir.listFiles().orEmpty().sortedByDescending { it.name.substringBefore('_').toLong() }.map { Shelf.Item(it.name, it.name.substringAfter('_'), it.length()) } } }
    override suspend fun put(name: String, file: File, going: (Long) -> Unit): Shelf.Item {
        meet()
        if (breaksAfter == 0) throw java.net.SocketException("broken off")
        if (breaksAfter > 0) breaksAfter--
        val to = synchronized(this) { File(dir, "${++n}_$name") }
        file.copyTo(to); going(to.length()); taken += name
        return Shelf.Item(to.name, name, to.length())
    }
    override suspend fun get(item: Shelf.Item, to: File, coming: (Long) -> Unit) {
        meet()
        val from = File(dir, item.id)
        if (!from.exists()) throw ShelfTrouble(ShelfTrouble.Why.GONE)
        val all = from.readBytes(); to.appendBytes(all.copyOfRange(to.length().toInt().coerceAtMost(all.size), all.size)); coming(to.length()); given.incrementAndGet()
    }
    override suspend fun drop(id: String) { meet(); File(dir, id).delete() }

    fun names(start: String) = dir.listFiles().orEmpty().map { it.name.substringAfter('_') }.filter { it.startsWith(start) }
    fun files(start: String) = dir.listFiles().orEmpty().filter { it.name.substringAfter('_').startsWith(start) }.sortedByDescending { it.name.substringBefore('_').toLong() }
}
