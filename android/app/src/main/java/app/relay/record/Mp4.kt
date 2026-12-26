package app.relay.record

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.channels.ClosedChannelException
import java.nio.channels.SeekableByteChannel
import java.util.Base64

/**
 * A recording as an ordinary MP4 file that is nowhere: the table at its beginning is computed from the index of the sealed file,
 * the contents are unsealed piece by piece when somebody reads there. The player reads it, and so does whoever saves or shares an ordinary file.
 */
class Mp4(private val reel: Reel) : SeekableByteChannel {
    private val pieces = reel.pieces.filter { it.body > 0 }
    private val starts = LongArray(pieces.size + 1).also { for (i in pieces.indices) it[i + 1] = it[i] + pieces[i].body }
    /** Before [top], which needs it: without it the file said it lasted no time at all, and Android's player refused it. */
    private val total = maxOf(1L, reel.meta?.millis ?: 0, Reel.length(reel.pieces))
    private val top: ByteArray = head()
    private val length = top.size + starts.last()
    private var at = 0L
    private var open = true
    private val kept = object : LinkedHashMap<Int, ByteArray>(4, 0.75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<Int, ByteArray>) = size > 3 }

    override fun size() = length
    override fun position() = at
    override fun position(p: Long): Mp4 { require(p >= 0); at = p; return this }
    override fun isOpen() = open
    override fun close() { open = false; reel.close() }
    override fun write(b: ByteBuffer): Int = throw java.nio.channels.NonWritableChannelException()
    override fun truncate(n: Long): SeekableByteChannel = throw java.nio.channels.NonWritableChannelException()

    @Synchronized override fun read(b: ByteBuffer): Int {
        if (!open) throw ClosedChannelException()
        if (at >= length) return -1
        val before = b.remaining()
        while (b.hasRemaining() && at < length) {
            if (at < top.size) { val n = minOf(b.remaining().toLong(), top.size - at).toInt(); b.put(top, at.toInt(), n); at += n; continue }
            val x = at - top.size
            val i = starts.binarySearch(x).let { if (it >= 0) it else -it - 2 }
            val body = kept.getOrPut(i) { reel.body(pieces[i]) }
            val off = (x - starts[i]).toInt(); val n = minOf(b.remaining(), body.size - off)
            b.put(body, off, n); at += n
        }
        return before - b.remaining()
    }

    private fun head(): ByteArray {
        val video = reel.tracks.any { it.kind == Track.PICTURE }
        val brand = if (video) "isom" else "M4A "
        val f = box("ftyp") { four(brand); int(0x200); four("isom"); four("mp42"); if (!video) four("M4A ") }
        val size = moov(0).size
        val base = f.size + size + 16L
        return f + moov(base) + ByteArrayOutputStream().apply { int(1); four("mdat"); long(starts.last() + 16) }.toByteArray()
    }

    private fun moov(base: Long): ByteArray = box("moov") {
        val made = ((reel.meta?.startedAt ?: 0) / 1000 + 2_082_844_800L).toInt()
        full("mvhd") { int(made); int(made); int(1000); int(total.toInt()); int(0x10000); short(0x100); short(0); int(0); int(0); matrix(); repeat(6) { int(0) }; int(3) }
        reel.tracks.sortedByDescending { it.kind }.forEachIndexed { n, t ->
            val picture = t.kind == Track.PICTURE
            val mine = pieces.indices.filter { if (picture) pieces[it].looks.isNotEmpty() else pieces[it].sounds.isNotEmpty() }
            if (mine.isEmpty()) return@forEachIndexed
            write(box("trak") {
                full("tkhd", flags = 3) { int(made); int(made); int(n + 1); int(0); int(total.toInt()); int(0); int(0); short(0); short(0); short(if (picture) 0 else 0x100); short(0); matrix(); int(t.width shl 16); int(t.height shl 16) }
                write(box("mdia") {
                    val runs = if (picture) lookRuns(mine) else soundRuns(mine)
                    full("mdhd") { int(made); int(made); int(if (picture) 1000 else RATE); int(runs.sumOf { it.first.toLong() * it.second }.toInt()); short(0x55C4); short(0) }
                    full("hdlr") { int(0); four(if (picture) "vide" else "soun"); int(0); int(0); int(0); write(0) }
                    write(box("minf") {
                        if (picture) full("vmhd", flags = 1) { int(0); int(0) } else full("smhd") { int(0) }
                        write(box("dinf") { full("dref") { int(1); full("url ", flags = 1) {} } })
                        write(box("stbl") {
                            full("stsd") { int(1); write(if (picture) look(t) else sound(t)) }
                            full("stts") { int(runs.size); runs.forEach { (count, long) -> int(count); int(long) } }
                            if (picture) full("stss") { val keys = ArrayList<Int>(); var k = 0; mine.forEach { i -> pieces[i].keys.forEach { k++; if (it) keys += k } }; int(keys.size); keys.forEach { int(it) } }
                            full("stsc") {
                                val per = mine.map { if (picture) pieces[it].looks.size else pieces[it].sounds.size }
                                val change = per.indices.filter { it == 0 || per[it] != per[it - 1] }
                                int(change.size); change.forEach { int(it + 1); int(per[it]); int(1) }
                            }
                            full("stsz") { int(0); int(mine.sumOf { if (picture) pieces[it].looks.size else pieces[it].sounds.size }); mine.forEach { i -> (if (picture) pieces[i].looks else pieces[i].sounds).forEach { int(it) } } }
                            full("co64") { int(mine.size); mine.forEach { long(base + starts[it] + if (picture) pieces[it].soundBytes else 0) } }
                        })
                    })
                })
            })
        }
    }

    /** How long each sound sample is. Where a damaged piece is left out, the last one before it is stretched, so that all after it stays at its time. */
    private fun soundRuns(mine: List<Int>): List<Pair<Int, Int>> {
        val out = ArrayList<Pair<Int, Int>>(); var run = 0
        mine.forEachIndexed { n, i ->
            val p = pieces[i]; run += p.sounds.size
            val gap = if (n + 1 < mine.size) pieces[mine[n + 1]].from - p.from - p.sounds.size else 0
            if (gap > 0) { if (run > 1) out += run - 1 to 1024; out += 1 to 1024 * (gap + 1); run = 0 }
        }
        if (run > 0) out += run to 1024
        return out
    }

    private fun lookRuns(mine: List<Int>): List<Pair<Int, Int>> {
        val at = mine.flatMap { pieces[it].times.asList() }
        val out = ArrayList<Pair<Int, Int>>()
        at.indices.forEach { i ->
            val long = ((if (i + 1 < at.size) at[i + 1] else maxOf(total, at[i] + 1)) - if (i == 0) 0 else at[i]).coerceAtLeast(1).toInt()
            if (out.isNotEmpty() && out.last().second == long) out[out.size - 1] = out.last().first + 1 to long else out += 1 to long
        }
        return out
    }

    private fun sound(t: Track): ByteArray = box("mp4a") {
        write(ByteArray(6)); short(1); write(ByteArray(8)); short(1); short(16); int(0); int(RATE shl 16)
        val asc = Base64.getDecoder().decode(t.setup[0])
        full("esds") {
            write(3); write(23 + asc.size); short(1); write(0)
            write(4); write(15 + asc.size); write(0x40); write(0x15); write(ByteArray(3)); int(64_000); int(32_000)
            write(5); write(asc.size); write(asc)
            write(6); write(1); write(2)
        }
    }

    private fun look(t: Track): ByteArray {
        val hevc = t.mime == HEVC
        val sets = t.setup.map { Base64.getDecoder().decode(it) }
        return box(if (hevc) "hvc1" else "avc1") {
            write(ByteArray(6)); short(1); write(ByteArray(16)); short(t.width); short(t.height); int(0x480000); int(0x480000); int(0); short(1); write(ByteArray(32)); short(24); short(-1)
            write(if (hevc) box("hvcC") { hevc(sets) } else box("avcC") { avc(sets) })
        }
    }

    private fun ByteArrayOutputStream.avc(sets: List<ByteArray>) {
        val sps = sets.filter { it[0].toInt() and 31 == 7 }; val pps = sets.filter { it[0].toInt() and 31 == 8 }
        write(1); write(sps[0], 1, 3); write(0xFF); write(0xE0 or sps.size); sps.forEach { short(it.size); write(it) }; write(pps.size); pps.forEach { short(it.size); write(it) }
    }

    private fun ByteArrayOutputStream.hevc(sets: List<ByteArray>) {
        fun kind(x: ByteArray) = x[0].toInt() shr 1 and 63
        val sps = plain(sets.first { kind(it) == 33 })
        write(1); write(sps, 3, 12) // who can decode it, as the first set of values says
        short(0xF000); write(0xFC); write(0xFC or 1); write(0xF8); write(0xF8); short(0)
        write(((sps[2].toInt() shr 1 and 7) + 1 shl 3) or ((sps[2].toInt() and 1) shl 2) or 3)
        val kinds = listOf(32, 33, 34).map { k -> k to sets.filter { kind(it) == k } }.filter { it.second.isNotEmpty() }
        write(kinds.size)
        kinds.forEach { (k, all) -> write(0x80 or k); short(all.size); all.forEach { short(it.size); write(it) } }
    }

    companion object {
        const val RATE = 48_000
        const val HEVC = "video/hevc"; const val AVC = "video/avc"; const val AAC = "audio/mp4a-latm"

        private fun ByteArrayOutputStream.int(x: Int) { write(x ushr 24); write(x ushr 16); write(x ushr 8); write(x) }
        private fun ByteArrayOutputStream.short(x: Int) { write(x ushr 8); write(x) }
        private fun ByteArrayOutputStream.long(x: Long) { int((x ushr 32).toInt()); int(x.toInt()) }
        private fun ByteArrayOutputStream.four(x: String) = write(x.toByteArray(Charsets.ISO_8859_1))
        private fun ByteArrayOutputStream.matrix() { int(0x10000); int(0); int(0); int(0); int(0x10000); int(0); int(0); int(0); int(0x40000000) }
        private fun box(name: String, body: ByteArrayOutputStream.() -> Unit): ByteArray { val b = ByteArrayOutputStream().apply(body); return ByteArrayOutputStream(b.size() + 8).apply { int(b.size() + 8); four(name); b.writeTo(this) }.toByteArray() }
        private fun ByteArrayOutputStream.full(name: String, flags: Int = 0, body: ByteArrayOutputStream.() -> Unit) = write(box(name) { int(flags); body() })

        /** Takes the bytes out that only keep a start mark from appearing inside. */
        private fun plain(x: ByteArray): ByteArray { val o = ByteArrayOutputStream(); var zeros = 0; for (b in x) { if (zeros >= 2 && b == 3.toByte()) { zeros = 0; continue }; o.write(b.toInt()); zeros = if (b == 0.toByte()) zeros + 1 else 0 }; return o.toByteArray() }

        /** The parts of what an encoder gives, which puts a start mark (00 00 01) before each. */
        fun parts(x: ByteArray): List<ByteArray> {
            val from = ArrayList<Int>(); var i = 0
            while (i + 2 < x.size) { if (x[i] == 0.toByte() && x[i + 1] == 0.toByte() && x[i + 2] == 1.toByte()) { from += i + 3; i += 3 } else i++ }
            return from.mapIndexed { n, a ->
                var end = if (n + 1 < from.size) from[n + 1] - 3 else x.size
                while (end > a && x[end - 1] == 0.toByte()) end--
                x.copyOfRange(a, end)
            }.filter { it.isNotEmpty() }
        }

        /** A picture as an MP4 file has it: each part with its length before it, without the values that already stand in the table. */
        fun sample(x: ByteArray, hevc: Boolean): ByteArray = ByteArrayOutputStream(x.size + 16).apply {
            parts(x).filter { if (hevc) (it[0].toInt() shr 1 and 63) !in 32..35 else (it[0].toInt() and 31) !in 7..9 }.forEach { int(it.size); write(it) }
        }.toByteArray()

        fun setup(vararg x: ByteArray): List<String> = x.flatMap { parts(it) }.map { Base64.getEncoder().encodeToString(it) }
    }
}
