package app.relay.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.Base64
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * What goes into a chat: how a garden began, and what became of it on the phone it comes from. Whoever begins with the same number gets the same
 * garden; [mark] tells on day [day] whether it still is. [past]: green, grazers and hunters, from the first day to that one, in equal steps.
 */
class GardenGift(val start: Int, val number: Int, val day: Int, val mark: Int, val touched: Boolean, val past: ByteArray) {
    fun text(): String = listOf(VERSION, start, number, day, mark, if (touched) 1 else 0, Base64.getUrlEncoder().withoutPadding().encodeToString(past)).joinToString(";")

    companion object {
        const val VERSION = "g1"
        const val POINTS = 60
        private const val LONG = 400
        /** Another phone wrote it: everything is looked at, and null is what nobody could have sent honestly. */
        fun read(text: String): GardenGift? {
            if (text.length > LONG) return null
            val p = text.split(';'); if (p.size != 7 || p[0] != VERSION) return null
            fun whole(i: Int) = p[i].toIntOrNull()?.takeIf { it.toString() == p[i] }
            val start = whole(1)?.takeIf { it in 0 until Garden.STARTS } ?: return null
            val number = whole(2)?.takeIf { it in 1..Garden.NUMBERS } ?: return null
            val day = whole(3)?.takeIf { it in 0..DAYS && it % 10 == 0 } ?: return null
            val mark = whole(4) ?: return null
            val touched = whole(5)?.takeIf { it in 0..1 } ?: return null
            val past = runCatching { Base64.getUrlDecoder().decode(p[6]) }.getOrNull() ?: return null
            if (past.size % 3 != 0 || past.size > POINTS * 3) return null
            for (i in past.indices) if ((past[i].toInt() and 255) > (when (i % 3) { 0 -> Garden.PLANTS; 1 -> Garden.MOST_GRAZERS; else -> Garden.MOST_HUNTERS })) return null
            return GardenGift(start, number, day, mark, touched == 1, past)
        }
        /** Made for a newer app: worth another sentence than nonsense. */
        fun newer(text: String): Boolean = Regex("g[1-9][0-9]{0,3};.*").matches(text) && !text.startsWith("$VERSION;")
        internal const val DAYS = 10_000_000

        fun of(g: Garden): GardenGift {
            val day = g.marks.keys.lastOrNull() ?: 0
            val rows = if (day == 0) 1 else (day / g.stride + 1).coerceAtMost(g.rows); val n = rows.coerceAtMost(POINTS)
            val past = ByteArray(n * 3) { i -> g.was(if (n == 1) 0 else (i / 3) * (rows - 1) / (n - 1), i % 3).toByte() }
            return GardenGift(g.start, g.number, day, g.marks[day] ?: 0, g.touched > 0, past)
        }
    }
}

/** What stands on the shelf of a garden, without opening it. */
class GardenTag(val id: String, val name: String, val start: Int, val number: Int, val day: Int, val green: Int, val grazers: Int, val hunters: Int, /** When it was last looked at. */ val left: Long, /** It stands still while nobody looks. */ val waits: Boolean)

/** A garden as it is kept: what lives there, its name, and what somebody sent it with. */
class GardenJar(val id: String, var name: String, val garden: Garden, var waits: Boolean = false, val gift: GardenGift? = null, var left: Long = 0)

/** Several gardens, each as one compact piece. A short head can be read without the rest. */
class GardenShelf(private val e: Engine) {
    val tags: Flow<List<GardenTag>> get() = e.dao.kvStartingFlow(KEY).map { all -> all.mapNotNull { tag(it.k.removePrefix(KEY), it.v) }.sortedByDescending { it.left } }.distinctUntilChanged { a, b -> a.size == b.size && a.indices.all { a[it].id == b[it].id && a[it].left == b[it].left && a[it].name == b[it].name } }

    /** Refuses when there are too many. */
    suspend fun add(jar: GardenJar) { val v = pack(jar, e.now()); e.tx { check(kvStarting(KEY).size < MOST) { "garden_many" }; put(Kv(KEY + jar.id, v)) } }
    /** Only where it still is: one that was thrown away meanwhile does not come back. */
    suspend fun keep(id: String, packed: ByteArray) = e.tx { if (kv(KEY + id) != null) put(Kv(KEY + id, packed)) }
    suspend fun open(id: String): GardenJar? = e.tx { kv(KEY + id) }?.let { unpack(id, it) }
    suspend fun drop(id: String) = e.tx { dropKv(KEY + id) }
    suspend fun drop() = e.tx { dropKvStarting(KEY) }

    companion object {
        const val KEY = "garden/"
        const val MOST = 12
        /** One day of the garden for every ten minutes away, and no more than so many days at once. */
        const val AWAY = 10 * 60_000L; const val CATCH_UP = 60
        private const val VERSION = 1

        /** So many days went by in a garden that was left at [left]. A clock that was set back makes none. */
        fun missed(left: Long, now: Long): Int = if (left <= 0 || now <= left) 0 else ((now - left) / AWAY).coerceAtMost(CATCH_UP.toLong()).toInt()

        fun pack(jar: GardenJar, now: Long): ByteArray {
            val g = jar.garden; val out = ByteArrayOutputStream(24_000); val head = DataOutputStream(out)
            head.writeByte(VERSION); head.writeUTF(jar.name); head.writeByte(g.start); head.writeInt(g.number); head.writeInt(g.day); head.writeShort(g.green.toInt()); head.writeByte(g.grazers); head.writeByte(g.hunters); head.writeLong(now); head.writeBoolean(jar.waits); head.flush()
            DataOutputStream(DeflaterOutputStream(out).buffered(1 shl 13)).use { body(it, jar) }
            return out.toByteArray()
        }

        private fun body(d: DataOutputStream, jar: GardenJar) {
            val g = jar.garden
            d.writeUTF(jar.gift?.text().orEmpty())
            d.writeLong(g.luck); for (v in intArrayOf(g.time, g.next, g.rain, g.touched, g.whole, g.done, g.starved, g.highest, g.old, g.stride, g.rows)) d.writeInt(v)
            d.writeFloat(g.windX); d.writeFloat(g.windY); d.writeFloat(g.first); for (v in g.lately) d.writeInt(v)
            for (v in g.water) d.writeFloat(v); for (v in g.heat) d.writeFloat(v)
            for (i in 0 until Garden.PLANTS) { d.writeByte(g.pk[i]); if (g.pk[i] != 0) { d.writeFloat(g.px[i]); d.writeFloat(g.py[i]); d.writeFloat(g.pm[i]) } }
            for (i in 0 until Garden.BEINGS) {
                d.writeByte(g.kind[i]); if (g.kind[i] == 0) continue
                for (v in intArrayOf(g.id[i], g.born[i], g.life[i], g.gen[i], g.rest[i], g.cool[i], g.doing[i], g.aim[i])) d.writeInt(v)
                for (v in floatArrayOf(g.x[i], g.y[i], g.dx[i], g.dy[i], g.food[i], g.size[i], g.speed[i], g.sight[i], g.hue[i], g.gait[i])) d.writeFloat(v)
            }
            d.write(g.past, 0, g.rows * Garden.ROW)
            d.writeInt(g.kin.size); for (k in g.kin.values) { for (v in intArrayOf(k.id, k.mum, k.dad, k.born, k.gen, k.died, k.kids)) d.writeInt(v); d.writeByte(k.kind); d.writeByte(k.why); for (v in floatArrayOf(k.size, k.speed, k.sight, k.hue)) d.writeFloat(v) }
            d.writeInt(g.names.size); for ((n, t) in g.names) { d.writeInt(n); d.writeUTF(t) }
            d.writeInt(g.diary.size); for (n in g.diary) { d.writeInt(n.day); d.writeByte(n.what); d.writeInt(n.a); d.writeInt(n.b); d.writeUTF(n.who) }
            d.writeInt(g.marks.size); for ((n, m) in g.marks) { d.writeInt(n); d.writeInt(m) }
        }

        fun tag(id: String, v: ByteArray): GardenTag? = runCatching { DataInputStream(ByteArrayInputStream(v)).tag(id) }.getOrNull()
        private fun DataInputStream.tag(id: String): GardenTag {
            require(readUnsignedByte() == VERSION); val name = readUTF(); val start = readUnsignedByte().also { require(it < Garden.STARTS) }
            return GardenTag(id, name, start, readInt(), readInt(), readUnsignedShort(), readUnsignedByte(), readUnsignedByte(), readLong(), readBoolean())
        }

        /** Null for what is damaged: a copy that came from elsewhere is not trusted either. */
        fun unpack(id: String, v: ByteArray): GardenJar? = runCatching {
            val from = ByteArrayInputStream(v); val t = DataInputStream(from).tag(id)
            DataInputStream(InflaterInputStream(from).buffered(1 shl 13)).use { d ->
                val gift = GardenGift.read(d.readUTF()); val g = Garden.empty(t.start, t.number); read(d, g)
                GardenJar(id, t.name, g, t.waits, gift, t.left)
            }
        }.getOrNull()

        private fun DataInputStream.int(within: IntRange) = readInt().also { require(it in within) }
        private fun DataInputStream.real(least: Float = -4f, most: Float = 4f) = readFloat().also { require(it >= least && it <= most) }
        private fun read(d: DataInputStream, g: Garden) {
            val any = 0..Int.MAX_VALUE
            g.luck = d.readLong().also { require(it != 0L) }; g.time = d.int(any); g.next = d.int(any); g.rain = d.int(0..1000); g.touched = d.int(any); g.whole = d.int(any); g.done = d.int(any); g.starved = d.int(any); g.highest = d.int(any); g.old = d.int(any); g.stride = d.int(1..(1 shl 20)); g.rows = d.int(0..512)
            g.windX = d.real(); g.windY = d.real(); g.first = d.real(.1f); for (i in g.lately.indices) g.lately[i] = d.readInt()
            for (i in g.water.indices) g.water[i] = d.real(0f, 1f); for (i in g.heat.indices) g.heat[i] = d.real(0f, 1f)
            for (i in 0 until Garden.PLANTS) { g.pk[i] = d.readUnsignedByte().also { require(it <= 5) }; if (g.pk[i] != 0) { g.px[i] = d.real(0f, Garden.WIDE); g.py[i] = d.real(0f, Garden.WIDE); g.pm[i] = d.real(0f, 1f) } }
            for (i in 0 until Garden.BEINGS) {
                g.kind[i] = d.readUnsignedByte().also { require(it <= 2) }; if (g.kind[i] == 0) continue
                g.id[i] = d.int(1..Int.MAX_VALUE); g.born[i] = d.readInt(); g.life[i] = d.int(any); g.gen[i] = d.int(any); g.rest[i] = d.int(0..10_000); g.cool[i] = d.int(0..10_000); g.doing[i] = d.int(0..5)
                g.aim[i] = d.int(-1 until (if (g.kind[i] == Garden.GRAZER) Garden.PLANTS else Garden.BEINGS))
                g.x[i] = d.real(0f, Garden.WIDE); g.y[i] = d.real(0f, Garden.WIDE); g.dx[i] = d.real(); g.dy[i] = d.real(); g.food[i] = d.real(); g.size[i] = d.real(Garden.LEAST); g.speed[i] = d.real(Garden.LEAST); g.sight[i] = d.real(Garden.LEAST); g.hue[i] = d.real(0f, 1f); g.gait[i] = d.real(0f)
            }
            g.past = ByteArray(maxOf(64, g.rows) * Garden.ROW).also { d.readFully(it, 0, g.rows * Garden.ROW) }
            repeat(d.int(0..5_000)) {
                val id = d.int(any); val mum = d.int(any); val dad = d.int(any); val born = d.readInt(); val gen = d.int(any); val died = d.readInt(); val kids = d.int(any); val kind = d.readUnsignedByte(); val why = d.readUnsignedByte()
                require(kind in 1..2)
                g.kin[id] = GardenKin(id, kind, mum, dad, born, gen, d.real(), d.real(), d.real(), d.real(0f, 1f)).also { it.died = died; it.why = why; it.kids = kids }
            }
            repeat(d.int(0..100)) { val n = d.int(any); g.names[n] = GardenNote.clean(d.readUTF()) }
            repeat(d.int(0..400)) { g.diary += GardenNote(d.int(any), d.readUnsignedByte(), d.readInt(), d.readInt(), GardenNote.clean(d.readUTF())) }
            repeat(d.int(0..400)) { g.marks[d.int(any)] = d.readInt() }
            g.count()
        }

        /** What came of the same garden here and there. Empty while there is nothing to compare yet. */
        fun compared(g: Garden, gift: GardenGift): String {
            if (gift.day == 0) return "Both begin alike. Nothing is to be compared yet."
            if (g.day < gift.day) return "The one that was sent has reached day ${gift.day}. When yours is there, the two are compared."
            val own = g.marks[gift.day] ?: return ""
            return if (own == gift.mark) "On day ${gift.day} both gardens were the same, to the last thread."
            else "On day ${gift.day} the two were no longer the same: " + when { g.touched > 0 && gift.touched -> "a hand reached into both."; g.touched > 0 -> "your hand reached into yours."; gift.touched -> "a hand reached into the other one."; else -> "they were not made by the same version of the app." }
        }
    }
}
