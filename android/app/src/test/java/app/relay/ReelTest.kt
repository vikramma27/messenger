package app.relay

import app.relay.core.Recorded
import app.relay.core.Settings
import app.relay.record.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

/** The sealed file, the mixer and the ordinary file that is computed from it: everything of a recording that needs no phone. */
class ReelTest {
    @get:Rule val folder = TemporaryFolder()
    private val key = Reel.newKey()
    private val recovery = "ABCDEFGHJKMNPQRSTVWXYZ12345678"
    private val meta = Meta("call", "chat", "Contact", startedAt = 1_700_000_000_000, people = listOf(Who("me", "Local User"), Who("c", "Contact")))
    private val sound = Track(Track.SOUND, Mp4.AAC, listOf("EYg="))

    /** A sound sample that says which one it is. */
    private fun sample(i: Int) = "sample-%06d".format(i).toByteArray()

    private fun write(f: File, seconds: Int, disk: Disk = FileDisk(f), picture: Boolean = false, end: Boolean = true): ReelWriter {
        val w = ReelWriter(disk, key, recovery, meta); w.track(sound)
        if (picture) w.track(Track(Track.PICTURE, Mp4.AVC, listOf("Z0IAHw==", "aM48gA=="), 1280, 720))
        var n = 0
        for (s in 0 until seconds) {
            repeat(47) { w.sound(sample(n++)) }
            if (picture) repeat(24) { w.look(s * 1000L + it * 1000 / 24, it == 0, "picture-$s-$it".toByteArray()) }
            repeat(4) { w.loud(mapOf(0 to (if (s % 2 == 0) 90 else 0).toByte(), 1 to (if (s % 2 == 1) 90 else 0).toByte())) }
            w.piece()
        }
        if (end) assertTrue(w.end())
        return w
    }

    private fun all(m: Mp4): ByteArray { val b = ByteBuffer.allocate(m.size().toInt()); m.position(0); while (b.hasRemaining()) if (m.read(b) < 0) break; return b.array() }

    // ---- the seal

    @Test fun nothingReadableIsInTheFile() {
        val f = folder.newFile(); write(f, 5)
        val raw = f.readBytes().toString(Charsets.ISO_8859_1)
        for (word in listOf("sample-", "Contact", "Local User", "call", "chat", "mp4a")) assertFalse("$word stands in the file", word in raw)
    }

    /** Looked at while it is being written, after every single write: there is no moment with a readable copy. */
    @Test fun nothingReadableIsThereAtAnyMoment() {
        val f = folder.newFile(); var looks = 0
        write(f, 6, object : FileDisk(f) { override fun write(b: ByteBuffer, at: Long): Int { val n = super.write(b, at); looks++; val raw = file.readBytes().toString(Charsets.ISO_8859_1); assertFalse("sample-" in raw || "Contact" in raw); return n } })
        assertTrue(looks > 8); assertEquals(listOf(f.name), f.parentFile!!.list()!!.toList())
    }

    @Test fun aWrongKeyOpensNothing() {
        val f = folder.newFile(); write(f, 3); val before = f.readBytes()
        FileDisk(f).use { assertNull(Reel.open(it, Reel.newKey())); assertNull(Reel.mend(it, Reel.newKey())); assertNull(Reel.keyOf(it, recovery.reversed())) }
        assertArrayEquals("a try with a wrong key changed the file", before, f.readBytes())
    }

    @Test fun oneChangedByteIsNoticedWhereverItIs() {
        val f = folder.newFile(); write(f, 4); val good = f.readBytes(); val whole = FileDisk(f).use { all(Mp4(Reel.open(it, key)!!)) }
        for (at in 81 until good.size step 7) {
            f.writeBytes(good.copyOf().also { it[at] = (it[at].toInt() xor 1).toByte() })
            FileDisk(f).use { d ->
                val r = Reel.open(d, key) ?: return@use // noticed at once: the index, the end or the list of who
                val read = all(Mp4(r))
                assertTrue("byte $at was changed and nobody noticed", r.damaged > 0 || read.contentEquals(whole))
                if (r.damaged > 0) assertEquals(whole.size, read.size) // the rest stays at its time, the damaged part is silent
            }
        }
    }

    @Test fun piecesCannotChangePlaces() {
        val f = folder.newFile(); write(f, 4); val good = f.readBytes()
        val r = FileDisk(f).use { d -> Reel.open(d, key)!!.pieces.map { it.at.toInt() } }
        val a = good.copyOfRange(r[1], r[2]); val b = good.copyOfRange(r[2], r[3]); assertEquals(a.size, b.size)
        f.writeBytes(good.copyOf().also { b.copyInto(it, r[1]); a.copyInto(it, r[2]) })
        FileDisk(f).use { d -> val x = Reel.open(d, key)!!; all(Mp4(x)); assertEquals(2, x.damaged) }
    }

    @Test fun theRecoveryKeyOpensItAndANewOneToo() {
        val f = folder.newFile(); write(f, 3)
        FileDisk(f).use { d ->
            assertArrayEquals(key, Reel.keyOf(d, recovery))
            Reel.open(d, key)!!.add(recovery = "9".repeat(30))
            assertArrayEquals(key, Reel.keyOf(d, "9".repeat(30)))
            assertNotNull(Reel.open(d, key))
        }
    }

    @Test fun withoutARecoveryKeyOnlyThisAppOpensIt() {
        val f = folder.newFile(); val w = ReelWriter(FileDisk(f), key, null, meta); w.track(sound); repeat(50) { w.sound(sample(it)) }; assertTrue(w.end())
        FileDisk(f).use { d -> assertNull(Reel.keyOf(d, recovery)); Reel.open(d, key)!!.add(recovery = recovery); assertArrayEquals(key, Reel.keyOf(d, recovery)) }
    }

    @Test fun nameNoteAndStarAreAddedAtTheEnd() {
        val f = folder.newFile(); write(f, 3); val before = f.readBytes()
        FileDisk(f).use { d -> Reel.open(d, key)!!.let { it.add(it.meta!!.copy(name = "Plans", note = "Friday", star = true)) } }
        FileDisk(f).use { d -> Reel.open(d, key)!!.let { it.add(it.meta!!.copy(note = "Saturday")) } }
        assertArrayEquals("what was written before stays as it is", before, f.readBytes().copyOf(before.size))
        FileDisk(f).use { d -> val m = Reel.open(d, key)!!.meta!!; assertEquals(listOf("Plans", "Saturday", true), listOf(m.name, m.note, m.star)) }
    }

    // ---- an end that nobody wrote

    /** The app is ended after any number of bytes: whatever pieces had arrived are there, in order, and the file is closed. */
    @Test fun endedAtEveryStepItCanBePlayed() {
        val f = folder.newFile(); write(f, 5); val whole = f.readBytes()
        val ends = FileDisk(f).use { d -> Reel.open(d, key)!!.pieces.map { p -> p.at + 9 + ByteBuffer.wrap(whole, p.at.toInt() + 5, 4).getInt() } }
        for (cut in 0..whole.size) {
            f.writeBytes(whole.copyOf(cut))
            FileDisk(f).use { d ->
                val r = Reel.mend(d, key); val want = ends.count { it <= cut }
                if (want == 0) { assertNull("at $cut", r); return@use }
                assertEquals("cut at $cut", want, r!!.pieces.size)
                assertEquals("cut at $cut", (0 until want * 47).toList(), samples(r))
                assertEquals(Reel.length(r.pieces), if (cut == whole.size) Reel.length(r.pieces) else r.meta!!.millis)
                val again = Reel.open(d, key); assertNotNull("not closed after $cut", again)
                assertEquals(want, again!!.pieces.size); assertNotNull(Reel.keyOf(d, recovery))
            }
        }
    }

    /** The phone lost its power: pages of the file never reached the memory and read as zeros. */
    @Test fun aHoleInTheMiddleLosesOnlyItself() {
        val f = folder.newFile(); write(f, 8, end = false); val raw = f.readBytes(); val at = FileDisk(f).use { d -> Reel.mend(d, key)!!.pieces[3] }
        f.writeBytes(raw.also { it.fill(0, at.at.toInt() - 40, at.at.toInt() + 200) })
        FileDisk(f).use { d ->
            val r = Reel.mend(d, key)!!
            assertEquals(6, r.pieces.size); assertTrue(r.damaged > 0)
            val m = all(Mp4(r)); assertTrue(m.size > 1000)
        }
    }

    /** A star is set, and the app is ended while it is written: the recording is as before or as after, never lost. */
    @Test fun endedWhileTheEndIsAdded() {
        val f = folder.newFile(); write(f, 3); val before = f.length()
        FileDisk(f).use { d -> Reel.open(d, key)!!.let { it.add(it.meta!!.copy(star = true), recovery) } }
        val whole = f.readBytes()
        for (cut in before.toInt()..whole.size) { f.writeBytes(whole.copyOf(cut)); FileDisk(f).use { d -> val r = Reel.mend(d, key)!!; assertEquals(3, r.pieces.size); assertFalse("cut at $cut", r.meta!!.torn) } }
    }

    @Test fun aMemoryThatFailsWhileWritingLosesNothingBefore() {
        val f = folder.newFile(); var left = 4_000
        val d = object : FileDisk(f) { override fun write(b: ByteBuffer, at: Long): Int { left -= b.remaining(); if (left < 0) { val k = b.duplicate(); k.limit(k.position() + k.remaining() / 2); super.write(k, at); throw IOException("no space left") }; return super.write(b, at) } }
        try { write(f, 60, d); fail("it should have failed") } catch (_: IOException) {}
        FileDisk(f).use { x -> val r = Reel.mend(x, key)!!; assertTrue(r.pieces.size >= 2); assertEquals((0 until r.pieces.size * 47).toList(), samples(r)) }
    }

    // ---- the ordinary file

    private class Box(val name: String, val from: Int, val to: Int)
    private fun boxes(b: ByteArray, from: Int, to: Int): List<Box> { val out = ArrayList<Box>(); var at = from; while (at + 8 <= to) { var n = ByteBuffer.wrap(b, at, 4).getInt().toLong(); var h = 8; if (n == 1L) { n = ByteBuffer.wrap(b, at + 8, 8).getLong(); h = 16 }; out += Box(String(b, at + 4, 4), at + h, (at + n).toInt()); at += n.toInt() }; assertEquals("the boxes fill their box", to, at); return out }
    private fun List<Box>.one(n: String) = single { it.name == n }

    /** Every sample as a player finds it: through the tables, not through the pieces. */
    private fun table(b: ByteArray, track: Int): List<Triple<Long, Boolean, ByteArray>> {
        val moov = boxes(b, 0, b.size).one("moov"); val trak = boxes(b, moov.from, moov.to).filter { it.name == "trak" }[track]
        val mdia = boxes(b, trak.from, trak.to).one("mdia"); val minf = boxes(b, mdia.from, mdia.to).one("minf"); val stbl = boxes(b, minf.from, minf.to).one("stbl"); val s = boxes(b, stbl.from, stbl.to)
        fun ints(n: String): ByteBuffer = s.one(n).let { ByteBuffer.wrap(b, it.from + 4, it.to - it.from - 4) }
        val size = ints("stsz").let { it.getInt(); List(it.getInt()) { _ -> it.getInt() } }
        val time = ints("stts").let { x -> var t = 0L; val out = ArrayList<Long>(); repeat(x.getInt()) { val n = x.getInt(); val d = x.getInt(); repeat(n) { out += t; t += d } }; out }
        val keys = s.firstOrNull { it.name == "stss" }?.let { ints("stss").let { x -> List(x.getInt()) { x.getInt() - 1 }.toSet() } }
        val runs = ints("stsc").let { x -> List(x.getInt()) { Triple(x.getInt(), x.getInt(), x.getInt()) } }
        val at = ints("co64").let { x -> List(x.getInt()) { x.getLong() } }
        assertEquals(size.size, time.size)
        val out = ArrayList<Triple<Long, Boolean, ByteArray>>(); var i = 0
        at.forEachIndexed { c, start -> var p = start.toInt(); repeat(runs.last { it.first <= c + 1 }.second) { out += Triple(time[i], keys == null || i in keys, b.copyOfRange(p, p + size[i])); p += size[i]; i++ } }
        assertEquals(size.size, i)
        return out
    }
    private fun samples(r: Reel) = table(all(Mp4(r)), 0).map { String(it.third).removePrefix("sample-").toInt() }

    @Test fun aPlayerFindsEverySampleAtItsTime() {
        val f = folder.newFile(); write(f, 7, picture = true)
        val b = FileDisk(f).use { all(Mp4(Reel.open(it, key)!!)) }
        val looks = table(b, 0); val sounds = table(b, 1)
        assertEquals(7 * 24, looks.size); assertEquals("picture-3-5", String(looks[3 * 24 + 5].third)); assertEquals(3000L + 5 * 1000 / 24, looks[3 * 24 + 5].first)
        assertEquals(List(7) { it * 24 }, looks.indices.filter { looks[it].second })
        assertEquals((0 until 7 * 47).toList(), sounds.map { String(it.third).removePrefix("sample-").toInt() }); assertEquals(100L * 1024, sounds[100].first)
    }

    /** Android's player takes the length from the head of the file and of each track. Without one it cannot jump, and it gave up as soon as it was started. */
    @Test fun theHeadSaysHowLongItIs() {
        for (picture in listOf(false, true)) {
            val f = folder.newFile(); write(f, 7, picture = picture)
            val b = FileDisk(f).use { all(Mp4(Reel.open(it, key)!!)) }
            fun int(at: Int) = ByteBuffer.wrap(b, at, 4).getInt()
            val moov = boxes(b, 0, b.size).one("moov"); val inside = boxes(b, moov.from, moov.to)
            val whole = int(inside.one("mvhd").from + 16)
            assertTrue("the file says $whole ms", whole in 6_900..7_200)
            for (t in inside.filter { it.name == "trak" }) assertEquals("what a track says, with a picture: $picture", whole, int(boxes(b, t.from, t.to).one("tkhd").from + 20))
            // The last picture stands to the end, not for a thousandth of a second.
            if (picture) boxes(b, inside.first { it.name == "trak" }.from, inside.first { it.name == "trak" }.to).one("mdia").let { m -> val long = int(boxes(b, m.from, m.to).one("mdhd").from + 16); assertTrue("the pictures last $long ms", long in whole - 60..whole) }
        }
    }

    /** A film without a length, as some programs write them: it starts where it stands. Jumping to its beginning is an error for Android, after which nothing plays. */
    @Test fun aFilmWithoutALengthIsNotWoundBack() {
        assertFalse(app.relay.ui.windsBack(ended = false, at = 0, length = 0))
        assertFalse(app.relay.ui.windsBack(ended = false, at = 900_000, length = 0))
        assertTrue(app.relay.ui.windsBack(ended = false, at = 6_900, length = 7_000))
        assertFalse(app.relay.ui.windsBack(ended = false, at = 3_000, length = 7_000))
        assertTrue(app.relay.ui.windsBack(ended = true, at = 7_000, length = 7_000))
    }

    @Test fun readingAnywhereGivesTheSameBytes() {
        val f = folder.newFile(); write(f, 6, picture = true)
        FileDisk(f).use { d ->
            val m = Mp4(Reel.open(d, key)!!); val whole = all(m); val r = java.util.Random(4)
            repeat(300) { val at = r.nextInt(whole.size); val n = 1 + r.nextInt(900); val b = ByteBuffer.allocate(n); m.position(at.toLong()); var got = 0; while (b.hasRemaining()) { val k = m.read(b); if (k < 0) break; got += k }; assertArrayEquals(whole.copyOfRange(at, at + got), b.array().copyOf(got)); assertEquals(minOf(n, whole.size - at), got) }
            assertEquals(-1, m.position(whole.size.toLong()).read(ByteBuffer.allocate(4)))
        }
    }

    @Test fun whatAnEncoderGivesBecomesLengths() {
        val x = byteArrayOf(0, 0, 0, 1, 0x67, 1, 2, 0, 0, 1, 0x68, 5, 0, 0, 0, 1, 0x65, 7, 8, 9)
        assertEquals(listOf(0x67, 0x68, 0x65), Mp4.parts(x).map { it[0].toInt() })
        assertArrayEquals(byteArrayOf(0, 0, 0, 4, 0x65, 7, 8, 9), Mp4.sample(x, false))
    }

    // ---- the mixer

    private fun tone(hz: Double, n: Int, from: Double, rate: Double, loud: Double = 0.3) = ByteArray(n * 2).also { b -> for (i in 0 until n) { val v = (sin(2 * PI * hz * (from + i) / rate) * loud * 32767).toInt(); b[i * 2] = v.toByte(); b[i * 2 + 1] = (v shr 8).toByte() } }
    /** How strong one tone is in the sound (Goertzel). */
    private fun strength(x: ShortArray, from: Int, n: Int, hz: Double): Double { var a = 0.0; var b = 0.0; for (i in from until minOf(from + n, x.size)) { a += x[i] / 32768.0 * sin(2 * PI * hz * i / 48000); b += x[i] / 32768.0 * kotlin.math.cos(2 * PI * hz * i / 48000) }; return 2 * sqrt(a * a + b * b) / n }
    private class Out { val sound = ByteArrayOutputStream(); val loud = ArrayList<Map<Int, Byte>>(); fun pcm(): ShortArray { val b = ByteBuffer.wrap(sound.toByteArray()); return ShortArray(b.remaining() / 2) { b.getShort() } }; fun put(x: ShortArray) { val b = ByteBuffer.allocate(x.size * 2); x.forEach { b.putShort(it) }; sound.write(b.array()) } }

    /** One phone's sound chip runs 0.2 % too fast, the other's 0.2 % too slow, blocks come up to 30 ms late: after five minutes both are still at their place, without a click. */
    @Test fun twoClocksThatDriftStayTogether() {
        val m = Mixer(); val a = m.lane(0, true); val b = m.lane(1, false); val o = Out(); val r = java.util.Random(1)
        val seconds = 300; var na = 0; var nb = 0
        for (ten in 1..seconds * 100) {
            val now = ten * 480L
            // each brings as many samples as its own clock says, in blocks of 10 ms
            while ((na + 1) * 480 / 1.002 <= now) { m.put(a, tone(440.0, 480, na * 480.0, 48_096.0), 960, 48_000, 1, (na + 1) * 480_000L / 1002 + r.nextInt(1440)); na++ }
            while ((nb + 1) * 480 / 0.998 <= now) { m.put(b, tone(880.0, 480, nb * 480.0, 47_904.0), 960, 48_000, 1, (nb + 1) * 480_000L / 998 + r.nextInt(1440)); nb++ }
            m.mix(now - Mixer.LAG, o::put, { o.loud += it })
        }
        val x = o.pcm(); assertTrue(abs(x.size - (seconds * 48_000 - Mixer.LAG)) <= 1024)
        for (s in listOf(5, 100, 200, 295)) { assertTrue("own voice at $s s", strength(x, s * 48_000, 4_800, 440.0) > 0.2); assertTrue("other voice at $s s", strength(x, s * 48_000, 4_800, 880.0) > 0.2) }
        // a sine of this loudness never jumps further than this between two samples; a click does
        var most = 0; for (i in 48_000 until x.size) most = maxOf(most, abs(x[i] - x[i - 1])); assertTrue("a click of $most", most < 32767 * 0.3 * 2 * PI * (440 + 880) / 48_000 * 1.25)
        assertTrue(o.loud.size in seconds * 4 - 4..seconds * 4)
    }

    @Test fun aGapIsSilenceAndWhatComesAfterIsAtItsTime() {
        val m = Mixer(); val a = m.lane(0, true); val o = Out()
        for (ten in 1..600) { val now = ten * 480L; if (ten !in 201..400) m.put(a, tone(440.0, 480, ten * 480.0, 48_000.0), 960, 48_000, 1, now); m.mix(now - Mixer.LAG, o::put, {}) }
        val x = o.pcm()
        assertTrue(strength(x, 48_000, 4_800, 440.0) > 0.25); assertEquals("silence", 0, (2 * 48_000 + 500 until 4 * 48_000 - 500).maxOf { abs(x[it].toInt()) }); assertTrue(strength(x, 4 * 48_000 + 500, 4_800, 440.0) > 0.25)
    }

    /** Nothing comes for half a second and then everything at once, as after a hiccup of the network: nothing doubled, nothing shifted for long. */
    @Test fun whatComesInABurstDoesNotShiftTheRest() {
        val m = Mixer(); val a = m.lane(1, false); val o = Out()
        for (ten in 1..1000) { val now = ten * 480L; if (ten in 300..350) { if (ten == 350) for (k in 300..350) m.put(a, tone(440.0, 480, k * 480.0, 48_000.0), 960, 48_000, 1, now) } else m.put(a, tone(440.0, 480, ten * 480.0, 48_000.0), 960, 48_000, 1, now); m.mix(now - Mixer.LAG, o::put, {}) }
        assertTrue("it runs ahead by ${a.next - 480_000}", abs(a.next - 480_000) < 48_000 / 7)
    }

    @Test fun otherRatesAndTwoChannelsComeOutRight() {
        for (rate in listOf(8_000, 16_000, 44_100, 48_000)) for (channels in 1..2) {
            val m = Mixer(); val a = m.lane(1, false); val o = Out(); val n = rate / 100
            for (ten in 1..300) { val mono = tone(440.0, n, (ten - 1) * n.toDouble(), rate.toDouble()); val x = if (channels == 1) mono else ByteArray(mono.size * 2) { mono[it / 4 * 2 + it % 2] }; m.put(a, x, x.size, rate, channels, ten * 480L); m.mix(ten * 480L - Mixer.LAG, o::put, {}) }
            assertTrue("$rate Hz, $channels", strength(o.pcm(), 48_000, 9_600, 440.0) > 0.27)
        }
    }

    @Test fun twoWhoShoutAreBentNotCut() {
        val m = Mixer(); val a = m.lane(0, true); val b = m.lane(1, false); val o = Out()
        for (ten in 1..100) { val x = tone(300.0, 480, ten * 480.0, 48_000.0, 0.98); m.put(a, x, 960, 48_000, 1, ten * 480L); m.put(b, x, 960, 48_000, 1, ten * 480L) }
        m.mix(48_000, o::put, {}); val x = o.pcm()
        assertTrue(x.maxOf { it.toInt() } in 30_000..32_767); assertTrue("flat on top", (1 until x.size).count { x[it] == x[it - 1] && x[it] > 32_000 } < x.size / 20)
    }

    @Test fun theThreadOfTheSoundNeverWaits() {
        val i = Intake(16); val x = ByteArray(960)
        repeat(100) { i.put(x, 0, x.size, 48_000, 1, it.toLong()) }
        assertEquals(84, i.dropped); var n = 0; i.take { _, _, _, _, _ -> n++ }; assertEquals(16, n)
        i.put(x, 0, x.size, 48_000, 1, 0); n = 0; i.take { _, _, _, _, _ -> n++ }; assertEquals(1, n)
    }

    // ---- a whole recording, with a clock of the test

    @Test fun onHoldItRestsAndIsNotLongerForIt() {
        val f = folder.newFile(); val w = ReelWriter(FileDisk(f), key, null, meta.copy(people = emptyList())); var t = 1L
        val p = Taping(w, PlainCoder(), { t }); p.person("me", "Local User"); p.person("c", "Contact")
        fun second(talk: Boolean) = repeat(100) { t += 10_000_000; if (talk) { p.voice("me", tone(440.0, 480, 0.0, 48_000.0), 960, 48_000, 1) }; p.turn(p.long() * 48 / 1_000_000 - Mixer.LAG) }
        repeat(3) { second(true) }; p.rest(true); repeat(20) { second(true) }; p.rest(false); repeat(2) { second(true) }
        p.turn(p.long() * 48 / 1_000_000); assertTrue(w.end())
        val r = Reel.open(FileDisk(f), key)!!
        assertTrue("${r.meta!!.millis}", r.meta!!.millis in 4_900..5_000); assertEquals(1, r.meta!!.rests.size); assertEquals(3_000L, r.meta!!.rests[0]); assertEquals(listOf("me", "c"), r.meta!!.people.map { it.id })
    }

    /** A phone that is busy to its limits: when the call ends, the last seconds of the voices are still on their way into the file. They are waited for as long as something arrives. */
    @Test fun aBusyPhoneLosesNoSoundAtTheEnd() {
        val f = folder.newFile(); val w = ReelWriter(FileDisk(f), key, null, meta.copy(people = emptyList())); val t = java.util.concurrent.atomic.AtomicLong(1)
        val plain = PlainCoder()
        val slow = object : app.relay.record.SoundCoder { override val track get() = plain.track; override fun put(pcm: ShortArray, out: (ByteArray) -> Unit) { Thread.sleep(20); plain.put(pcm, out) }; override fun end(out: (ByteArray) -> Unit) = Unit }
        val said = ArrayList<String>(); val p = Taping(w, slow, { t.get() }, says = { said += it }); p.person("me", "Local User"); p.start()
        t.set(8_000_000_001L) // it began at 1
        assertTrue(p.stop()); assertEquals(listOf("sound: whole"), said)
        val n = Reel.open(FileDisk(f), key)!!.pieces.sumOf { it.sounds.size }
        assertEquals("blocks of sound for eight seconds", 8 * 48_000 / 1024, n)
    }

    /** The encoder falls behind because the picture of a video call takes all of the phone. What is said meanwhile waits for it: no word is missing, and each stands at its time. */
    @Test fun anEncoderThatFallsBehindLosesNoWord() {
        val f = folder.newFile(); val w = ReelWriter(FileDisk(f), key, null, meta.copy(people = emptyList())); val t = java.util.concurrent.atomic.AtomicLong(1)
        val plain = PlainCoder(); val free = java.util.concurrent.CountDownLatch(1)
        val behind = object : app.relay.record.SoundCoder {
            private var n = 0
            override val track get() = plain.track
            override fun put(pcm: ShortArray, out: (ByteArray) -> Unit) { if (++n == 20) free.await(30, java.util.concurrent.TimeUnit.SECONDS); plain.put(pcm, out) }
            override fun end(out: (ByteArray) -> Unit) = Unit
        }
        val said = ArrayList<String>(); val p = Taping(w, behind, { t.get() }, says = { said += it }); p.person("me", "Local User"); p.start()
        repeat(1_000) { t.addAndGet(10_000_000); p.voice("me", tone(440.0, 480, it * 480.0, 48_000.0), 960, 48_000, 1); if (it % 25 == 24) Thread.sleep(70) } // ten seconds of talk in three
        free.countDown(); assertTrue(p.stop()); assertEquals("blocks of the voice left out", 0, p.dropped); assertEquals(listOf("sound: whole"), said)
        val r = Reel.open(FileDisk(f), key)!!; val loud = r.pieces.flatMap { x -> val b = ByteBuffer.wrap(r.body(x)); List(x.sounds.size) { b.getShort().toInt().also { b.getShort() } } }
        assertEquals("blocks of sound for ten seconds", 10 * 48_000 / 1024, loud.size); assertTrue("silent in between: $loud", loud.count { it > 5_000 } >= loud.size - 2)
    }

    // ---- who is recorded, and what is cleared

    @Test fun whoIsRecorded() {
        val off = Settings(); assertFalse(off.records("a", false)); assertFalse(off.records("a", true))
        val every = off.copy(recordVoice = Recorded.EVERY)
        assertTrue(every.records("a", false)); assertFalse("video has its own choice", every.records("a", true)); assertFalse("a hidden chat only when chosen itself", every.records("a", false, hidden = true))
        assertFalse(every.recording("a", false, false).records("a", false)); assertTrue(every.recording("a", false, false).records("b", false))
        assertTrue(every.recording("a", false, true).records("a", false, hidden = true))
        val one = off.recording("a", true, true); assertEquals(Recorded.CHOSEN, one.recordVideo); assertTrue(one.records("a", true)); assertFalse(one.records("b", true)); assertFalse(one.records("a", false))
        assertFalse("off means nobody", one.copy(recordVideo = Recorded.NEVER).records("a", true)); assertFalse(one.recording("a", true, null).records("a", true))
    }

    @Test fun whatIsCleared() {
        val now = 100 * DAY; val s = Settings(recordKeep = 30)
        assertTrue(s.clears(now - 31 * DAY, false, now)); assertFalse(s.clears(now - 29 * DAY, false, now)); assertFalse("a star stays", s.clears(0, true, now)); assertFalse(Settings().clears(0, false, now)); assertFalse(s.copy(recordKeep = 90).clears(now - 60 * DAY, false, now))
    }

    @Test fun theNameOfTheFileSaysOnlyWhen() { assertTrue(fileName(1_700_000_000_000).matches(Regex("""\d{4}-\d\d-\d\d \d\d\.\d\d\.\d\d\.sealed"""))) }
}
