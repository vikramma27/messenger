package app.relay

import android.provider.Settings.Global
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import app.relay.core.until
import com.github.takahirom.roborazzi.captureScreenRoboImage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config

/** The film of a chat must never stand in the way: what is touched, taken back, turned or gone in the middle of a movement. */
class ChatFilmEdgesTest : FilmBench() {
    private fun byHand() { rule.mainClock.autoAdvance = false }
    /** Everything comes to rest: with the clock running by itself, this never returns while anything asks for frames. */
    private fun rests() { rule.mainClock.autoAdvance = true; rule.waitForIdle() }
    private fun send(t: String) { rule.onNode(hasSetTextAction()).performTextReplacement(t); frames(32); rule.onNode(hasContentDescription("Send")).performClick() }
    private fun times(text: String) = rule.onAllNodes(hasContentDescription(text, substring = true)).fetchSemanticsNodes(false).size
    private fun lift(text: String) { hold(text).performTouchInput { down(center) }; frames(560) }
    private fun letGo() { rule.onRoot().performTouchInput { up() } }
    private val room get() = there("More reactions")
    private fun back() = rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }

    // ---- sending and arriving

    @Test fun wordsCanBeWrittenWhileTheLastOnesFly() {
        filled(); open(false); byHand()
        send("one flies"); frames(80)
        rule.onNode(hasSetTextAction()).performTextInput("two is written")
        frames(32); assertTrue("the field takes letters at once", there("two is written"))
        rests(); assertEquals(1, times("one flies"))
    }
    @Test fun threeSentQuicklyAllLand() {
        filled(); open(false); byHand()
        send("first of three"); frames(48); send("second of three"); frames(48); send("third of three")
        waits("all are there") { times("of three") == 3 }; frames(2_000); rests()
        val y = listOf("first of", "second of", "third of").map { hold(it).fetchSemanticsNode().boundsInRoot.top }
        assertEquals("in their order", y.sorted(), y)
    }
    /** Keeps the engine busy until the answer is called: the message is not written so long. */
    private fun busy(last: app.relay.core.Tx.() -> Unit = {}): () -> Unit {
        val began = java.util.concurrent.CountDownLatch(1); val go = java.util.concurrent.CountDownLatch(1)
        kotlin.concurrent.thread { kotlinx.coroutines.runBlocking { e.tx { began.countDown(); go.await(60, java.util.concurrent.TimeUnit.SECONDS); last() } } }
        assertTrue(began.await(10, java.util.concurrent.TimeUnit.SECONDS)); return { go.countDown() }
    }
    @Test fun onABusyPhoneTheWordsFlyInTheirOwnSizeAndWait() {
        filled(); open(false); byHand(); rule.onNode(hasSetTextAction()).performTextReplacement("Short"); frames(32)
        fun edge() = look().let { b -> (40..84 step 4).map { android.graphics.Color.luminance(b.getPixel(1, b.height * it / 100)) } }
        val still = edge(); val go = busy(); rule.onNode(hasContentDescription("Send")).performClick()
        for (k in 1..6) { frames(80); captureScreenRoboImage("build/shots/film/1-busy-${k * 80}.png"); still.zip(edge()).forEach { (x, y) -> assertEquals("only the words are in the air, not a cloth over the whole page ($k)", x, y, 0.03f) } }
        frames(3_000); assertEquals("not written yet", 0, times("Short"))
        fun dark() = look().let { b -> val p = IntArray(b.width * b.height); b.getPixels(p, 0, b.width, 0, 0, b.width, b.height); p.count { android.graphics.Color.luminance(it) < 0.05f } }
        val waiting = dark(); go()
        for (k in 1..32) { frames(16, 24); val d = dark(); assertTrue("the words are seen in every frame, also while the message takes over ($k): $d of $waiting", d > waiting * 0.94f) }
        waits("it is there") { times("Short") > 0 }; frames(2_000); rests()
    }
    /** While it is on, this phone cannot write a message down, as when its memory is full. */
    private fun full(on: Boolean) = e.db.openHelper.writableDatabase.execSQL(if (on) "CREATE TRIGGER full BEFORE INSERT ON Message WHEN NEW.mine = 1 BEGIN SELECT RAISE(ABORT, 'full'); END" else "DROP TRIGGER full")
    private fun written(text: String) = rule.work { e.tx { latest(other.id, 40) }.count { it.message.body == text } }
    private fun field(text: String) = rule.onAllNodes(hasSetTextAction() and hasText(text, substring = true)).fetchSemanticsNodes(false).isNotEmpty()
    @Test fun wordsThatCannotBeWrittenDownFallBackIntoTheField() {
        filled(); open(false); byHand(); full(true); send("not on this phone"); frames(160)
        waits("they are in the field again") { field("not on this phone") }; frames(1_000); assertEquals(0, written("not on this phone")); assertTrue(field("not on this phone"))
        full(false); rule.onNode(hasContentDescription("Send")).performClick(); waits("now they go") { written("not on this phone") == 1 }; frames(2_000); assertFalse(field("not on this phone")); rests()
    }
    @Test fun newWordsInTheFieldStayBesideThoseThatComeBack() {
        filled(); open(false); byHand(); val go = busy { full(true) }; send("the first words"); frames(320)
        rule.onNode(hasSetTextAction()).performTextInput("the next ones"); frames(32); go()
        waits("both are in the field") { field("the next ones") && field("the first words") }; frames(600); assertEquals(0, written("the first words")); full(false); rests()
    }
    @Test fun wordsInTheAirWhenTheConnectionEndsAreKept() {
        filled(); open(false); byHand(); val go = busy { put(contact(other.id)!!.copy(bond = app.relay.core.Bond.STRANGER)) }
        send("too late by a moment"); frames(200); go(); frames(2_500); assertEquals(0, written("too late by a moment"))
        rule.work { e.tx { put(contact(other.id)!!.copy(bond = app.relay.core.Bond.FRIEND)) } }
        waits("the field is there again, with them") { field("too late by a moment") }
        rests(); rule.runOnUiThread { rule.activity.nav!!.home() }; rule.see("Chats"); rule.runOnUiThread { rule.activity.nav!!.talk(other.id) }; rule.see("too late by a moment")
    }
    /** The part of the page over the list: the title bar and the pinned line. */
    private fun bars(top: Int): IntArray = look().let { b -> IntArray(b.width * top).also { b.getPixels(it, 0, b.width, 0, 0, b.width, top) } }
    @Test fun nothingOfTheListIsEverDrawnOverTheBars() {
        old(); filled(); open(false); byHand(); rule.work { e.chats.pin(oldOne(21), true) }; waits("the strip") { there("Pinned") }; frames(1_300)
        rule.onNode(hasText("Pinned", substring = true)).performSemanticsAction(SemanticsActions.OnClick); frames(3_000) // without a finger: the grey of a touch fades by a clock of its own
        val top = rule.onNode(hasContentDescription("Messages")).fetchSemanticsNode().boundsInRoot.top.toInt() - 2; val still = bars(top); captureScreenRoboImage("build/shots/film/bars-still.png")
        fun every(what: String, ms: Int) { for (k in 1..ms / 16) { frames(16); val now = bars(top); val other = now.indices.count { i -> (0..16 step 8).any { kotlin.math.abs((now[i] shr it and 255) - (still[i] shr it and 255)) > 12 } }
            if (k == 1) java.io.File("build/shots/film").apply { mkdirs() }.resolve("bars.txt").appendText("$what: ${now.indices.count { now[it] != still[it] }} points differ, by ${now.indices.maxOf { i -> (0..16 step 8).maxOf { kotlin.math.abs((now[i] shr it and 255) - (still[i] shr it and 255)) } }} of 255 at most\n")
            if (other >= 40) captureScreenRoboImage("build/shots/film/bars-$k.png"); assertTrue("$what, picture $k: $other points of the bars are painted over", other < 40) } }
        val high = rule.onAllNodes(hasContentDescription("on day", substring = true) or hasContentDescription("over the hill", substring = true)).fetchSemanticsNodes().filter { it.boundsInRoot.bottom > top + 40 }.minBy { it.boundsInRoot.top }
        val words = high.config[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription].joinToString()
        val near = rule.work { oldOne(21) }.at
        val gone = rule.work { e.tx { latest(other.id, 200) } }.filter { it.message.body.isNotEmpty() && words.contains(it.message.body) }.minBy { kotlin.math.abs(it.message.at - near) }.message
        rule.work { e.tx { update(gone.copy(deleted = true, body = "")) } }; every("a message comes apart at the edge", 800)
        rule.onNode(hasContentDescription("Newest message")).performSemanticsAction(SemanticsActions.OnClick); every("the days fly past", 1_000); rests()
    }
    @Test fun whileAClothComesApartTheOthersKeepTheirPlace() {
        filled(); open(false); byHand(); rule.work { e.chats.send(other.id, (1..9).joinToString(" ") { "A long message that takes many lines." }) }; waits("it is there") { there("takes many lines") }; frames(2_000)
        fun above() = rule.onNode(hasText("You are connected", substring = true)).fetchSemanticsNode().boundsInRoot // the bubbles swing on their thread, this line does not
        val was = above(); rule.work { e.chats.delete(listOf(stored("A long message")), true) }; waits("it is taken back") { there("Message deleted") }
        for (k in 1..30) { assertEquals("what is above stays, picture $k", was.top, above().top, 2f); frames(16) }
        frames(1_500); assertTrue("then the page closes up", above().top > was.top + 40); rests()
    }
    @Test fun leavingWhileTheWordsFlyLosesNothing() {
        filled(); open(false); byHand()
        send("sent on the way out"); frames(48); back(); frames(700); rests()
        rule.see("Chats"); rule.runOnUiThread { rule.activity.nav!!.talk(other.id) }; rule.see("Message")
        waits("it is there") { there("sent on the way out") }
    }
    @Test fun sentWhileReadingOldOnesTheListComesDown() {
        old(); filled(); open(false); byHand()
        rule.onNode(hasContentDescription("Messages")).performTouchInput { swipeDown(durationMillis = 90) }; frames(1_500)
        send("from far above"); waits("it is seen") { times("from far above") == 1 }; rests()
    }
    @Test fun aVeryLongMessageFliesAndLands() {
        filled(); open(false); byHand()
        send("many words ".repeat(400).trim()); waits("it is there") { times("many words") >= 1 }; frames(1_500); rests()
    }
    @Test fun fiveAtOnceAreAllWoven() {
        filled(); open(false); byHand()
        rule.work { for (i in 1..5) other.e.chats.send(me, "row number $i") }
        waits("all are there") { times("row number") == 5 }; frames(2_500); rests(); assertEquals(5, times("row number"))
    }
    @Test fun aMessageDeletedWhileItFliesGoes() {
        filled(); open(false); byHand()
        send("said too quickly"); waits("it is a message") { times("said too quickly") == 1 }
        rule.work { e.chats.delete(listOf(stored("said too quickly")), true) }
        waits("it is taken back") { there("Message deleted") }; frames(2_000); rests(); assertEquals(0, times("said too quickly"))
    }

    // ---- holding

    @Test fun letGoWithoutSlidingItStaysAndIsUsedByTouch() {
        filled(); open(false); byHand()
        lift("The big one"); assertTrue(room); letGo(); frames(400); assertTrue("it stays open", room)
        rule.onNode(hasText("Reply")).performClick(); frames(500); assertFalse(room); assertTrue(there("Replying to")); rests()
    }
    @Test fun aQuickSlideToABeadChoosesIt() {
        filled(); open(false); byHand()
        lift("The big one"); frames(500)
        val bead = rule.onNode(hasClickLabel("React with \uD83D\uDC4D")).fetchSemanticsNode().boundsInRoot.center
        rule.onRoot().performTouchInput { moveTo(bead) }; frames(32); letGo()
        waits("the thumb is given") { there("1 reaction: \uD83D\uDC4D") }; frames(1_500); rests(); assertFalse(room)
    }
    @Test fun slidOntoAnActionItIsDone() {
        filled(); open(false); byHand()
        lift("The big one"); frames(500)
        val at = rule.onNode(hasText("Reply")).fetchSemanticsNode().boundsInRoot.center
        rule.onRoot().performTouchInput { moveTo(at) }; frames(32); letGo(); frames(500)
        assertTrue(there("Replying to")); rests()
    }
    @Test fun slidOntoNothingItGoesBack() {
        filled(); open(false); byHand()
        lift("The big one"); frames(300); rule.onRoot().performTouchInput { moveTo(Offset(8f, 8f)) }; frames(32); letGo(); frames(400)
        assertFalse(room); rests(); assertTrue(there("The big one"))
    }
    @Test fun backAndATouchBesidePutItBack() {
        filled(); open(false); byHand()
        lift("The big one"); letGo(); frames(300); back(); frames(400); assertFalse(room); assertTrue(there("The big one"))
        lift("The big one"); letGo(); frames(300); rule.onRoot().performTouchInput { down(Offset(6f, 6f)); up() }; frames(400); assertFalse(room); rests()
    }
    @Test fun whileItGoesBackThePageTakesTouches() {
        filled(); open(false); byHand()
        lift("The big one"); letGo(); frames(700); back(); frames(48)
        rule.onNode(hasSetTextAction()).performTextInput("at once"); frames(32); assertTrue(there("at once")); rests()
    }
    @Test fun aMessageThatGoesWhileItIsHeldClosesTheRoom() {
        filled(); open(false); byHand()
        lift("The big one"); letGo(); frames(300)
        rule.work { e.chats.delete(listOf(stored("The big one")), false) }
        waits("the room closes") { !room }; rests(); assertTrue(there("Shall I bring"))
    }
    @Test fun turningThePhoneWhileOneIsHeldLeavesAWholePage() {
        filled(); open(false); byHand()
        lift("The big one"); letGo(); frames(300); rule.mainClock.autoAdvance = true
        rule.activityRule.scenario.recreate(); rule.waitForIdle(); rule.see("The big one", 30); assertEquals(1, times("The big one"))
    }
    @Test fun aScreenReaderHasEveryActionAndNotThePageBehind() {
        filled(); open(false)
        hold("The big one").performSemanticsAction(SemanticsActions.OnLongClick); rule.waitForIdle()
        for (n in listOf("Reply", "Copy", "Forward", "Delete", "Pin for everybody", "Star", "Remind me", "Select")) assertTrue("$n is there", there(n))
        for (r in listOf("\uD83D\uDC4D", "\u2764\uFE0F", "\uD83D\uDE02", "\uD83D\uDE2E", "\uD83D\uDE22", "\uD83D\uDE4F")) rule.onNode(hasClickLabel("React with $r")).assertExists()
        assertFalse("nothing of the page behind", there("Shall I bring")); rule.onNode(hasText("Select")).performScrollTo().performClick(); rule.waitForIdle(); assertTrue(there("Shall I bring"))
    }
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi") fun onASmallPhoneWithLargeTextEverythingCanBeReached() {
        rule.work { e.save { it.copy(textScale = 1.6f) } }; filled(); open(false)
        hold("The big one").performSemanticsAction(SemanticsActions.OnLongClick); rule.waitForIdle(); rule.shot("film/3-hold-small")
        assertEquals(emptyList<String>(), rule.crooked())
        rule.onNode(hasText("Select")).performScrollTo().performClick(); rule.waitForIdle(); assertFalse(room)
    }
    @Test @Config(qualifiers = "w800dp-h390dp-xhdpi") fun onAPageTooLowForTheRoomASheetCarriesTheSame() {
        filled(); open(false); hold("The big one").performSemanticsAction(SemanticsActions.OnLongClick); rule.waitForIdle()
        assertTrue(room); rule.tap("Reply"); assertTrue(there("Replying to"))
    }
    @Test @Config(qualifiers = "w840dp-h1100dp-xhdpi") fun onATabletTheRoomStaysAtTheMessage() {
        filled(); open(true); hold("The big one").performSemanticsAction(SemanticsActions.OnLongClick); rule.waitForIdle(); rule.shot("film/3-hold-tablet")
        fun at(e: String) = rule.onNode(e.let { if (it == "+") hasContentDescription("More reactions") else hasClickLabel("React with $it") }).fetchSemanticsNode().boundsInRoot
        val d = rule.density.density; val from = at("\uD83D\uDC4D").left; val to = at("+").right
        assertTrue("on the chat, not on the list beside it", from > 400 * d); assertTrue("not across the whole page", to - from <= 440 * d)
    }

    // ---- reactions

    @Test fun aReactionThatWasThereIsNotPlayedAgain() {
        filled(); rule.work { other.e.chats.react(other.e.tx { latest(me, 9) }.first { it.message.body.startsWith("Yes!") }.message, "\uD83D\uDE02"); until("it came") { e.tx { latest(other.id, 9) }.any { it.reactions.isNotEmpty() } } }
        open(false); byHand(); frames(320); val a = look(); frames(320); assertTrue("the page is at rest", a.sameAs(look())); rests()
    }
    @Test fun manyReactionsOneAfterTheOtherComeToRest() {
        filled(); open(false); val m = rule.work { other.e.tx { latest(me, 9) }.first { it.message.body.startsWith("Yes!") }.message }; byHand()
        for (x in listOf("\uD83D\uDC4D", "\u2764\uFE0F", "\uD83D\uDE02", "\uD83D\uDE2E", "\uD83D\uDE4F")) { rule.work { other.e.chats.react(m, x) }; frames(110) }
        waits("the last one stands") { there("1 reaction: \uD83D\uDE4F") }; frames(2_400)
        // What the other phone still says (read, here now) may change the page once more: at rest is what stays the same for a while.
        var a = look(); var n = 0; var still = 0; while (still < 3 && n++ < 20) { rule.work { kotlinx.coroutines.delay(100) }; frames(200); val b = look(); still = if (a.sameAs(b)) still + 1 else 0; a = b }
        assertEquals("the page comes to rest", 3, still); rests()
    }
    @Test fun aTouchGoesThroughAReaction() {
        filled(); open(false); val m = rule.work { other.e.tx { latest(me, 9) }.first { it.message.body.startsWith("Yes!") }.message }; byHand()
        rule.work { other.e.chats.react(m, "\u2764\uFE0F") }; waits("it came") { there("1 reaction") }; frames(200)
        rule.onNode(hasContentDescription("Attach")).performClick(); frames(300); waits("the sheet is there") { there("Poll") }
    }

    // ---- deleting, changing, time

    @Test fun deletedForMeAndBroughtBackItStandsThere() {
        filled(); open(false); byHand()
        lift("Yes! I take"); letGo(); frames(700); rule.onNode(hasText("Delete")).performClick(); frames(1_100)
        rule.onNode(hasText("Delete for me")).performClick(); waits("Undo is offered") { there("Undo") }; frames(1_100)
        assertEquals(0, times("Yes! I take")); rule.onNode(hasText("Undo")).performClick(); waits("it is back") { times("Yes! I take") == 1 }; frames(900); rests()
    }
    @Test fun twoChangesQuicklyShowTheLast() {
        filled(); open(false); val m = rule.work { stored("Yes!") }; byHand()
        rule.work { e.chats.edit(m, "No, the bus"); }; frames(120); rule.work { e.chats.edit(e.tx { message(m.guid) }!!, "No, I walk") }
        waits("the last one stands") { there("No, I walk") }; frames(1_200); rests(); assertEquals(0, times("No, the bus"))
    }
    @Test fun aMessageWhoseTimeRunsOutBurnsAndIsGone() {
        filled(); open(false); val m = rule.work { stored("The big one") }; byHand()
        screen = Screen(); val end = System.currentTimeMillis() + 15_000
        rule.work { e.tx { update(message(m.guid)!!.copy(timer = 15, expiresAt = end)) } }
        frames(600); captureScreenRoboImage("build/shots/film/5-fuse.png")
        rule.mainClock.advanceTimeBy(15_000L - 760 - 600 - 160); film("5-burn", 160, 304, 448, 592, 736, 880, 1040)
        while (System.currentTimeMillis() < end) Thread.sleep(50); e.upkeep(); waits("it is gone") { frames(16); times("The big one") == 0 }; frames(900); rests()
    }

    // ---- through time

    @Test fun twoJumpsAtOnceEndAtTheLast() {
        old(); filled(); open(false)
        rule.work { e.chats.pin(oldOne(20), true) }; rule.see("Pinned · Contact"); byHand()
        rule.onNode(hasText("Pinned", substring = true)).performClick(); frames(96); rule.onNode(hasText("Pinned", substring = true)).performClick(); frames(1_600)
        assertTrue(there("wet on day 20")); rests(); val r = hold("wet on day 20").fetchSemanticsNode().boundsInRoot; assertTrue("it stands in the page, not beside it", r.top > 0 && r.bottom < rule.onRoot().fetchSemanticsNode().size.height)
    }
    @Test fun theMessageThatWasLookedForIsTheOnlyThingInTheLight() {
        old(); filled(); open(false); rule.work { e.chats.pin(oldOne(20), true) }; rule.see("Pinned · Contact"); byHand(); screen = Screen()
        fun corner() = look().let { android.graphics.Color.luminance(it.getPixel(it.width - 6, it.height / 2)) }
        val day = corner(); rule.onNode(hasText("Pinned", substring = true)).performClick(); var least = day
        repeat(12) { frames(128); least = minOf(least, corner()) }
        assertTrue("the page grows dark around it: $day, $least", least < day * 0.7f); frames(1_500); rests(); assertEquals("and light again", day, corner(), 0.02f)
    }
    @Test fun leftWhileThePageFliesItOpensWhole() {
        old(); filled(); open(false); rule.work { e.chats.pin(oldOne(20), true) }; rule.see("Pinned · Contact"); byHand()
        rule.onNode(hasText("Pinned", substring = true)).performClick(); frames(120); back(); frames(700); rests(); rule.see("Chats")
        rule.runOnUiThread { rule.activity.nav!!.talk(other.id) }; rule.see("The big one")
    }
    @Test fun afterAFlingTheTagsComeToRest() {
        old(); filled(); open(false); byHand()
        rule.onNode(hasContentDescription("Messages")).performTouchInput { swipeDown(durationMillis = 60) }; frames(3_500)
        val a = look(); frames(300); assertTrue("nothing moves any more", a.sameAs(look())); rests()
    }

    // ---- what is let down

    @Test fun aSheetCanBeUsedWhileItStillSwings() {
        filled(); open(false); byHand()
        rule.onNode(hasContentDescription("More")).performClick(); frames(200); rule.onNode(hasText("Mute")).performClick(); frames(320)
        rule.onNode(hasText("For an hour")).performClick(); waits("it is muted") { mutedUntil() > 0 }; frames(1_200); rests()
    }
    private fun mutedUntil() = runBlocking { e.tx { chat(other.id) }!!.mutedUntil }
    private fun asked() { filled(); open(false); byHand(); lift("Yes! I take"); letGo(); frames(700); rule.onNode(hasText("Edit")).performClick(); frames(600); rule.onNode(hasSetTextAction()).performTextReplacement(""); frames(64); rule.onNode(hasContentDescription("Save")).performClick(); waits("it is asked") { there("Delete this message?") }; frames(1_100) }
    private fun deleted() = rule.work { e.tx { latest(other.id, 9) }.count { it.message.deleted } }
    @Test fun yesTwiceTearsOnce() {
        asked(); rule.onNode(hasText("Delete")).performClick(); rule.onNode(hasText("Delete")).performClick(); waits("it is done") { deleted() == 1 }; frames(1_200); rests(); assertFalse(there("Delete this message?"))
    }
    @Test fun backWhileItTearsDoesNotTakeTheYesBack() {
        asked(); rule.onNode(hasText("Delete")).performClick(); frames(64); back(); waits("what was said counts") { deleted() == 1 }; frames(1_200); rests()
    }
    @Test fun tornHalfWayItClosesAgain() {
        asked(); seam(0.4f); frames(900); assertTrue(there("Delete this message?")); assertEquals(0, deleted())
        rule.onNode(hasText("Cancel")).performClick(); frames(400); assertFalse(there("Delete this message?")); assertEquals(0, deleted())
    }
    @Test fun tornWithTheFingerItIsAYes() { asked(); seam(0.95f); waits("it is done") { deleted() == 1 }; frames(1_200); rests() }
    /** The finger goes along the seam, up to this share of it. */
    private fun seam(to: Float) {
        val left = rule.onNode(hasText("Cancel")).fetchSemanticsNode().boundsInRoot.left; val d = rule.density.density; val wide = rule.activity.window.decorView.width - 48 * d
        rule.onNode(hasText("Cancel")).performTouchInput { val y = -28 * d; down(Offset(36 * d - left, y)); for (i in 1..8) moveTo(Offset(24 * d - left + maxOf(20 * d, wide * to * i / 8), y)); up() }
    }

    // ---- without movement

    @Test fun withoutMovementEverythingIsInPlaceAtOnce() {
        filled(); open(false, moving = false); assertEquals(0f, Global.getFloat(bench.contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f))
        byHand(); send("quiet words"); waits("it is there") { times("quiet words") == 1 }; frames(48)
        // the sign that it is on its way may change; the page above the messages, where the words would fly, may not
        fun above() = look().let { android.graphics.Bitmap.createBitmap(it, 0, 0, it.width, it.height * 2 / 5) }
        val a = above(); frames(160); assertTrue("nothing flies", a.sameAs(above())); frames(160); assertTrue("nothing flies", a.sameAs(above())); rests()
    }
    @Test fun withMovementTheChatIsStillWhenNothingHappens() { filled(); open(true); byHand(); frames(600); val a = look(); frames(600); assertTrue(a.sameAs(look())); rests() }
}
