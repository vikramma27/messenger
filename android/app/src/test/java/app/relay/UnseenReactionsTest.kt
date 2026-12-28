package app.relay

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onLast
import androidx.lifecycle.Lifecycle
import app.relay.core.Kv
import app.relay.core.Reaction
import app.relay.core.Theme
import app.relay.core.Unseen
import app.relay.core.until
import app.relay.ui.Echoes
import app.relay.ui.ONE_BY_ONE
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.annotation.Config

/** What was reacted to one's messages while nobody looked has its moment as soon as somebody does: once, one after the other, and nobody is torn away from what he reads. */
class UnseenReactionsTest : FilmBench() {
    private val shown = CopyOnWriteArrayList<List<Unseen>>()
    private val signs get() = shown.map { s -> s.map { it.emoji } }
    @Before fun looksOn() { Echoes.looksOn = { shown += it } }
    @After fun off() { Echoes.looksOn = null; rule.mainClock.autoAdvance = true }

    private suspend fun mine(text: String): String { val g = e.chats.send(other.id, text); until("over there") { other.e.dao.message(g) != null }; return g }
    private suspend fun reacts(guid: String, emoji: String?) { other.e.chats.react(other.e.dao.message(guid)!!, emoji) }
    private suspend fun waits(n: Int) = until("$n wait") { e.chats.unseen(other.id).first().size == n }
    /** As if it had come long ago: only this phone knows of the message. */
    private fun felt(guid: String, emoji: String, at: Long = System.currentTimeMillis()) = rule.work { e.tx { put(Reaction(guid, other.id, emoji, at)); put(Kv("felt/${other.id}/$guid/${other.id}", at.toString().encodeToByteArray())) } }
    private fun begin(dark: Boolean = false, moving: Boolean = true) {
        filled(); rule.work { e.save { it.copy(theme = if (dark) Theme.DARK else Theme.LIGHT) } }
        if (moving) { android.provider.Settings.Global.putFloat(bench.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f); rule.activityRule.scenario.recreate(); rule.waitForIdle() }
        rule.work { e.chats.read(other.id) }; rule.mainClock.autoAdvance = false
    }
    private fun talk() { rule.runOnUiThread { rule.activity.nav!!.talk(other.id) }; waits("the chat is there") { there("The big one") } }
    private fun home() { rule.runOnUiThread { rule.activity.nav!!.home() }; waits("the list is there") { !there("Attach") && there("Chats") } }
    private fun never(what: String, ms: Int = 2_400) { val n = shown.size; frames(ms); assertEquals(what, n, shown.size) }

    @Test fun oneAfterTheOtherAndNeverAgain() {
        begin(); rule.work { val one = mine("One of mine"); val two = mine("Another of mine"); reacts(two, "👍"); waits(1); reacts(one, "😂"); waits(2) }
        assertTrue("nobody has looked yet", shown.isEmpty())
        talk(); waits("both have their moment") { shown.size == 2 }
        assertEquals("one by one, in the order in which they came", listOf(listOf("👍"), listOf("😂")), signs)
        frames(1_500); home(); talk(); never("once, and never again")
        assertTrue(rule.work { e.chats.unseen(other.id).first() }.isEmpty())
    }

    @Test fun afterAnotherStartOfTheApp() {
        begin(); rule.work { reacts(mine("One of mine"), "🎉"); waits(1) }
        rule.mainClock.autoAdvance = true; rule.activityRule.scenario.recreate(); rule.waitForIdle(); rule.mainClock.autoAdvance = false
        assertTrue(shown.isEmpty()); talk(); waits("it was not forgotten") { signs == listOf(listOf("🎉")) }
    }

    @Test fun whatIsLeftAfterSomeComesTogether() {
        begin(); val all = listOf("👍", "😂", "🎉", "😮", "🙏", "👏", "🔥", "😢")
        rule.work { val g = all.indices.map { mine("Mine, number $it") }; g.forEachIndexed { i, x -> reacts(x, all[i]); waits(i + 1) } }
        talk(); waits("all of them") { shown.sumOf { it.size } == all.size }
        assertEquals(List(ONE_BY_ONE) { 1 } + (all.size - ONE_BY_ONE), shown.map { it.size }); assertEquals(all, signs.flatten())
    }

    @Test fun takenBackChangedAndDeletedBefore() {
        begin(); rule.work {
            val one = mine("One of mine"); val two = mine("Another of mine"); val three = mine("A third one")
            reacts(one, "👍"); reacts(two, "😂"); reacts(three, "🙏"); waits(3)
            reacts(one, null); waits(2); reacts(two, "😮"); until("changed") { e.chats.unseen(other.id).first().any { it.emoji == "😮" } }
            e.chats.delete(listOf(e.dao.message(three)!!), everywhere = true); waits(1)
        }
        talk(); waits("only the last word of it") { shown.isNotEmpty() }; never("and nothing else"); assertEquals(listOf(listOf("😮")), signs)
    }

    /** Out of sight, and nothing is unread: the page goes there by itself and comes back to the newest. */
    @Test fun thePageGoesThereAndComesBack() {
        old(); begin(); felt("old-12-1", "👍")
        talk(); waits("it is shown") { shown.size == 1 }; assertTrue("its message is in sight", there("Then we go over the hill"))
        captureEcho("tour"); waits("and the newest is there again") { there("The big one") }
        assertFalse("no sign is left", there("you have not seen")); never("once")
    }

    /** Somebody with unread messages stays with them. A small sign tells of it, and leads there. */
    @Test fun nobodyIsTakenAwayFromTheUnread() {
        old(); begin(); felt("old-12-1", "👍"); felt("old-15-1", "😂")
        rule.work { other.e.chats.send(me, "And bring your boots"); until("unread") { (e.dao.chat(other.id)?.unread ?: 0) > 0 } }
        talk(); waits("the sign") { there("2 reactions you have not seen") }; never("nothing is played out of sight")
        assertTrue("the page stays where it is", there("And bring your boots"))
        captureEcho("sign")
        val go = rule.onAllNodes(hasContentDescription("you have not seen", substring = true)).onLast().fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        rule.runOnUiThread { go() }; waits("it has its moment when its message comes into sight") { shown.isNotEmpty() }
        assertEquals("the one that came first", listOf("👍"), signs[0]); frames(1_600); assertFalse("the page does not run back by itself", there("And bring your boots"))
    }

    /** The chat is open, but the phone is locked: that is not seen. */
    @Test fun behindTheLockItIsNotSeen() {
        begin(); val one = rule.work { mine("One of mine") }; talk(); frames(400)
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.work { reacts(one, "👍"); waits(1) }; assertTrue("nobody sees it", shown.isEmpty())
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED); waits("it is played when the page is there again") { signs == listOf(listOf("👍")) }
        rule.work { reacts(one, "🎉") }; waits("before one's eyes it comes at once") { shown.size == 2 }; never("once")
    }

    @Test fun withoutMovementItIsOnlyLit() {
        begin(moving = false); rule.work { val one = mine("One of mine"); val two = mine("Another of mine"); reacts(one, "👍"); reacts(two, "😂"); waits(2) }
        talk(); waits("both at once, calmly") { shown.sumOf { it.size } == 2 }; assertEquals("in one", 1, shown.size)
    }

    /** While the list of chats is open, the row of that chat has a moment of its own; it counts as not seen. A hidden chat says nothing. */
    @Test fun atTheRowOfItsChat() {
        begin(); val one = rule.work { mine("One of mine") }; frames(300)
        rule.work { reacts(one, "👍") }; waits("it hangs beside the face") { there("New reaction 👍") }; frames(500); captureEcho("row")
        waits("and goes") { !there("New reaction") }; assertTrue("the chat still has it", shown.isEmpty()); rule.work { waits(1) }
        rule.work { e.tx { put(chat(other.id)!!.copy(locked = true)) }; reacts(one, "🎉"); until("changed") { e.chats.unseen(other.id).first().singleOrNull()?.emoji == "🎉" } }
        repeat(60) { frames(32); assertFalse("a hidden chat", there("New reaction")) }
    }

    private var look = "day"
    private fun captureEcho(name: String) = com.github.takahirom.roborazzi.captureScreenRoboImage("build/shots/unseen-$name-$look.png")
    private fun looks(name: String, dark: Boolean) {
        look = "$name-${side(dark)}"; old(); begin(dark); felt("old-12-1", "👍")
        rule.work { other.e.chats.send(me, "And bring your boots"); until("unread") { (e.dao.chat(other.id)?.unread ?: 0) > 0 } }
        frames(200); rule.work { reacts(mine("For the row"), "😂") }; waits("beside the face") { there("New reaction") }; frames(500); captureEcho("row")
        talk(); waits("the sign") { there("not seen") }; frames(200); captureEcho("sign")
        assertEquals("nothing is broken by it", emptyList<String>(), rule.stumbles())
        home(); val all = listOf("👍", "😂", "🎉", "😮", "🙏", "👏", "🔥", "❤️", "😢", "👍", "😂", "🎉")
        rule.work { e.chats.read(other.id); e.tx { kvStarting("felt/").forEach { dropKv(it.k) } } }; shown.clear()
        rule.work { all.forEachIndexed { i, x -> val g = e.chats.send(other.id, "Mine, number $i"); e.tx { put(Reaction(g, other.id, x, 1L + i)); put(Kv("felt/${other.id}/$g/${other.id}", "${1L + i}".encodeToByteArray())) } } }
        rule.runOnUiThread { rule.activity.nav!!.talk(other.id) }; waits("the rest together") { shown.any { it.size > 1 } }
        var t = 0; for (m in listOf(200, 500, 900, 1_600)) { frames(m - t); t = m; captureEcho("together-$m") }
    }
    @Test fun byDay() = looks("plain", false)
    @Test fun byNight() = looks("plain", true)
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun onTheNarrowestWithTheLargestText() = looks("small-large", false)
    @Config(qualifiers = "w1000dp-h700dp-xhdpi") @Test fun onATablet() = looks("tablet", true)
}
