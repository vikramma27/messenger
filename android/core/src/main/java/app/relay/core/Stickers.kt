package app.relay.core

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * What a sticker says of itself. It travels as the name of its file: an older app sends and shows such a file as before, and a newer one can say
 * "Sticker: button that laughs" and find the pack it is from. It looks like the name of a file, because an older app saves the sticker under it:
 * "sticker button that laughs~haha-button.webp". It comes from other phones, so nothing in it is believed: it is cut, cleaned and only looked up.
 */
object StickerName {
    private const val HEAD = "sticker "
    private const val END = ".webp"
    /** The word in front of the number of one of our own, and of one of the free sets. */
    private val ID = Regex("[a-z0-9][a-z0-9-]{0,39}")
    const val MOST = 60

    /** [id]: which one of the library, or "" for one that lies in no library. */
    class Told(val id: String, val means: String)

    fun of(id: String, means: String) = if (id.isEmpty() && clean(means).isEmpty()) "" else "$HEAD${clean(means).map { if (it in "<>:\"/\\|?*") ' ' else it }.joinToString("")}~$id$END"

    fun read(name: String): Told? {
        if (!name.startsWith(HEAD) || !name.endsWith(END) || name.length !in HEAD.length + END.length..400) return null
        val rest = name.substring(HEAD.length, name.length - END.length); val cut = rest.lastIndexOf('~')
        if (cut < 0) return null
        val id = rest.substring(cut + 1)
        return Told(if (ID.matches(id)) id else "", clean(rest.substring(0, cut)))
    }

    /** One line without signs that steer (line ends, turned writing), and not longer than a label may be. */
    fun clean(t: String): String {
        val b = StringBuilder()
        for (c in t) { if (c.isISOControl() || Character.getType(c) == Character.FORMAT.toInt() && c != '\u200D' && c != '\u200C' || c == '\u2028' || c == '\u2029' || c == '~' || c == ' ') { if (b.isNotEmpty() && b.last() != ' ') b.append(' ') } else b.append(c) }
        val s = b.toString().trim(); if (s.length <= MOST) return s
        return s.take(if (s[MOST - 1].isHighSurrogate()) MOST - 1 else MOST).trimEnd()
    }
}

/**
 * The outside of a WebP file: read without decoding a single dot, cleaned of what tells where it is from, and put together from pictures that Android made.
 * Files come from anywhere, so every length is checked before it is believed.
 */
object Webp {
    /** Longer sides, more pictures and heavier files than these are no stickers. */
    const val SIDE = 1024
    const val FRAMES = 400
    const val BYTES = 2 shl 20

    class Look(val width: Int, val height: Int, val frames: Int, val millis: Long, val exif: ByteArray?) { val moves get() = frames > 1 }
    class Part(val kind: String, val from: Int, val size: Int)

    class Broken(message: String) : IOException(message)
    private fun bad(what: String): Nothing = throw Broken(what)

    fun isOne(b: ByteArray) = b.size >= 16 && word(b, 0) == "RIFF" && word(b, 8) == "WEBP"

    private fun word(b: ByteArray, i: Int) = String(b, i, 4, Charsets.ISO_8859_1)
    private fun u8(b: ByteArray, i: Int) = b[i].toInt() and 255
    private fun u16(b: ByteArray, i: Int) = u8(b, i) or (u8(b, i + 1) shl 8)
    private fun u24(b: ByteArray, i: Int) = u16(b, i) or (u8(b, i + 2) shl 16)
    private fun u32(b: ByteArray, i: Int) = u24(b, i).toLong() or (u8(b, i + 3).toLong() shl 24)

    /** The parts between [from] and [end], each inside of it. */
    private fun parts(b: ByteArray, from: Int, end: Int): List<Part> {
        val all = ArrayList<Part>(); var i = from
        while (i < end) {
            if (end - i < 8) { if ((i until end).all { b[it] == 0.toByte() }) break else bad("cut") }
            val n = u32(b, i + 4); if (n > end - i - 8) bad("cut")
            all += Part(word(b, i), i + 8, n.toInt()); if (all.size > 8 * FRAMES) bad("parts")
            i += 8 + n.toInt() + (n.toInt() and 1)
        }
        return all
    }

    private fun whole(b: ByteArray): List<Part> {
        if (!isOne(b)) bad("no webp")
        val n = u32(b, 4); if (n < 12 || n + 8 > b.size) bad("cut")
        return parts(b, 12, (n + 8).toInt())
    }

    /** How large the picture in this part says it is. */
    private fun size(b: ByteArray, p: Part): Pair<Int, Int> = when (p.kind) {
        "VP8 " -> { if (p.size < 10 || u24(b, p.from + 3) != 0x2A019D) bad("head"); (u16(b, p.from + 6) and 0x3FFF) to (u16(b, p.from + 8) and 0x3FFF) }
        "VP8L" -> { if (p.size < 5 || u8(b, p.from) != 0x2F) bad("head"); val v = u32(b, p.from + 1); ((v and 0x3FFF) + 1).toInt() to ((v shr 14 and 0x3FFF) + 1).toInt() }
        else -> bad("kind")
    }

    fun look(b: ByteArray): Look {
        if (b.size > BYTES) bad("heavy")
        val all = whole(b); val first = all.firstOrNull() ?: bad("empty")
        if (first.kind != "VP8X") { val (w, h) = size(b, first); return Look(w, h, 1, 0, null).also(::fits) }
        if (first.size < 10) bad("head")
        val w = u24(b, first.from + 4) + 1; val h = u24(b, first.from + 7) + 1
        val exif = all.firstOrNull { it.kind == "EXIF" }?.let { b.copyOfRange(it.from, it.from + it.size) }
        val frames = all.filter { it.kind == "ANMF" }
        if (frames.isEmpty()) {
            val (pw, ph) = size(b, all.firstOrNull { it.kind == "VP8 " || it.kind == "VP8L" } ?: bad("empty"))
            if (pw != w || ph != h) bad("sizes")
            return Look(w, h, 1, 0, exif).also(::fits)
        }
        var millis = 0L
        for (f in frames) {
            if (f.size < 24) bad("cut")
            val x = u24(b, f.from) * 2; val y = u24(b, f.from + 3) * 2; val fw = u24(b, f.from + 6) + 1; val fh = u24(b, f.from + 9) + 1
            if (x + fw > w || y + fh > h) bad("outside")
            val (pw, ph) = size(b, parts(b, f.from + 16, f.from + f.size).firstOrNull { it.kind == "VP8 " || it.kind == "VP8L" } ?: bad("empty"))
            if (pw != fw || ph != fh) bad("sizes")
            millis += u24(b, f.from + 12)
        }
        return Look(w, h, frames.size, millis, exif).also(::fits)
    }

    private fun fits(l: Look) { if (l.width !in 1..SIDE || l.height !in 1..SIDE) bad("large"); if (l.frames > FRAMES) bad("long") }

    /** The same picture without anything beside it: where it was made, by whom, with which program. */
    fun bare(b: ByteArray): ByteArray {
        val all = whole(b); if (all.first().kind != "VP8X") return riff { o -> all.first().let { part(o, it.kind, b, it.from, it.size) } }
        return riff { o -> all.forEach { p -> when (p.kind) {
            "VP8X" -> part(o, p.kind, b.copyOfRange(p.from, p.from + p.size).also { it[0] = (u8(it, 0) and 0x12).toByte() }) // only "see-through" and "moves" stay
            "ANIM", "ANMF", "ALPH", "VP8 ", "VP8L" -> part(o, p.kind, b, p.from, p.size)
        } } }
    }

    /** One picture of a moving sticker: a WebP as Android writes it, where it lies (both even) and how long it is seen. */
    class Frame(val webp: ByteArray, val x: Int, val y: Int, val millis: Int)

    /** Puts pictures together to one that moves, [times] over (0: without an end). Each lies over the one before and takes its place. */
    fun moving(width: Int, height: Int, frames: List<Frame>, times: Int): ByteArray {
        require(frames.isNotEmpty() && width in 1..SIDE && height in 1..SIDE)
        return riff { o ->
            part(o, "VP8X", ByteArray(10).also { it[0] = 0x12; put24(it, 4, width - 1); put24(it, 7, height - 1) })
            part(o, "ANIM", byteArrayOf(0, 0, 0, 0, times.toByte(), (times shr 8).toByte()))
            for (f in frames) {
                require(f.x % 2 == 0 && f.y % 2 == 0)
                val all = whole(f.webp); val picture = all.first { it.kind == "VP8 " || it.kind == "VP8L" }; val (w, h) = size(f.webp, picture)
                require(f.x + w <= width && f.y + h <= height)
                val one = ByteArrayOutputStream()
                one.write(ByteArray(16).also { put24(it, 0, f.x / 2); put24(it, 3, f.y / 2); put24(it, 6, w - 1); put24(it, 9, h - 1); put24(it, 12, f.millis); it[15] = 2 })
                if (picture.kind == "VP8 ") all.firstOrNull { it.kind == "ALPH" }?.let { part(one, it.kind, f.webp, it.from, it.size) }
                part(one, picture.kind, f.webp, picture.from, picture.size)
                part(o, "ANMF", one.toByteArray())
            }
        }
    }

    private fun put24(b: ByteArray, i: Int, v: Int) { b[i] = v.toByte(); b[i + 1] = (v shr 8).toByte(); b[i + 2] = (v shr 16).toByte() }
    private fun put32(o: ByteArrayOutputStream, v: Int) { for (s in 0..24 step 8) o.write(v shr s) }
    private fun part(o: ByteArrayOutputStream, kind: String, b: ByteArray, from: Int = 0, size: Int = b.size) { o.write(kind.toByteArray(Charsets.ISO_8859_1)); put32(o, size); o.write(b, from, size); if (size and 1 == 1) o.write(0) }
    private fun riff(write: (ByteArrayOutputStream) -> Unit): ByteArray {
        val inside = ByteArrayOutputStream().also(write)
        return ByteArrayOutputStream(inside.size() + 12).also { o -> o.write("RIFF".toByteArray()); put32(o, inside.size() + 4); o.write("WEBP".toByteArray()); inside.writeTo(o) }.toByteArray()
    }
}

/** A sticker somebody brings in, checked from outside only: [bytes] are a WebP that is [Webp.look]ed at, or a still picture that the app reads and makes small. */
class Bringing(val bytes: ByteArray, val look: Webp.Look?, val emoji: List<String>)

/** What a file or a folder of stickers held. [broken], [heavy], [strange]: how many were left out because they could not be read, are too large, or are of a kind this app does not show. */
class BroughtPack(val title: String, val author: String, val stickers: List<Bringing>, val broken: Int, val heavy: Int, val strange: Int, /** More than fit. */ val more: Int)

/**
 * Reads a pack of stickers: a zip with title.txt, author.txt, a small picture and the stickers. Nothing is unpacked onto the phone, no name in it is
 * used as a place, and it ends as soon as more comes out of it than a pack can hold, whatever the zip says about itself.
 */
object StickerFile {
    const val MOST = 120
    private const val ENTRIES = 600
    private const val ALL = 60L shl 20

    class Unreadable(val why: String) : IOException(why)

    fun isZip(head: ByteArray) = head.size >= 4 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte() && head[2] == 3.toByte() && head[3] == 4.toByte()

    fun read(from: InputStream): BroughtPack {
        val sort = Sorter(); var title = ""; var author = ""; var n = 0; var room = ALL
        try {
            ZipInputStream(from.buffered(), Charsets.UTF_8).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    if (++n > ENTRIES) throw Unreadable("large")
                    if (e.isDirectory) continue
                    val name = e.name.substringAfterLast('/').substringAfterLast('\\').lowercase()
                    val words = name.endsWith(".txt"); val most = if (words) 1024 else Webp.BYTES
                    val b = take(z, most + 1); room -= b.size
                    if (b.size > most) room -= rest(z, room)
                    if (room < 0) throw Unreadable("large")
                    when {
                        name.startsWith(".") || name.isEmpty() -> Unit
                        words -> { val t = StickerName.clean(b.decodeToString()); if (name == "title.txt") title = t else if (name == "author.txt") author = t }
                        else -> sort.add(name, b)
                    }
                }
            }
        } catch (x: ZipException) { throw Unreadable("broken") } catch (x: java.io.EOFException) { if (sort.good.isEmpty()) throw Unreadable("broken"); sort.broken++ } catch (x: IllegalArgumentException) { throw Unreadable("broken") } // names that are no words
        if (n == 0) throw Unreadable("broken")
        return sort.pack(title, author)
    }

    private fun take(z: InputStream, most: Int): ByteArray {
        val o = ByteArrayOutputStream(); val b = ByteArray(16 shl 10)
        while (o.size() < most) { val k = z.read(b, 0, minOf(b.size, most - o.size())); if (k < 0) break; o.write(b, 0, k) }
        return o.toByteArray()
    }
    /** How much is left of an entry that is too large: counted, not kept, and never more than there is room for. */
    private fun rest(z: InputStream, most: Long): Long { val b = ByteArray(16 shl 10); var n = 0L; while (n <= most) { val k = z.read(b); if (k < 0) break; n += k }; return n }

    /** Sorts what is found in a file or a folder: stickers, and what is left out and why. */
    class Sorter {
        internal val good = ArrayList<Bringing>(); private val stills = ArrayList<Bringing>(); private val seen = HashSet<String>()
        internal var broken = 0; private var heavy = 0; private var strange = 0; private var more = 0; private var title = ""

        /** [name] only says of what kind it wants to be; what it is, is read from its bytes. */
        fun add(name: String, b: ByteArray) {
            when {
                b.size > Webp.BYTES -> heavy++
                Webp.isOne(b) -> {
                    val l = try { Webp.look(b) } catch (x: Webp.Broken) { if (x.message == "large" || x.message == "long") heavy++ else broken++; return }
                    val told = l.exif?.let(::told); if (title.isEmpty()) told?.first?.let { title = it }
                    keep(good, Bringing(Webp.bare(b), l, told?.second.orEmpty()))
                }
                isPicture(b) -> keep(stills, Bringing(b, null, emptyList()))
                name.endsWith(".webp") || name.endsWith(".png") || name.endsWith(".jpg") || name.endsWith(".jpeg") -> broken++
                name.endsWith(".was") || name.endsWith(".tgs") || name.endsWith(".webm") || name.endsWith(".json.gz") || name.endsWith(".lottie") -> strange++
            }
        }
        private fun keep(to: MutableList<Bringing>, x: Bringing) { if (!seen.add(sum(x.bytes))) return; if (to.size >= MOST) more++ else to += x }

        /** The png beside webp stickers is the small picture of the pack, not one of them. */
        fun pack(title: String, author: String) = BroughtPack(title.ifEmpty { this.title }, author, good.ifEmpty { stills }, broken, heavy, strange, more)
    }

    private fun isPicture(b: ByteArray) = b.size > 16 && (b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() && b[2] == 'N'.code.toByte() && b[3] == 'G'.code.toByte() || b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() && b[2] == 0xFF.toByte())

    /** Some apps write the name of the pack and fitting emoji into a sticker. */
    internal fun told(exif: ByteArray): Pair<String, List<String>>? = runCatching {
        if (exif.size > 16_384) return null
        val t = exif.decodeToString(); val a = t.indexOf('{'); val z = t.lastIndexOf('}'); if (a < 0 || z < a) return null
        val o = json.parseToJsonElement(t.substring(a, z + 1)) as? JsonObject ?: return null
        val emoji = (o["emojis"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }.filter { it.length in 1..16 && it.none { c -> c.isLetterOrDigit() || c.isWhitespace() || c.isISOControl() } }.take(5)
        StickerName.clean((o["sticker-pack-name"] as? JsonPrimitive)?.content.orEmpty()) to emoji
    }.getOrNull()

    fun sum(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).copyOf(16).b64()
}

/** The words to find a sticker by. Small and on the phone: the searched words go nowhere. */
object StickerWords {
    /** Lower case, without marks above Latin letters, and with the many ways to write one Tamil or Hindi word in Latin letters brought closer together. */
    fun plain(t: String): String {
        val s = java.text.Normalizer.normalize(t.trim().lowercase(), java.text.Normalizer.Form.NFKD)
        val b = StringBuilder()
        for (c in s) { if (c in '\u0300'..'\u036F' || c == '\uFE0F' || c == '\u200D' || c == '\u200C') continue; b.append(if (c == '\'' || c == '’') continue else if (c == '-' || c == '_') ' ' else c) }
        return b.toString()
    }

    /** As it sounds: doubled letters once, h after a consonant away, "ee" as "i", "oo" as "u", z as l (pazham, palam). Only for Latin letters. */
    fun sound(t: String): String {
        val p = plain(t); if (p.none { it in 'a'..'z' }) return p
        val s = p.replace("ee", "i").replace("oo", "u").replace("zh", "l").replace('z', 'l').replace('v', 'w').replace("th", "t").replace("dh", "d").replace("ch", "s").replace("sh", "s").replace("kh", "k").replace("gh", "g").replace("bh", "b").replace("ph", "p")
        val b = StringBuilder(); for (c in s) if (b.isEmpty() || b.last() != c || c == ' ') b.append(c)
        return b.toString()
    }

    private fun cut(t: String) = plain(t).split(' ', '!', '?', ',', '.', '&').filter { it.isNotEmpty() } // "…" is three points by now

    /** What somebody looks for, taken apart once and then held against every sticker. */
    class Asked(text: String) { internal val all = cut(text).map { q -> val s = sound(q); Triple(q, s, StickerTongues.of(q, s)) } }

    /** What is said of a sticker, taken apart once: there are more than a thousand of them, and a person types quickly. */
    class Known(words: Collection<String>, faces: Collection<String>) {
        private val own = words.flatMap(::cut).distinct(); private val whole = own.toHashSet(); private val ears = own.map(::sound); private val heard = ears.toHashSet(); private val signs = faces.map(::plain).filter { it.isNotEmpty() }

        /**
         * How well it fits [asked], 0: not at all. All asked words must be found; a whole word counts more than its beginning, an emoji counts as a word, and
         * so does a word that means the same in Tamil or Hindi.
         */
        fun fits(asked: Asked): Int {
            var sum = 0
            for ((q, s, same) in asked.all) sum += when {
                signs.any { it == q || q.contains(it) } -> 6
                q in whole -> 5
                s in heard || same.any { it in whole } -> 4
                own.any { it.startsWith(q) } -> 3
                s.length >= 3 && ears.any { it.startsWith(s) } -> 2
                q.length >= 4 && own.any { it.contains(q) } -> 1
                else -> return 0
            }
            return sum
        }
    }
    fun fits(asked: String, words: Collection<String>, faces: Collection<String>): Int = Known(words, faces).fits(Asked(asked))

    /** Whether what stands in the field is one short word that a sticker could say instead: "ok", "lol", "saaptiya?". */
    fun hint(text: String): String? = text.trim().trimEnd('!', '.', '?', '…').takeIf { t -> t.length in 2..14 && t.none { it.isWhitespace() || it.isDigit() || it == '/' || it == '@' || it == ':' } }
}

/** Which stickers a person used, likes and brought in. The files themselves lie in the shelf ([SHELF]), as every kept sticker does. */
class Stickers internal constructor(private val e: Engine) {
    /** One brought in: [hash] is the name of its file in the shelf, [sum] tells the same picture again, [emoji] helps to find it. */
    @Serializable data class Item(val hash: String, val sum: String = "", val emoji: List<String> = emptyList())
    @Serializable data class Pack(val id: String, val title: String, val author: String = "", val at: Long = 0, val items: List<Item> = emptyList())
    /** How a sticker is called in [used] and [liked]: "own:ok-button", "free:joy" or "file:" and the hash. */
    object Key { fun own(id: String) = "own:$id"; fun free(id: String) = "free:$id"; fun file(hash: String) = "file:$hash" }

    /** A sticker ready for the shelf: its bytes as they shall be sent. */
    class Ready(val bytes: ByteArray, val mime: String, val width: Int, val height: Int, val emoji: List<String>)
    /** [kept]: new in the shelf. [twice]: were there already. [left]: found no room. */
    class Kept(val kept: Int, val twice: Int, val left: Int)

    val used: Flow<List<String>> = e.dao.kvFlow(USED).map(::names)
    val liked: Flow<List<String>> = e.dao.kvFlow(LIKED).map(::names)
    val packs: Flow<List<Pack>> = e.dao.kvStartingFlow(PACK).map { all -> all.mapNotNull(::pack).sortedByDescending { it.at } }

    private fun names(v: ByteArray?) = v?.let { runCatching { json.decodeFromString<List<String>>(it.decodeToString()) }.getOrNull() }.orEmpty()
    private fun pack(kv: Kv) = runCatching { json.decodeFromString(Pack.serializer(), kv.v.decodeToString()) }.getOrNull()
    private fun Tx.keep(k: String, all: List<String>) = if (all.isEmpty()) dropKv(k) else put(Kv(k, json.encodeToString(all).encodeToByteArray()))
    private fun Tx.keep(p: Pack) = if (p.items.isEmpty()) dropKv(PACK + p.id) else put(Kv(PACK + p.id, json.encodeToString(Pack.serializer(), p).encodeToByteArray()))

    /** The one used last comes first. */
    suspend fun use(key: String) = e.tx { keep(USED, (listOf(key) + (names(kv(USED)) - key)).take(RECENT)) }
    suspend fun like(key: String, on: Boolean) = e.tx { val all = names(kv(LIKED)) - key; keep(LIKED, if (on) (listOf(key) + all).take(MOST) else all) }

    /** Lays stickers into the shelf as one pack. What lies there already is not kept twice; a pack of the same name gets the new ones added. */
    suspend fun bring(title: String, author: String, all: List<Ready>): Kept {
        val name = StickerName.clean(title).ifEmpty { "Brought in" }; val by = StickerName.clean(author)
        val lies = e.tx { val rows = shelf().filter { it.state == FileState.READY }.mapTo(HashSet()) { it.name }; kvStarting(PACK).mapNotNull(::pack).flatMap { it.items }.filter { it.hash in rows }.mapTo(HashSet()) { it.sum } }
        var room = MOST - e.tx { shelf().size }; var kept = 0; var twice = 0; var left = 0
        val id = StickerFile.sum("$name\n$by".encodeToByteArray()).filter { it.isLetterOrDigit() }.take(12)
        for (x in all) {
            val sum = StickerFile.sum(x.bytes)
            if (!lies.add(sum)) { twice++; continue }
            if (room <= 0) { left++; continue }
            val f = e.media.prepare(FileKind.STICKER, x.mime, width = x.width, height = x.height) { it.write(x.bytes) }
            // Each one is written down together with its file: whatever ends the app in between, nothing lies in the shelf that belongs to no pack.
            e.tx {
                add(f.copy(message = SHELF, name = f.hash, state = FileState.READY))
                val was = kv(PACK + id)?.let { pack(Kv(PACK + id, it)) } ?: Pack(id, name, by, e.now())
                keep(was.copy(items = was.items + Item(f.hash, sum, x.emoji)))
            }
            room--; kept++
        }
        return Kept(kept, twice, left)
    }

    /** Takes one sticker off the shelf, and its name out of everything that knew it. */
    suspend fun drop(f: FileRow) { e.tx { forget(setOf(f.name)) }; e.chats.dropSticker(f) }

    suspend fun dropPack(id: String) {
        val rows = e.tx {
            val p = kv(PACK + id)?.let { pack(Kv(PACK + id, it)) } ?: return@tx emptyList()
            val names = p.items.mapTo(HashSet()) { it.hash }; forget(names); dropKv(PACK + id); shelf().filter { it.name in names }
        }
        rows.forEach { e.chats.dropSticker(it) }
    }

    private fun Tx.forget(hashes: Set<String>) {
        val keys = hashes.mapTo(HashSet()) { Key.file(it) }
        for (k in listOf(USED, LIKED)) { val was = names(kv(k)); if (was.any { it in keys }) keep(k, was.filter { it !in keys }) }
        kvStarting(PACK).mapNotNull(::pack).forEach { p -> if (p.items.any { it.hash in hashes }) keep(p.copy(items = p.items.filter { it.hash !in hashes })) }
    }

    companion object {
        /** All of it begins like this, for the copies of the account ([Archive]). */
        const val KEY = "stickers/"
        private const val USED = KEY + "used"
        private const val LIKED = KEY + "liked"
        private const val PACK = KEY + "pack/"
        const val RECENT = 24
        /** So many stickers of one's own the shelf holds; each is at most [Webp.BYTES]. */
        const val MOST = 600
    }
}
