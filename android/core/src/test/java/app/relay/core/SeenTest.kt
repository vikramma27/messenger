package app.relay.core

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** "Online" and "Last here" tell of the person, never of their phone: that takes messages and confirms them by itself. */
@RunWith(RobolectricTestRunner::class)
class SeenTest {
    private lateinit var relay: Relay
    private val phones = ArrayList<Phone>()

    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }

    private suspend fun person(name: String) = relay.join(name, name.lowercase()).also { phones += it }
    private suspend fun pair(): Pair<Phone, Phone> { val a = person("Host"); val b = person("Guest"); befriend(a, b); return a to b }

    /** What the app does when it comes on the screen, and when it leaves it. */
    private suspend fun Phone.opens(chat: Phone? = null) { e.look(true); e.open.value = chat?.id; e.chats.hereIAm(e.tx { friends().map { it.id } }) }
    private suspend fun Phone.closes() { e.open.value = null; e.look(false); e.chats.hereIAm(e.tx { friends().map { it.id } }, online = false) }
    private suspend fun Phone.lastOf(other: Phone) = e.dao.contact(other.id)!!.seenAt
    private fun Phone.sees(other: Phone) = e.live.value[other.id]?.online == true

    /** The owner's case: closed half an hour ago, then a message comes in. The phone wakes, takes it and says "delivered". */
    @Test fun aDeliveredMessageSaysNothingOfThePerson() = runBlocking {
        val (a, b) = pair()
        b.opens(); a.opens(b)
        until("both there") { a.sees(b) && b.sees(a) }
        b.closes()
        until("gone at once") { !a.sees(b) }
        val left = a.lastOf(b)
        assertTrue("known since when", a.e.now() - left in -500..5_000)
        b.e.wanted.value = false // the line closes a moment later
        until("off") { b.e.online.value == Online.OFF }
        delay(3_000)
        val text = a.e.chats.send(b.id, "Are you there?")
        b.e.wanted.value = true // Google woke the phone
        until("delivered") { a.e.dao.message(text)?.state == SendState.DELIVERED }
        a.e.chats.hereIAm(listOf(b.id)) // and this one asks, as it does every minute
        delay(2_500)
        assertFalse("not online", a.sees(b))
        assertEquals("last here is when the app was closed", left, a.lastOf(b))
        // The chat stays marked as open on some phones when the screen goes off: that is no person either.
        b.e.open.value = a.id
        a.e.chats.hereIAm(listOf(b.id))
        delay(1_500)
        assertFalse("a chat left open behind a locked screen", a.sees(b))
        // An answer from the notification is written without opening the app.
        b.e.open.value = null
        b.e.chats.send(a.id, "Soon")
        until("it came") { a.text(b.id).any { it.body == "Soon" } }
        delay(500)
        assertFalse(a.sees(b)); assertEquals(left, a.lastOf(b))
        // Only now somebody looks.
        b.opens()
        until("online") { a.sees(b) }
    }

    /** Nobody was there to hear the goodbye: the service kept the time. */
    @Test fun whoComesLaterHearsWhenTheOtherWasLastHere() = runBlocking {
        val (a, b) = pair()
        a.opens(b); b.opens()
        until("both there") { a.sees(b) && b.sees(a) }
        a.closes(); a.e.wanted.value = false
        until("one is off") { a.e.online.value == Online.OFF }
        delay(2_000)
        b.closes(); val left = b.e.now()
        delay(500)
        b.e.wanted.value = false
        until("both are off") { b.e.online.value == Online.OFF }
        delay(3_000)
        a.opens(b); a.e.wanted.value = true
        until("right to the second") { kotlin.math.abs(a.lastOf(b) - left) < 1_500 }
        assertFalse(a.sees(b))
    }

    /** Also outside a chat: in the list, in the settings, at a game. */
    @Test fun whoHasTheAppOpenAnywhereIsOnline() = runBlocking {
        val (a, b) = pair()
        a.e.wanted.value = false
        until("one is off") { a.e.online.value == Online.OFF }
        b.opens(null) // the other one cannot hear this
        delay(1_500)
        a.opens(b); a.e.wanted.value = true
        until("answered from the list", 12) { a.sees(b) }
    }

    @Test fun whoHidesItLeavesNoTimeBehind() = runBlocking {
        val (a, b) = pair()
        b.e.save { it.copy(presence = false) }
        b.opens(); delay(500); b.closes(); delay(500)
        a.opens(b); delay(1_500)
        assertFalse(a.sees(b)); assertEquals(0L, a.lastOf(b))
    }

    /** An update from 1.4: its times came from phones, not from people. Later ones stay over a restart. */
    @Test fun timesFromBeforeAreForgottenOnce() = runBlocking {
        val (a, b) = pair()
        a.e.wanted.value = false
        until("off") { a.e.online.value == Online.OFF }
        a.e.tx { dropKv("seenRight"); seenIs(b.id, 5_000L) }
        a.down(); a.up()
        until("up") { a.e.ready.value }
        assertEquals(0L, a.lastOf(b))
        a.e.tx { seenIs(b.id, 7_000L) }
        a.down(); a.up()
        until("up again") { a.e.ready.value }
        assertEquals(7_000L, a.lastOf(b))
    }

    /** Two phones of one person: gone from one is not gone. */
    @Test fun oneOfTwoPhonesIsEnough() = runBlocking {
        val (a, b) = pair()
        fun says(device: Int, on: Boolean) = a.e.touch(b.id) { val p = if (on) it.phones + device else it.phones - device; it.copy(online = p.isNotEmpty(), phones = p) }
        says(1, true); says(2, true); says(1, false)
        assertTrue(a.sees(b))
        says(2, false)
        assertFalse(a.sees(b))
    }

    private fun Phone.hearsCall(other: Phone) = (e.live.value[other.id]?.callUntil ?: 0) > e.now()

    /** In another call: only after a yes, at once, to who comes later as well, and over when it is over. */
    @Test fun anotherCallIsSaidOnlyByWhoWantsIt() = runBlocking {
        val (a, b) = pair()
        b.opens(); a.opens(b)
        until("both there") { a.sees(b) && b.sees(a) }
        b.e.calling.value = true
        delay(1_500)
        assertFalse("nobody has said yes", a.hearsCall(b))
        b.e.save { it.copy(inCall = true) }
        until("said at once") { a.hearsCall(b) }
        b.closes() // the phone is at the ear
        until("gone from the app") { !a.sees(b) }
        assertTrue("and still in the call", a.hearsCall(b))
        a.closes(); a.e.wanted.value = false
        until("off") { a.e.online.value == Online.OFF }
        a.opens(b); a.e.wanted.value = true
        until("who comes later hears it") { a.hearsCall(b) }
        b.e.calling.value = false
        until("over") { !a.hearsCall(b) }
        b.e.calling.value = true
        until("another one") { a.hearsCall(b) }
        b.e.save { it.copy(presence = false) }
        until("hidden with the rest") { !a.hearsCall(b) }
        assertFalse(b.hearsCall(a))
    }

    /** Who may see it is chosen for single people: the others go on as before, and the service tells the left out neither later. */
    @Test fun oneOfThemIsLeftOut() = runBlocking {
        val (a, b) = pair(); val c = person("Player"); befriend(b, c)
        b.e.save { it.copy(presenceOf = mapOf(a.id to false)) }
        a.opens(b); c.opens(b); b.opens()
        until("the other one sees it") { c.sees(b) }
        b.closes(); until("and sees them go") { !c.sees(b) && c.lastOf(b) > 0 }
        delay(1_000)
        assertFalse(a.sees(b)); assertEquals("nothing came to the one left out", 0L, a.lastOf(b))
        // Another line, so that only the service can answer.
        a.closes(); a.e.wanted.value = false; until("off") { a.e.online.value == Online.OFF }
        a.opens(b); a.e.wanted.value = true; until("back") { a.e.online.value == Online.ON }
        delay(1_500)
        assertEquals("nor from the service", 0L, a.lastOf(b))
    }

    @Test fun nobodyButOne() = runBlocking {
        val (a, b) = pair(); val c = person("Player"); befriend(b, c)
        b.e.save { it.copy(presence = false, presenceOf = mapOf(a.id to true)) }
        a.opens(b); c.opens(b); b.opens()
        until("the one sees it") { a.sees(b) }
        b.closes(); until("and when it was") { !a.sees(b) && a.lastOf(b) > 0 }
        delay(1_000)
        assertFalse(c.sees(b)); assertEquals(0L, c.lastOf(b))
    }

    /** The choice counts at once, both ways round, while the app stays open. */
    @Test fun anotherChoiceCountsAtOnce() = runBlocking {
        val (a, b) = pair()
        a.opens(b); b.opens(); until("there") { a.sees(b) }
        b.e.save { it.copy(presenceOf = mapOf(a.id to false)) }
        until("gone for this one at once") { !a.sees(b) }
        a.e.chats.hereIAm(listOf(b.id)); delay(1_500)
        assertFalse("and no answer to who asks", a.sees(b))
        b.e.save { it.copy(presenceOf = emptyMap()) }
        until("back at once") { a.sees(b) }
    }

    /** Two in one group who are not connected: neither tells the other, and the contact in the same group hears it. */
    @Test fun aStrangerInTheGroup() = runBlocking {
        val (a, b) = pair(); val c = person("Player"); befriend(a, c)
        val g = a.e.chats.createGroup("Circle", listOf(b.id, c.id)); until("the group") { listOf(b, c).all { it.e.dao.chat(g) != null } }
        b.e.chats.send(g, "One"); c.e.chats.send(g, "Two"); until("they know each other's phones") { b.text(g).any { it.body == "Two" } && c.text(g).any { it.body == "One" } }
        c.e.look(true); b.e.look(true)
        a.e.look(true); val before = b.e.hints
        b.e.chats.hereIAm(listOf(c.id)); delay(2_000)
        assertEquals("nothing leaves the phone for somebody who is no contact", before, b.e.hints); assertFalse(c.sees(b))
        b.e.chats.hereIAm(listOf(a.id, c.id)); until("the contact") { a.sees(b) }
        assertFalse("not connected", c.sees(b))
    }

    /** "On another call" follows the same choice. */
    @Test fun theLeftOutHearOfNoCall() = runBlocking {
        val (a, b) = pair(); val c = person("Player"); befriend(b, c)
        b.e.save { it.copy(inCall = true, presenceOf = mapOf(a.id to false)) }
        a.opens(b); c.opens(b); b.opens(); until("the other one sees it") { c.sees(b) }
        b.e.calling.value = true
        until("heard") { c.hearsCall(b) }
        delay(1_000); assertFalse(a.hearsCall(b))
    }

    @Test fun theRuleOfSight() {
        val s = Settings()
        assertTrue(!s.shows("x", false) && s.shows("x", true) && s.showsAny)
        assertTrue(s.copy(presence = false).run { !shows("x", true) && !showsAny })
        assertTrue(s.copy(presence = false, presenceOf = mapOf("x" to true, "y" to false)).run { shows("x", false) && !shows("y", true) && showsAny })
        assertFalse(s.copy(presenceOf = mapOf("x" to false)).shows("x", true))
    }
}
