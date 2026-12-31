package app.relay.core

import java.io.ByteArrayOutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Skies that a person keeps, their stars, and a sky on its way to another phone. */
@RunWith(RobolectricTestRunner::class)
class SkiesTest {
    private lateinit var relay: Relay
    private val phones = ArrayList<Phone>()
    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }
    private suspend fun person(name: String) = relay.join(name, name.lowercase()).also { phones += it }
    private val two = SkyText.write(ReadySkies.of("two")!!.begin()); private val eight = SkyText.write(ReadySkies.of("eight")!!.begin())
    private suspend fun fails(why: String, go: suspend () -> Unit) { val x = try { go(); null } catch (e: Exception) { e }; assertEquals(why, x?.message) }

    @Test fun oneKeepsOnesOwn() = runBlocking {
        val s = Skies(person("Host").e); assertTrue(s.mine().first().isEmpty()); s.keep("  First one ", two); s.keep("Second", eight); assertEquals(setOf("First one", "Second"), s.mine().first().map { it.name }.toSet())
        s.keep("first ONE", eight); s.mine().first().let { assertEquals("the same name takes the place", 2, it.size); assertEquals(eight, it.single { k -> k.name == "first ONE" }.seed) }
        fails("name") { s.keep("   ", two) }; fails("sky") { s.keep("Bad", "G1.nothing.at") }; s.drop(s.mine().first().single { it.name == "Second" }.id); assertEquals(1, s.mine().first().size)
        for (i in 1 until Skies.MANY) s.keep("Sky $i", two); fails("skies_many") { s.keep("One more", two) }; s.keep("Sky 3", eight); assertEquals(Skies.MANY, s.mine().first().size); s.keep("Sky 4", two); s.drop(s.mine().first()[0].id); s.keep("x".repeat(99), two); assertEquals(Skies.NAME, s.mine().first().maxOf { it.name.length })
    }
    @Test fun theLastSkyWaits() = runBlocking { val a = person("Host"); val s = Skies(a.e); assertNull(s.last()); s.leave(two); assertEquals(two, s.last()); a.e.tx { put(Kv("sky/last", "broken".encodeToByteArray())) }; assertNull(s.last()) }
    @Test fun aStarStays() = runBlocking {
        val a = person("Host"); val s = Skies(a.e); s.earn("far", 1); s.earn("far", 6); s.earn("ten", 3); s.earn("far", 1); s.earn("unknown", 7); s.earn("far", 99); assertEquals(mapOf("far" to 7, "ten" to 3), s.stars().first())
        a.e.tx { put(Kv("sky/stars", "{\"far\":900,\"ten\":2,\"gone\":1}".encodeToByteArray())) }; assertEquals("what cannot be is left out", mapOf("ten" to 2), s.stars().first()); a.e.tx { put(Kv("sky/stars", "no".encodeToByteArray())) }; assertTrue(s.stars().first().isEmpty())
    }
    @Test fun damagedOnesAreLeftOut() = runBlocking { val a = person("Host"); val s = Skies(a.e); s.keep("Good", two); a.e.tx { put(Kv("sky/own/x", "{".encodeToByteArray())); put(Kv("sky/own/y", json.encodeToString(SkyKept.serializer(), SkyKept("y", "Bad", "G1.a.b", 1)).encodeToByteArray())) }; assertEquals(listOf("Good"), s.mine().first().map { it.name }) }
    @Test fun theyComeAlongInABackup() = runBlocking {
        val a = person("Host"); val s = Skies(a.e); s.keep("Mine", two); s.earn("far", 7); s.leave(eight); val out = ByteArrayOutputStream(); val key = a.e.account.newRecoveryKey(); a.e.account.setRecoveryKey(key); a.e.account.backup(out, false); a.close(); phones -= a
        val r = Phone("New phone").also { phones += it }; r.e.account.restore(out.toByteArray().inputStream(), key); val n = Skies(r.e); assertEquals(listOf("Mine"), n.mine().first().map { it.name }); assertEquals(mapOf("far" to 7), n.stars().first()); assertEquals(eight, n.last())
    }
    @Test fun aSkyGoesToAnotherPhone() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b); val card = WorldCard(WorldCard.GRAVITY, "Two suns", two)
        a.e.chats.send(b.id, "Two suns: 2 stars and 2 planets.", world = card); until("it came") { b.text(a.id).isNotEmpty() }; val m = b.text(a.id).single(); assertEquals(card, m.world()); assertTrue("an older app reads words", "Two suns" in m.body); assertNotNull(SkyText.read(m.world()!!.seed))
        val full = Sky(); for (i in 0 until 60) full.add(1, 1e4, i * 50.0, i * 7.0, 1.0, 1.0, i); for (i in 0 until 240) full.grain(i * 1.0, 2.0, 3.0, 4.0, i)
        a.e.chats.send(b.id, "A full one", world = WorldCard(WorldCard.GRAVITY, "Full", SkyText.write(full))); until("the fullest, too") { b.text(a.id).size == 2 }; assertEquals(60, SkyText.read(b.text(a.id).last().world()!!.seed)!!.n)
    }
}
