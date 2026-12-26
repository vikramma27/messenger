package app.relay

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import app.relay.core.Message
import app.relay.core.MessageKind
import app.relay.core.Notice
import app.relay.core.json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** When a message goes, the page closes up softly: first its cloth, then all rows over the gap glide down together, without a jump and never back. */
class ChatGapTest : FilmBench() {
    /** Bubbles swing on their thread, so the places are read at lines that do not: "mark 1" to "mark 12" above, "mark 0" below what is deleted. */
    private fun page(moving: Boolean = true, newDay: Boolean = false, below: Boolean = true) {
        rule.work {
            val now = System.currentTimeMillis(); var n = 0
            suspend fun line(i: Int, at: Long) = e.tx { add(Message(guid = "mark-$i", chat = other.id, sender = other.id, mine = false, at = at, kind = MessageKind.NOTICE, body = "", extra = json.encodeToString(Notice.serializer(), Notice("title", listOf(other.id), "mark $i.")))) }
            suspend fun says(guid: String, text: String, at: Long) = e.tx { add(Message(guid = guid, chat = other.id, sender = e.me.value!!.id, mine = true, at = at, kind = MessageKind.TEXT, body = text)) }
            val old = if (newDay) now - 86_400_000L else now - 60_000
            e.tx { latest(other.id, 9).forEach { update(it.message.copy(at = old - 5_000)) } } // the line that says "You are connected" is the oldest
            for (i in 12 downTo 1) { says("old-$i", "an old one, number $i", old + n++ * 1_000); line(i, old + n++ * 1_000) }
            says("long", (1..8).joinToString(" ") { "The long one that takes many lines." }, now - 9_000)
            says("next", (1..5).joinToString(" ") { "The second one beside it." }, now - 8_000)
            if (below) { line(0, now - 7_000); says("last", "The big one comes last", now - 6_000) }
        }
        rule.work { e.save { it.copy(theme = app.relay.core.Theme.LIGHT) } }
        if (moving) { android.provider.Settings.Global.putFloat(bench.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f); rule.activityRule.scenario.recreate(); rule.waitForIdle() }
        rule.runOnUiThread { rule.activity.nav!!.talk(other.id) }; rule.see("mark 1.", 30); rule.waitForIdle()
        rule.mainClock.autoAdvance = false; frames(400)
    }
    private fun rests() { rule.mainClock.autoAdvance = true; rule.waitForIdle() }
    /** Only what is on the page: the list keeps rows that went out at the top for a while, where they were last. */
    private fun lines(): Map<Int, Float> = rule.onNode(hasContentDescription("Messages")).fetchSemanticsNode().boundsInRoot.top.let { top -> rule.onAllNodes(hasText("mark ", substring = true)).fetchSemanticsNodes(false).associate { x ->
        Regex("mark (\\d+)\\.").find(x.config[androidx.compose.ui.semantics.SemanticsProperties.Text].first().text)!!.groupValues[1].toInt() to x.positionInRoot.y }.filterValues { it >= top } }
    /** The places of all lines, frame by frame. */
    private fun watch(ms: Int, real: Long = 12): List<Map<Int, Float>> = buildList { add(lines()); repeat(ms / 16) { frames(16, real); add(lines()) } }
    private fun forMe(vararg what: String) {
        fun message(t: String) = rule.onAllNodes(hasContentDescription(t, substring = true)).onFirst()
        message(what[0]).performTouchInput { down(center) }; frames(560); rule.onRoot().performTouchInput { up() }; frames(700)
        if (what.size > 1) { rule.onNode(hasText("Select")).performClick(); frames(700); what.drop(1).forEach { message(it).performTouchInput { down(center); up() }; frames(120) }; rule.onNode(hasContentDescription("Delete")).performClick() } else rule.onNode(hasText("Delete")).performClick()
        frames(1_100); rule.onNode(hasText("Delete for me")).performClick()
    }

    /** [way]: what [watch] saw, from the moment of the yes. */
    private fun glides(way: List<Map<Int, Float>>, below: Boolean = true) {
        val y = way.map { it.getValue(1) }; val gap = y.last() - y.first(); val steps = y.zipWithNext { a, b -> b - a }
        val told = "the line above, frame by frame: ${y.map { it.toInt() }}"
        assertTrue("it closed up. $told", gap > 200)
        assertTrue("never back. $told", steps.all { it > -2f })
        assertTrue("no step larger than a quarter of the gap of $gap. $told", steps.max() < gap / 4)
        val moving = y.indices.filter { y[it] - y.first() > gap * 0.03f && y.last() - y[it] > gap * 0.03f }
        assertTrue("it takes its time: ${moving.size} frames. $told", moving.size in 7..22)
        assertTrue("first the cloth, then the gap. $told", moving.first() * 16 >= 380)
        // all rows over the gap go together, also those that come in from above: nobody is covered
        val far = HashMap<Int, Float>()
        way.forEachIndexed { k, at -> for ((i, v) in at) if (i > 1) { val d = at.getValue(1) - v; assertEquals("mark $i keeps its distance, frame $k. $told", far.getOrPut(i) { way.last()[i]?.let { l -> way.last().getValue(1) - l } ?: d }, d, 2.5f) } }
        if (below) way.forEachIndexed { k, at -> assertEquals("what is below stays, frame $k", way.first().getValue(0), at.getValue(0), 2.5f) }
    }

    @Test fun takenBackForEverybodyThePageGlidesTogether() {
        page(); rule.work { e.chats.delete(listOf(e.tx { message("long") }!!), true) }; glides(watch(1_500)); assertTrue(there("Message deleted")); rests()
    }
    @Test fun severalTakenBackAtOnceGlideTogether() {
        page(); rule.work { e.chats.delete(listOf("long", "next").map { g -> e.tx { message(g) }!! }, true) }; glides(watch(1_500)); rests()
    }
    @Test fun deletedForMeTheWholeRowClosesSoftly() { page(); forMe("The long one"); glides(watch(1_500)); assertTrue(!there("The long one")); rests() }
    @Test fun severalDeletedForMeCloseSoftly() { page(); forMe("The long one", "The second one"); glides(watch(1_500)); assertTrue(!there("The second one")); rests() }
    @Test fun theNewestDeletedForMeClosesSoftly() { page(below = false); forMe("The second one"); glides(watch(1_500), below = false); rests() }
    @Test fun theFirstOfADayDeletedForMeLeavesItsDayToTheNextWithoutAJump() { page(newDay = true); forMe("The long one"); glides(watch(1_500)); rests() }

    @Test fun broughtBackWhileTheGapClosesEverythingStandsAsBefore() {
        page(); val was = lines(); forMe("The long one"); waits("Undo is offered") { there("Undo") }; waits("the gap closes") { lines().getValue(1) > was.getValue(1) + 60 }
        rule.onNode(hasText("Undo")).performClick(); waits("it is back") { there("The long one") }; frames(1_500)
        val now = lines(); assertTrue(was.size > 3); for ((i, y) in was) assertEquals("mark $i", y, now.getValue(i), 2.5f); rests()
    }

    @Test fun withoutMovementItIsClosedAtOnce() {
        page(moving = false); val was = lines().getValue(1); rule.work { e.chats.delete(listOf(e.tx { message("long") }!!), true) }
        val y = watch(800).map { it.getValue(1) }; assertTrue("it closed up", y.last() - was > 200)
        assertEquals("in one step: ${y.map { it.toInt() }}", 1, (listOf(was) + y).zipWithNext { a, b -> b - a }.count { it > 1f }); rests()
    }
}
