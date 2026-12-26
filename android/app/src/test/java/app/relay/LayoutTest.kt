package app.relay

import app.relay.record.Layout
import app.relay.record.Lead
import app.relay.record.Spot
import org.junit.Assert.*
import org.junit.Test

/** Where everybody stands in the picture of a recorded call. */
class LayoutTest {
    private val sizes = listOf(720 to 1280, 1280 to 720, 480 to 848, 352 to 640)
    private fun Spot.touches(o: Spot) = x < o.x + o.w && o.x < x + w && y < o.y + o.h && o.y < y + h

    @Test fun everybodyIsInsideAndNobodyCovered() {
        for ((w, h) in sizes) for (n in 1..12) for (plain in listOf(true, false)) {
            val all = Layout.plan(w, h, n, plain); assertEquals(n, all.size)
            all.forEach { assertTrue("$w x $h, $n: $it", it.x >= 0 && it.y >= 0 && it.w >= 40 && it.h >= 40 && it.x + it.w <= w && it.y + it.h <= h) }
            val apart = if (n == 2 && !plain) all.drop(1) else all
            for (i in apart.indices) for (k in 0 until i) assertFalse("$w x $h, $n: ${apart[i]} over ${apart[k]}", apart[i].touches(apart[k]))
        }
    }
    @Test fun theOtherIsLargeAndThisPersonSmall() { for ((w, h) in sizes) { val (o, me) = Layout.plan(w, h, 2, false); assertEquals(Spot(0, 0, w, h), o); assertTrue(me.w * me.h * 6 < w * h); assertTrue(me.x > w / 2 && me.y > h / 2) } }
    @Test fun whoSpeaksHasMoreThanHalf() { for ((w, h) in sizes) for (n in 3..12) assertTrue("$w x $h, $n", Layout.plan(w, h, n, false)[0].let { it.w * it.h * 2 >= w * h }) }
    @Test fun withoutCamerasAllAreAlike() { for ((w, h) in sizes) for (n in listOf(2, 4, 6, 8)) { val all = Layout.plan(w, h, n, true); assertTrue(all.maxOf { it.w * it.h } - all.minOf { it.w * it.h } < w * h / 50) } }
    @Test fun nothingOfAPictureIsLost() {
        val s = Spot(10, 20, 720, 1000)
        for ((w, h) in listOf(1280 to 720, 720 to 1280, 1080 to 2400, 1 to 1)) { val f = Layout.fit(s, w, h); assertTrue(f.x >= s.x && f.y >= s.y && f.x + f.w <= s.x + s.w && f.y + f.h <= s.y + s.h); assertEquals(w.toFloat() / h, f.w.toFloat() / f.h, 0.02f * w / h) }
        assertEquals(s, Layout.fit(s, 0, 0))
    }
    @Test fun aSharedScreenIsKnownByItsLength() { assertTrue(Layout.screen(1080, 2400)); assertTrue(Layout.screen(720, 1520)); assertFalse(Layout.screen(720, 1280)); assertFalse(Layout.screen(640, 480)); assertFalse(Layout.screen(0, 0)) }
    @Test fun aWarmPhoneGetsFewerPictures() { assertEquals(listOf(24, 24, 12, 6, 2), (0..4).map { Layout.frames(it, false) }); assertEquals(12, Layout.frames(0, true)); assertEquals(6, Layout.frames(3, true)) }

    @Test fun theSpeakerIsLargeButNotAtEveryCough() {
        val l = Lead(); val all = listOf("a", "b", "c")
        assertEquals("a", l.next(all, emptySet(), emptySet(), 0)); assertEquals("too soon", "a", l.next(all, setOf("b"), emptySet(), 500)); assertEquals("b", l.next(all, setOf("b"), emptySet(), 2_100))
        assertEquals("who speaks stays", "b", l.next(all, setOf("b", "c"), emptySet(), 9_000)); assertEquals("silence changes nothing", "b", l.next(all, emptySet(), emptySet(), 20_000)); assertEquals("c", l.next(all, setOf("c"), emptySet(), 21_000))
        assertEquals("a", l.next(listOf("a", "b"), emptySet(), emptySet(), 21_100)); assertNull(l.next(emptyList(), emptySet(), emptySet(), 22_000))
    }
    @Test fun aSharedScreenComesFirst() { val l = Lead(); assertEquals("a", l.next(listOf("a", "b"), setOf("a"), emptySet(), 0)); assertEquals("b", l.next(listOf("a", "b"), setOf("a"), setOf("b"), 100)); assertEquals("b", l.next(listOf("a", "b"), setOf("a"), setOf("b"), 9_000)) }
}
