package app.relay

import android.provider.Settings.Global
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Kv
import app.relay.core.Message
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Theme
import app.relay.core.Trace
import app.relay.core.TraceKind
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.Page
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The suggested words above the text field: how the row comes and goes, what a touch does, the card about places, and the page of what was learned. */
@RunWith(RobolectricTestRunner::class)
class OffersLooksTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val bench get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = bench.phone.e
    private lateinit var relay: Relay
    private lateinit var other: Phone

    @Before fun setUp() {
        relay = Relay()
        other = rule.work { relay.join("Contact", "contact_one") }
        rule.work { e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) }; befriend(bench.phone, other) }
        rule.see("Chats")
    }
    @After fun tearDown() { other.close(); bench.phone.close(); relay.close() }

    private suspend fun quiet() = kotlinx.coroutines.delay(1_500)
    private var n = 0
    /** The same talk on the last days, at this time of the day; "Me: " before one's own lines. */
    private fun days(count: Int, vararg lines: String, back: Long = 0) = rule.work { e.tx { for (d in count downTo 1) lines.forEachIndexed { i, s -> val mine = s.startsWith("Me: ")
        add(Message(guid = "o-${n++}", chat = other.id, sender = if (mine) "" else other.id, mine = mine, at = e.now() - d * 86_400_000L - back + i * 30_000L, body = s.removePrefix("Me: "), read = true)) } } }
    private fun comes(text: String) = rule.work { other.e.chats.send(e.me.value!!.id, text).also { g -> until("it arrives") { e.dao.message(g) != null } } }
    private fun talk() { rule.runOnUiThread { rule.activity.nav!!.talk(other.id) }; rule.see("Message") }
    private fun box(text: String) = rule.see(text).fetchSemanticsNode().boundsInRoot
    private fun field() = rule.onAllNodes(hasSetTextAction()).onLast()
    private fun written() = field().fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()
    private fun night() { rule.work { e.save { it.copy(theme = Theme.DARK) } }; rule.waitForIdle() }
    private fun fine() { assertEquals(emptyList<String>(), rule.stumbles()); assertEquals(emptyList<String>(), rule.crooked()) }

    @Test fun aTouchPutsTheWordsIntoTheFieldAndTheRowGoes() {
        days(5, "Saptiya da?", "Me: ippo dhaan sapten da"); comes("saptiya"); talk()
        rule.see("Suggested on this phone"); rule.tap("ippo dhaan sapten da")
        rule.holds("in the field, not sent") { written() == "ippo dhaan sapten da" }; rule.gone("Suggested on this phone")
        assertEquals("nothing went out", 5, rule.work { e.tx { spoken(other.id, 100) } }.count { it.mine })
        field().performTextReplacement(""); rule.see("Suggested on this phone")
    }

    /** The row has its own room: the last message stands above it, and nothing lies on anything. */
    @Test fun itNeverLiesOverTheLastMessage() {
        days(5, "Saptiya da?", "Me: ippo dhaan sapten da"); val g = comes("Dei, saptiya da?"); talk()
        val row = box("Suggested on this phone"); val last = box("Dei, saptiya da?")
        assertTrue("$last above $row", last.bottom <= row.top); assertTrue(row.bottom <= field().fetchSemanticsNode().boundsInRoot.top); assertTrue(g.isNotEmpty())
    }

    /** While the next message is thought about the row stays open: the page does not jump down and up again. */
    @Test fun itDoesNotJumpWhenTheNextMessageComes() {
        days(5, "Saptiya da?", "Me: ippo dhaan sapten da"); days(5, "enga iruka", "Me: veetla dhaan da", back = 3_600_000); comes("saptiya"); talk()
        val top = box("Suggested on this phone").top
        rule.work { other.e.chats.send(e.me.value!!.id, "enga iruka da") }
        rule.waitUntil(20_000) { val now = rule.onAllNodes(hasText("Suggested on this phone")).fetchSemanticsNodes(false).firstOrNull()?.boundsInRoot?.top; assertEquals("the row stands still", top, now); rule.onAllNodes(hasText("veetla dhaan da") and SemanticsMatcher("a tag") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Put into the text field" }).fetchSemanticsNodes(false).isNotEmpty() }
    }

    /** A finger lies on the messages: they stay where they are, and the row comes when it is lifted. */
    @Test fun itWaitsWhileAFingerLiesOnTheMessages() {
        rule.work { e.save { it.copy(aiReplies = false) } }; days(5, "Saptiya da?", "Me: ippo dhaan sapten da"); comes("saptiya"); talk()
        val line = rule.see("You are connected."); val top = line.fetchSemanticsNode().boundsInRoot.top; line.performTouchInput { down(center) }
        rule.work { e.save { it.copy(aiReplies = true) }; quiet(); quiet() }; rule.waitForIdle()
        assertFalse("${rule.words()}", "Suggested on this phone" in rule.words()); assertEquals(top, line.fetchSemanticsNode().boundsInRoot.top)
        line.performTouchInput { up() }; rule.see("Suggested on this phone")
    }

    /** Nobody wrote: the chat is opened, and what is always written at this time stands there. */
    @Test fun aHabitStandsThereWhenTheChatIsOpened() { days(6, "Me: lunch ku poren da"); talk(); rule.see("Learned from what you usually write at this time"); rule.shot("offers/habit"); fine() }

    /** A message, a chat and a person take with them what was noted of them. */
    @Test fun whatWasNotedGoesWithTheMessage() {
        val all = (0..6).toList(); fun notes() = rule.work { e.tx { traces(other.id, all) } }
        val g = rule.work { e.chats.send(other.id, "lunch poren") }; val h = rule.work { e.chats.send(other.id, "tea ku poren") }
        fun note(guid: String) = rule.work { e.tx { add(Trace(kind = TraceKind.WROTE, at = e.now(), chat = other.id, message = guid, place = 1)) } }
        note(g); note(h); rule.work { e.chats.delete(listOf(e.dao.message(g)!!), true) }; assertTrue(notes().none { it.message == g })
        rule.work { e.chats.delete(listOf(e.dao.message(h)!!), false); until("it went with the message") { e.tx { traces(other.id, all) }.none { it.message == h } } }
        note("x"); rule.work { e.chats.clear(other.id, false) }; assertTrue(notes().isEmpty())
        note("y"); rule.work { e.chats.remove(other.id) }; assertTrue(notes().isEmpty())
    }

    @Test fun nothingFitsNothingStandsThere() {
        comes("The train to the mountains was late"); talk(); rule.work { quiet() }; rule.mainClock.advanceTimeBy(2_000)
        assertFalse("Suggested on this phone" in rule.words())
    }

    /** On opening it is thought of once: a second time would switch the tags off for a moment, and a touch would be lost. */
    @Test fun onOpeningItIsThoughtOfOnce() {
        days(6, "Me: lunch ku poren da"); val times = java.util.concurrent.atomic.AtomicInteger(); val a = bench.graph.assistant
        a.spot = { times.incrementAndGet(); null }; rule.work { a.places(true) }
        talk(); rule.see("About the suggested words"); rule.work { quiet() }; rule.waitForIdle(); assertEquals(1, times.get())
    }

    @Test fun heldLongItNeverComesAgain() {
        days(6, "Me: lunch ku poren da"); talk(); rule.see("About the suggested words")
        rule.onAllNodes(hasText("lunch ku poren da") and SemanticsMatcher("a tag") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Put into the text field" }).onLast().let { tag ->
            tag.performTouchInput { down(center) }; rule.mainClock.advanceTimeBy(1_000); val held = "Not this one?" in rule.words(); tag.performTouchInput { up() }; rule.waitForIdle()
            assertTrue("while held: $held, then: ${rule.words()}", "Not this one?" in rule.words()) }
         rule.shot("offers/not-this-one"); rule.tap("Do not suggest it"); rule.gone("About the suggested words")
        rule.work { until("kept") { e.tx { traces(other.id, listOf(TraceKind.REFUSED)) }.size == 1 } }
    }

    /** The app is there for a day already, and nothing else was offered today. */
    private fun settled() = rule.work { e.tx { put(Kv("offers", """{"since":${e.now() - 86_400_000L}}""".encodeToByteArray())) } }
    private fun arrives() { settled(); days(6, "Me: reached office da", back = 5 * 3_600_000L) }
    private fun leave() { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.see("Chats") }

    /** The offer stands there by itself, with one's own sentence; "Not now" is an answer, and Android asked nothing. */
    @Test fun theAppOffersPlacesByItself() {
        arrives(); talk(); rule.see("You often write “reached office da” when you arrive"); rule.see("Learned only on this phone"); rule.mainClock.advanceTimeBy(3_000); rule.shot("offers/card"); fine()
        rule.tap("Not now"); rule.gone("Not now"); assertEquals(null, shadowOf(rule.activity).lastRequestedPermission); assertEquals(null, rule.work { e.tx { kv("places") } })
        leave(); talk(); rule.work { quiet() }; assertFalse("Turn on" in rule.words())
    }

    /** It does not come over what somebody writes, and not on the first day with the app. */
    @Test fun itNeverComesWhileSomebodyWrites() {
        days(6, "Me: reached office da", back = 5 * 3_600_000L); talk(); rule.work { quiet() }; assertFalse("just installed", "Turn on" in rule.words()); leave()
        settled(); talk(); rule.write("Message", "I am"); rule.work { quiet() }; rule.waitForIdle(); assertFalse("Turn on" in rule.words())
    }

    @Test fun androidIsAskedForTheRoughPositionAfterTurnOnAndItsNoIsTakenKindly() {
        arrives(); talk(); rule.see("Turn on"); assertEquals(null, shadowOf(rule.activity).lastRequestedPermission); rule.tap("Turn on"); rule.waitForIdle()
        val asked = shadowOf(rule.activity).lastRequestedPermission; assertEquals(listOf(android.Manifest.permission.ACCESS_COARSE_LOCATION), asked.requestedPermissions.toList())
        rule.runOnUiThread { rule.activity.onRequestPermissionsResult(asked.requestCode, asked.requestedPermissions, intArrayOf(android.content.pm.PackageManager.PERMISSION_DENIED)) }
        rule.see("time and order still count"); rule.see("Open settings"); rule.shot("offers/refused"); rule.gone("Turn on"); rule.work { until("kept") { e.tx { kv("places") }?.decodeToString() == "no" } }
    }

    /** From the row's own sign one comes to the page of what was learned. */
    @Test fun theRowLeadsToItsPage() { days(6, "Me: lunch ku poren da"); talk(); rule.see("Learned from what you usually write at this time"); rule.tap("About the suggested words"); rule.see("Suggest words") }

    @Test fun thePageShowsWhatWasLearnedAndForgetsIt() {
        days(6, "Me: lunch ku poren da"); days(6, "Me: Any updates?", back = 5 * 3_600_000L)
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Learned) }; rule.see("on 6 days"); rule.see("CONTACT"); rule.shot("offers/page"); fine()
        rule.tap("Do not suggest “Any updates?”"); rule.gone("Any updates?"); rule.see("lunch ku poren da")
        rule.tap("Forget everything"); rule.see("Your messages stay"); rule.shot("offers/forget"); rule.tap("Forget"); rule.see("Nothing learned yet"); rule.shot("offers/page-empty")
        assertEquals("the messages stay", 12, rule.work { e.tx { spoken(other.id, 100) } }.size)
    }

    private fun looks(name: String) {
        Global.putFloat(bench.contentResolver, Global.ANIMATOR_DURATION_SCALE, 0f) // whoever wants no movement has the same row
        days(5, "Saptiya da?", "Me: ippo dhaan sapten da machan, nee"); days(3, "saptiya", "Me: innum illa da", back = 1_800_000); days(2, "saptiya da", "Me: apram dhaan sapdanum", back = 3_600_000); comes("saptiya da"); talk()
        rule.see("Suggested on this phone"); fine(); rule.shot("offers/row-$name-day"); night(); rule.shot("offers/row-$name-night")
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Learned) }; rule.see("Suggest words"); fine(); rule.shot("offers/page-$name-night")
    }
    @Test fun looksOnAPhone() = looks("phone")
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun looksOnTheNarrowestPhone() = looks("narrow")
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun looksWithTheLargestLetters() = looks("large")
    @Config(qualifiers = "w740dp-h360dp-land-xhdpi") @Test fun looksLying() = looks("lying")
    @Config(qualifiers = "w1000dp-h700dp-land-mdpi") @Test fun looksOnATablet() = looks("tablet")

    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun theCardWithTheLargestLetters() {
        arrives(); talk(); rule.see("Turn on"); rule.mainClock.advanceTimeBy(3_000); fine(); rule.shot("offers/card-large"); night(); rule.shot("offers/card-large-night")
    }
}
