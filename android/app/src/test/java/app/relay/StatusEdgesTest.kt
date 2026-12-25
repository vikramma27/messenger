package app.relay

import android.graphics.Bitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import app.relay.core.FileKind
import app.relay.core.FileState
import app.relay.core.Media
import app.relay.core.Phone
import app.relay.core.Quote
import app.relay.core.Refused
import app.relay.core.Relay
import app.relay.core.Story
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.json
import app.relay.core.until
import app.relay.ui.Page
import app.relay.ui.StatusWho
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Looking at the statuses of others at its edges: several people, muted ones, parts that go or do not come, answers begun, a screen reader. */
@RunWith(RobolectricTestRunner::class)
class StatusEdgesTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val bench get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = bench.phone.e
    private val me get() = e.me.value!!.id
    private lateinit var relay: Relay
    private lateinit var other: Phone
    private val more = ArrayList<Phone>()

    @Before fun setUp() {
        relay = Relay()
        other = rule.work { relay.join("Contact", "contact_one") }
        rule.work { e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) }; befriend(bench.phone, other) }
        rule.see("Chats")
    }
    @After fun tearDown() { more.forEach { it.close() }; other.close(); bench.phone.close(); relay.close() }

    private fun person(name: String, handle: String) = rule.work { relay.join(name, handle).also { befriend(bench.phone, it) } }.also { more += it }
    private suspend fun stories(who: String): List<Story> = e.dao.storiesFlow(who, 0).first()
    private fun posts(o: Phone, vararg words: String) = rule.work {
        for (w in words) { o.e.chats.postStory(w, 0, null, 24, emptySet()); delay(20) }
        until("the status is here") { stories(o.id).size == words.size }
    }
    private fun look(who: String) { rule.runOnUiThread { rule.activity.nav!!.go(Page.Status(who)) }; rule.waitForIdle() }

    /** The picture of the part: what a screen reader taps to go on. */
    private fun picture(): SemanticsNodeInteraction {
        val m = SemanticsMatcher("goes to the next part") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Next" }
        rule.waitUntil(20_000) { rule.onAllNodes(m).fetchSemanticsNodes(false).isNotEmpty() }
        return rule.onAllNodes(m).onFirst()
    }
    private fun next() { picture().performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }

    /** Who was just looked at moves down in the list. The next one must be the next one all the same, and nobody comes twice. */
    @Test fun thePeopleFollowOneAnotherInTheOrderOfTheBeginning() {
        val host = person("Host", "host_one"); val guest = person("Guest", "guest_one")
        posts(guest, "Of the guest"); posts(host, "Of the host"); posts(other, "Of the contact")
        look(other.id)
        rule.see("Of the contact")
        rule.work { until("seen") { stories(other.id).single().seen } }
        next(); rule.see("Of the host")
        rule.work { until("seen") { stories(host.id).single().seen } }
        next(); rule.see("Of the guest")
        next()
        rule.see("Chats") // after the last one the page closes
        rule.gone("Of the guest")
    }

    @Test fun aMutedPersonsStatusOpensWithNameAndAnswerAndEndsThere() {
        val host = person("Host", "host_one")
        posts(host, "Of the host"); posts(other, "Of the contact")
        rule.work { e.chats.changeContact(other.id) { it.copy(hideStory = true) } }
        look(other.id)
        rule.see("Of the contact")
        rule.see("Reply to Contact")
        rule.shot("status-edge-muted")
        next()
        rule.see("Chats")
        assertFalse("nobody else's opens instead", "Of the host" in rule.words())
    }

    @Test fun aPartDeletedBeforeTheOneInSightLeavesItThere() {
        posts(other, "First part", "Second part", "Third part")
        look(other.id)
        rule.see("First part"); next(); rule.see("Second part")
        rule.work { other.e.chats.deleteStory(other.e.dao.storiesFlow(other.id, 0).first().first()); until("gone here too") { stories(other.id).size == 2 } }
        rule.waitForIdle()
        rule.see("Second part")
        assertFalse("nothing was jumped over", rule.work { stories(other.id).last().seen })
        next(); rule.see("Third part")
    }

    /** They took this person out of their contacts, or the phone is full: the words of the answer stand in the field again. */
    @Test fun anAnswerThatCannotGoKeepsItsWords() {
        posts(other, "First part")
        look(other.id)
        rule.see("First part")
        rule.onAllNodes(hasSetTextAction()).onLast().performTextReplacement("See you there at eight")
        rule.work { e.tx { put(contact(other.id)!!.copy(bond = app.relay.core.Bond.STRANGER)) } }
        rule.tap("Send")
        rule.holds("the words are back") { "[See you there at eight]" in rule.words() }
        assertTrue("nothing was sent", rule.work { e.dao.latest(other.id, 10).none { it.message.body == "See you there at eight" } })
    }

    /** The answer quotes the part it was begun at, however long the person thinks before the first letter. */
    @Test fun thePartWaitsWhileAnAnswerIsBegun() {
        posts(other, "First part", "Second part")
        look(other.id)
        rule.see("First part")
        rule.onAllNodes(hasSetTextAction()).onLast().performClick()
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(20_000); rule.waitForIdle()
        rule.see("First part")
        rule.onAllNodes(hasSetTextAction()).onLast().performTextReplacement("Lovely")
        rule.mainClock.advanceTimeBy(20_000); rule.waitForIdle()
        rule.tap("Send")
        rule.work { until("the answer") { other.text(me).any { it.body == "Lovely" } } }
        assertTrue("it quotes the first", "First part" in json.decodeFromString(Quote.serializer(), other.text(me).first { it.body == "Lovely" }.reply).text)
        rule.see("Second part", 60) // sent: the status goes on
    }

    @Test fun aPictureThatDoesNotComeIsSaidAndNotCountedAsSeen() {
        rule.work {
            e.save { it.copy(autoWifi = emptySet(), autoMobile = emptySet()) }
            val pic = other.e.media.prepare(FileKind.IMAGE, "image/jpeg", width = 64, height = 48) { Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF2E6F95.toInt()) }.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            other.e.chats.postStory("By the sea", 0, pic, 24, emptySet())
            until("it is here, without its picture") { stories(other.id).singleOrNull()?.let { s -> e.dao.files(s.guid).singleOrNull()?.state == FileState.REMOTE } == true }
        }
        relay.down()
        look(other.id)
        rule.see("This part could not be loaded.", 60)
        rule.shot("status-edge-not-loaded")
        assertFalse("not seen", rule.work { stories(other.id).single().seen })
        relay.up()
        rule.tap("Try again")
        rule.see("Status photo, part 1 of 1, By the sea", 60) // also what a screen reader says
        rule.work { until("now it is seen") { stories(other.id).single().seen } }
    }

    @Test fun twoQuickTapsOnTheHeartAreOneReaction() {
        posts(other, "Morning")
        look(other.id)
        val tap = rule.see("React with a heart").fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        rule.runOnUiThread { tap(); tap() }
        rule.see("Take back the heart")
        rule.work { until("it arrives") { other.text(me).any { it.body == "❤️" } } }
        val words = rule.work { e.chats.send(other.id, "After it").let { until("and what comes after") { other.text(me).any { it.body == "After it" } } }; other.text(me) }
        assertEquals("one", 1, words.count { it.body == "❤️" && !it.deleted })
        assertEquals("one here too", 1, bench.phone.text(other.id).count { it.body == "❤️" && !it.deleted })
    }

    /** The heart is on its way and the page has not looked again yet: another tap finds it given, and gives no second one. */
    @Test fun aTapBeforeThePageHasLookedAgainGivesNoSecondHeart() {
        posts(other, "Morning")
        look(other.id)
        val heart = rule.see("React with a heart").fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        fun rest() = repeat(20) { Thread.sleep(25); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle() }
        rule.mainClock.autoAdvance = false // the page stands as it was drawn, while the heart goes
        rule.runOnUiThread { heart() }
        val end = System.currentTimeMillis() + 20_000
        while (e.dao.latest(other.id, 10).none { it.message.body == "❤️" } && System.currentTimeMillis() < end) rest()
        rest()
        rule.runOnUiThread { heart() }
        rest()
        rule.mainClock.autoAdvance = true
        rule.see("Take back the heart")
        val words = rule.work { e.chats.send(other.id, "After it").let { until("what comes after") { other.text(me).any { it.body == "After it" } } }; other.text(me) }
        assertEquals("one", 1, words.count { it.body == "❤️" && !it.deleted })
    }

    /** The heart is on its way and the page has not looked again yet: another tap finds it given, and gives no second one. */
    @Test fun aTapBeforeThePageHasLookedAgainGivesNoSecondHeart() {
        posts(other, "Morning")
        look(other.id)
        val heart = rule.see("React with a heart").fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        fun rest() = repeat(20) { Thread.sleep(25); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle() }
        rule.mainClock.autoAdvance = false // the page stands as it was drawn, while the heart goes
        rule.runOnUiThread { heart() }
        val end = System.currentTimeMillis() + 20_000
        while (e.dao.latest(other.id, 10).none { it.message.body == "❤️" } && System.currentTimeMillis() < end) rest()
        rest()
        rule.runOnUiThread { heart() }
        rest()
        rule.mainClock.autoAdvance = true
        rule.see("Take back the heart")
        val words = rule.work { e.chats.send(other.id, "After it").let { until("what comes after") { other.text(me).any { it.body == "After it" } } }; other.text(me) }
        assertEquals("one", 1, words.count { it.body == "❤️" && !it.deleted })
    }

    private fun share() = rule.onAllNodes(hasText("Share") and SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)).onLast()
    private fun canShare() = share().fetchSemanticsNode().config.getOrNull(SemanticsProperties.Disabled) == null
    private fun only(vararg who: String) = rule.work { e.tx { StatusWho.write(this, StatusWho.Choice(StatusWho.ONLY, who.toSet())) } }

    /** The phone is busy and "Who sees my status" has not been read yet: nothing can go, for it could reach somebody it is hidden from. */
    @Test fun shareWaitsUntilItIsKnownWhoMaySeeIt() {
        val host = person("Host", "host_one")
        only(other.id)
        val held = CountDownLatch(1); val go = CountDownLatch(1)
        val busy = thread { runBlocking { e.tx { held.countDown(); go.await(60, TimeUnit.SECONDS) } } }
        try {
            assertTrue(held.await(20, TimeUnit.SECONDS))
            rule.runOnUiThread { rule.activity.nav!!.go(Page.NewStatus(false)) }
            rule.write("Words of your status", "For one person")
            assertFalse("not before it is known", canShare())
        } finally { go.countDown(); busy.join() }
        rule.waitUntil(20_000) { rule.waitForIdle(); canShare() }
        rule.see("1 of 2")
        rule.tap("Share")
        rule.work { until("the chosen one has it") { other.e.dao.storiesFlow(me, 0).first().any { it.text == "For one person" } } }
        rule.work { e.chats.send(host.id, "After it"); until("what comes after it is there") { host.text(me).any { it.body == "After it" } } }
        assertTrue("the other one never", rule.work { host.e.dao.storiesFlow(me, 0).first() }.isEmpty())
    }

    /** Somebody becomes a contact while a status "only for these" is being written. */
    @Test fun aNewContactDoesNotSeeAStatusMeantForOthers() {
        only(other.id)
        rule.runOnUiThread { rule.activity.nav!!.go(Page.NewStatus(false)) }
        rule.write("Words of your status", "Between us")
        rule.waitUntil(20_000) { rule.waitForIdle(); canShare() }
        val host = person("Host", "host_one")
        rule.see("1 of 2")
        rule.tap("Share")
        rule.work { until("the chosen one has it") { other.e.dao.storiesFlow(me, 0).first().any { it.text == "Between us" } } }
        rule.work { e.chats.send(host.id, "After it"); until("what comes after it is there") { host.text(me).any { it.body == "After it" } } }
        assertTrue("the new contact never", rule.work { host.e.dao.storiesFlow(me, 0).first() }.isEmpty())
    }

    /** On the status place: a part the service refused is sent again by a tap, and one that is still being made can be stopped. Both did nothing once. */
    @Test fun aPartThatDidNotGoIsSentAgainAndOneBeingMadeIsStopped() {
        rule.work { e.chats.postStory("My part", 0, null, 24, emptySet()) }
        val mine = rule.work { stories(me).single().guid }
        rule.tap("Status")
        e.media.refused.value = mapOf("story:$mine" to Media.Refusal(-1, Refused(413, "too_large")))
        rule.see("Tap it to send it again")
        rule.onAllNodes(SemanticsMatcher("sends it again") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Send again" }).onFirst().performClick()
        rule.waitUntil(10_000) { rule.waitForIdle(); e.media.refused.value.isEmpty() }
        rule.gone("A part did not reach the others. Tap it to send it again.")

        var stopped = false
        e.media.postMaking(listOf(Media.Piece("A long video") { share -> share(0.4f); try { awaitCancellation() } finally { stopped = true } }), 24, emptySet())
        rule.see("Being sent, 40%")
        rule.shot("status-edge-making")
        rule.tap("Stop sending")
        rule.waitUntil(10_000) { rule.waitForIdle(); stopped && e.media.posting.value.isEmpty() }
        assertEquals("only the part from before", 1, rule.work { stories(me).size })
    }

    @Test fun aScreenReaderGoesBackAndForth() {
        posts(other, "First part", "Second part")
        look(other.id)
        rule.see("First part")
        fun act(name: String) { val a = picture().fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label == name }; rule.runOnUiThread { a.action() }; rule.waitForIdle() }
        act("Next"); rule.see("Second part")
        act("Previous"); rule.see("First part")
    }

    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f)
    @Test fun sevenHundredLettersCanBeReadToTheEndOnASmallPhone() {
        val long = "The lamp stands by the window. ".repeat(23).take(690) + " The end."
        posts(other, long.take(700))
        look(other.id)
        val n = rule.see("The lamp stands")
        val range = n.fetchSemanticsNode().config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)!!
        assertTrue("longer than the page", range.maxValue() > 0f)
        n.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 100_000f) }
        rule.waitUntil(10_000) { rule.waitForIdle(); range.value() == range.maxValue() }
        rule.shot("status-edge-long")
    }
}
