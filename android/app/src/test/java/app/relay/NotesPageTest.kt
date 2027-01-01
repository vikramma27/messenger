package app.relay

import android.content.Intent
import android.graphics.Bitmap
import android.provider.Settings.Global
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import com.github.takahirom.roborazzi.captureRoboImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.test.core.app.ApplicationProvider
import app.relay.core.FileKind
import app.relay.core.Message
import app.relay.core.Notes
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Reminder
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.Page
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream

/** "Note to self": the cloth of one's notes, the patches below it, and the ways in. */
@RunWith(RobolectricTestRunner::class)
class NotesPageTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val bench get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = bench.phone.e
    private val me get() = e.me.value!!.id
    private val nav get() = rule.activity.nav!!
    private lateinit var relay: Relay

    @Before fun setUp() {
        relay = Relay()
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
        rule.see("Chats")
    }
    @After fun tearDown() { bench.phone.close(); relay.close() }

    private val day = 24 * 3_600_000L
    private fun cloth() = rule.onAllNodes(hasTestTag("notes-cloth")).onFirst()
    private fun state() = cloth().fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription).orEmpty()
    private fun open() { rule.runOnUiThread { nav.talk(me) }; rule.waitForIdle() }
    private fun notes() = rule.work { e.dao.notesFlow(me).first() }

    /** A year of notes of every kind. */
    private fun fill(n: Int = 90) = rule.work {
        val words = listOf("Paint the kitchen door #home", "Ask about the lamp oil", "Three ideas for the garden\nA bench under the tree\nHerbs near the door\nA light on the path #ideas", "https://example.org/recipes/rice", "Room 214, second floor", "வெள்ளிக்கிழமை சந்தை #யோசனை", "Call the workshop before noon", "Sizes: 42, 180 x 200", "Read again: https://example.org/looms #ideas")
        e.chats.change(me) { it }
        e.tx { repeat(n) { i ->
            val g = "n$i"; val at = e.now() - (n - i) * 4 * day - (i * 37 % 11) * 3_600_000L
            add(Message(guid = g, chat = me, sender = me, mine = true, at = at, body = words[i % words.size], state = 1))
        } }
        fun photo(k: Int) = ByteArrayOutputStream().also { o -> Bitmap.createBitmap(640, 420, Bitmap.Config.ARGB_8888).apply { val c = android.graphics.Canvas(this); c.drawColor(0xFFB8CBC4.toInt()); val p = android.graphics.Paint(1); p.color = listOf(0xFF8A6A4A, 0xFF4A6A8A, 0xFF7A4A6A)[k].toInt(); c.drawCircle(220f + k * 90, 240f, 130f, p); p.color = 0xFF3A4A3A.toInt(); c.drawRect(0f, 330f, 640f, 420f, p) }.compress(Bitmap.CompressFormat.JPEG, 85, o) }.toByteArray()
        val sent = listOf(
            e.chats.send(me, "", listOf(e.media.prepare(FileKind.VOICE, "audio/ogg", millis = 14_000, wave = "adgkmpsvyvspmkgdadgkorux") { it.write(ByteArray(3_000) { b -> b.toByte() }) })),
            e.chats.send(me, "", listOf(e.media.prepare(FileKind.IMAGE, "image/jpeg", "wall.jpg") { it.write(photo(0)) })),
            e.chats.send(me, "", listOf(e.media.prepare(FileKind.FILE, "application/pdf", "Plan of the flat.pdf") { it.write(ByteArray(48_000)) })),
            e.chats.send(me, "The colour from the shop", listOf(e.media.prepare(FileKind.IMAGE, "image/jpeg", "colour.jpg") { it.write(photo(1)) })),
            e.chats.send(me, "Buy lamp oil and wicks"),
        )
        e.tx { sent.forEachIndexed { i, g -> update(message(g)!!.copy(at = e.now() - (sent.size - i) * 20 * 60_000L)) }; put(Reminder(text = "Buy lamp oil", at = System.currentTimeMillis() + day, chat = me, message = sent[4])) }
        for (i in listOf(n - 1, n - 3, n - 7, n - 8, n - 15).filter { it >= 0 }) e.chats.react(e.dao.message("n$i")!!, Notes.DONE)
        e.chats.pin(e.dao.message("n${n - 2}")!!, true)
        sent
    }

    @Test fun anEmptyPlaceSaysWhatItIsFor() {
        rule.runOnUiThread { nav.go(Page.You) }; rule.tap("Note to self")
        rule.see("A cloth only you can see"); rule.shot("notes-empty")
        assertTrue("the words speak of the cloth above, so its bare threads are there", rule.onAllNodes(hasTestTag("notes-cloth")).fetchSemanticsNodes(false).isNotEmpty())
        // nothing is woven yet: the threads are the same from edge to edge, without a seam in the middle of nothing
        rule.onNodeWithTag("notes-cloth").captureRoboImage("build/shots/notes-empty-cloth.png")
        val b = android.graphics.BitmapFactory.decodeFile("build/shots/notes-empty-cloth.png")
        for (y in 0 until b.height) { val l = b.getPixel(b.width / 10, y); val r = b.getPixel(b.width * 9 / 10, y); for (s in listOf(0, 8, 16)) assertTrue("line $y: ${Integer.toHexString(l)} and ${Integer.toHexString(r)}", kotlin.math.abs((l shr s and 255) - (r shr s and 255)) <= 6) }
        rule.write("Message", "Buy lamp oil #home"); rule.tap("Send")
        rule.holds("the note is there") { notes().size == 1 }
        rule.gone("A cloth only you can see"); rule.see("Buy lamp oil"); rule.see("1 note · only on your devices")
        rule.see("#home"); rule.shot("notes-first")
    }

    @Test fun lightDarkAndTheirKinds() {
        fill(); open(); rule.see("Buy lamp oil and wicks"); rule.see("Rings tomorrow"); rule.shot("notes-light")
        for ((n, t) in listOf("dark" to Theme.DARK, "black" to Theme.BLACK)) { rule.work { e.save { it.copy(theme = t) } }; rule.waitForIdle(); rule.see("Buy lamp oil and wicks"); rule.shot("notes-$n") }
        rule.work { e.save { it.copy(theme = Theme.LIGHT) } }
        for (kind in listOf("Pictures", "Sound", "Files", "Links", "Done", "Not done", "Pinned")) { rule.tap(kind); rule.waitForIdle(); if (kind in listOf("Pictures", "Done")) rule.holds("the list has $kind") { rule.onAllNodes(hasContentDescription("Done: ", substring = true)).fetchSemanticsNodes(false).isNotEmpty() }; if (kind in listOf("Pictures", "Done")) rule.shot("notes-kind-${kind.lowercase()}"); rule.tap(kind) }
        assertEquals(emptyList<String>(), rule.stumbles())
    }

    @Test fun oneTouchTiesItOffAndAnotherOpensItAgain() {
        fill(12); open(); rule.see("Buy lamp oil and wicks")
        rule.tap("Done: Buy lamp oil and wicks"); rule.holds("done") { notes().first().done }
        rule.shot("notes-tied"); assertTrue(rule.words(), "Buy lamp oil and wicks" in rule.words() && "\u2705" !in rule.words())
        rule.tap("Not done"); rule.holds("gone from what is open") { rule.onAllNodes(hasContentDescription("Done: Buy lamp oil", substring = true)).fetchSemanticsNodes(false).isEmpty() }
        rule.tap("Done"); rule.see("Done: Buy lamp oil and wicks"); rule.tap("Done: Buy lamp oil and wicks"); rule.holds("open") { !notes().first().done }
    }

    @Test fun aTagPutsNotesTogether() {
        fill(18); open(); rule.see("Buy lamp oil and wicks")
        rule.tap("#ideas"); rule.see("Read again"); rule.gone("Done: Buy lamp oil and wicks"); rule.shot("notes-tag")
        rule.write("Message", "A swing #ideas"); rule.tap("Send"); rule.see("Done: A swing #ideas") // a new one with this tag comes in at once
        rule.write("Message", "Without a tag"); rule.tap("Send"); rule.holds("kept") { notes().first().start == "Without a tag" }
        rule.gone("Done: Without a tag"); rule.tap("All"); rule.see("Done: Without a tag")
        // the last note with a tag goes: its choice goes too, and all notes are shown
        rule.tap("#யோசனை"); val tamil = notes().filter { "யோசனை" in it.tags }.map { it.guid }
        rule.work { e.chats.delete(tamil.map { e.dao.message(it)!! }, false) }; rule.gone("#யோசனை"); rule.see("Done: Without a tag")
    }

    @Test fun theClothRunsThroughTheNotes() {
        fill(); open(); rule.see("Buy lamp oil and wicks")
        assertTrue(state(), state().startsWith("Note 1 of 95."))
        cloth().performTouchInput { down(Offset(width * 0.4f, height * 0.3f)); moveBy(Offset(40f, 0f)); repeat(12) { moveBy(Offset(30f, 0f)) } }
        rule.waitForIdle(); rule.shot("notes-pulled")
        val there = state(); assertFalse("pulled back in time: $there", there.startsWith("Note 1 of"))
        cloth().performTouchInput { up() }; rule.waitForIdle()
        rule.gone("Done: Buy lamp oil and wicks")
        cloth().performSemanticsAction(SemanticsActions.SetProgress) { it(94f) }; rule.waitForIdle()
        rule.holds("at the very first note") { rule.onAllNodes(hasContentDescription("Done: Paint the kitchen door", substring = true)).fetchSemanticsNodes(false).isNotEmpty() }
        rule.shot("notes-oldest")
        rule.tap("Newest message"); rule.see("Done: Buy lamp oil and wicks"); rule.holds("and the cloth with it") { state().startsWith("Note 1 of") }
        cloth().performTouchInput { click(Offset(width * 0.2f, height * 0.4f)) }; rule.waitForIdle(); rule.holds("a touch goes there") { !state().startsWith("Note 1 of") }
    }

    @Test fun aNewNoteIsWovenIn() {
        Global.putFloat(bench.contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f)
        fill(24); open(); rule.see("Buy lamp oil and wicks"); rule.mainClock.advanceTimeBy(1_500)
        rule.mainClock.autoAdvance = false
        rule.work { e.chats.send(me, "One more row") }
        repeat(40) { rule.mainClock.advanceTimeBy(16); Thread.sleep(10); if ("One more row" in rule.words()) return@repeat }
        for (i in 0..3) { rule.mainClock.advanceTimeBy(140); rule.shot("notes-weave-$i") }
        rule.mainClock.autoAdvance = true
        rule.see("One more row")
    }

    @Test fun theActionsOfANoteAreThoseOfANote() {
        fill(6); open(); rule.see("Rings tomorrow"); rule.see("You: Buy lamp oil")
        rule.onAllNodes(hasContentDescription("You: Buy lamp oil", substring = true)).onLast().performTouchInput { longClick() }
        rule.see("Remind me"); rule.see("Pin")
        for (no in listOf("Pin for everybody", "More reactions", "Details")) assertTrue("$no in ${rule.words()}", rule.onAllNodes(hasText(no)).fetchSemanticsNodes(false).isEmpty())
        rule.shot("notes-actions")
        rule.tap("Delete"); rule.see("Delete this note?"); rule.gone("Delete for everybody"); rule.tap("On all your devices")
        rule.see("Deleted"); rule.tap("Undo"); rule.see("Done: Buy lamp oil and wicks")
        // an old note can still be changed
        rule.runOnUiThread { nav.talk(me, "n1") }; rule.see("Ask about the lamp oil")
        rule.onAllNodes(hasContentDescription("You: Ask about the lamp oil", substring = true)).onFirst().performTouchInput { longClick() }
        rule.tap("Edit"); rule.write("Message", "Ask about the lamp"); rule.tap("Save"); rule.holds("changed") { notes().any { it.start == "Ask about the lamp" } }
    }

    /** "You pinned a message" is told to the chat, but is no note: a jump to an old note counts only notes, and lands on it. */
    @Test fun aJumpAmongTheNotesCountsOnlyNotes() {
        fill(60); rule.work { for (i in 25..54) e.chats.pin(e.dao.message("n$i")!!, true) }
        rule.work { val m = e.dao.message("n6")!!; e.tx { update(m.copy(body = "The very note I look for")) } }
        rule.runOnUiThread { nav.talk(me, "n6") }; rule.see("The very note I look for"); rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1_500); rule.waitForIdle(); rule.see("The very note I look for"); rule.gone("Buy lamp oil and wicks")
        rule.shot("notes-jumped")
    }

    @Test fun aMessageOfAnotherChatIsKept() {
        val other = rule.work { relay.join("Contact", "contact_one") }
        try {
            rule.work { befriend(bench.phone, other); val g = other.e.chats.send(me, "The door code changes on Friday"); until("arrives") { e.dao.message(g) != null } }
            rule.runOnUiThread { nav.talk(other.id) }; rule.see("The door code changes")
            rule.onAllNodes(hasContentDescription("The door code changes", substring = true)).onFirst().performTouchInput { longClick() }
            rule.tap("Note to self"); rule.see("Kept in your notes"); rule.tap("Open")
            rule.see("Done: The door code changes on Friday"); assertEquals(1, notes().size)
            assertTrue("the other side hears nothing of it", rule.work { other.text(me).none { !it.mine } })
        } finally { other.close() }
    }

    @Test fun aLongPressOnTheAppsSignLeadsToANewNote() {
        rule.holds("the way is offered") { ShortcutManagerCompat.getDynamicShortcuts(bench).any { it.id == "note" && it.shortLabel == "New note" } }
        rule.holds("the atlas too") { ShortcutManagerCompat.getDynamicShortcuts(bench).any { it.id == "atlas" && it.intent.data?.schemeSpecificPart == "atlas" } }
        // Android lays a white circle under it: a white drawing alone was not seen at all
        val sign = bench.graph.notifier.atlas(); val dots = (0 until sign.width step 4).flatMap { x -> (0 until sign.height step 4).map { y -> sign.getPixel(x, y) } }
        assertTrue("its ground is not white", dots.count { it == 0xFF066FB0.toInt() } > dots.size / 3); assertTrue("the drawing is on it", dots.count { it == -1 } > dots.size / 50)
        val way = ShortcutManagerCompat.getDynamicShortcuts(bench).first { it.id == "note" }
        rule.arrives(Intent(way.intent)); rule.see("A cloth only you can see")
        rule.holds("ready to write") { rule.onAllNodes(hasContentDescription("Message")).fetchSemanticsNodes(false).any { it.config.getOrNull(SemanticsProperties.Focused) == true } }
        // back from another page one reads: the keyboard is not opened once more
        rule.runOnUiThread { nav.go(Page.Profile) }; rule.see("Your name"); rule.runOnUiThread { nav.back() }; rule.see("A cloth only you can see")
        assertTrue("nothing is being written", rule.onAllNodes(hasContentDescription("Message")).fetchSemanticsNodes(false).none { it.config.getOrNull(SemanticsProperties.Focused) == true })
        // hidden, the notes are behind the lock, and the way goes from the app's sign
        rule.work { bench.graph.code.set("2580"); e.chats.change(me) { it.copy(locked = true) } }
        rule.holds("no longer offered") { ShortcutManagerCompat.getDynamicShortcuts(bench).none { it.id == "note" } }
        rule.runOnUiThread { nav.home() }; rule.arrives(Intent(way.intent)); rule.waitForIdle()
        assertTrue("asked first: ${rule.words()}", nav.stack.last() == Page.Home)
        assertNotNull(rule.see("Open a hidden chat"))
    }

    private fun looks(name: String, scale: Float = 1f) { fill(40); rule.work { e.save { it.copy(textScale = scale) } }; open(); rule.see("Rings tomorrow"); rule.shot("notes-$name"); assertTrue("$name: the line under the title is whole", rule.uncut("notes · only on your devices")); assertEquals(name, emptyList<String>(), rule.stumbles()) }
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun onTheNarrowestPhone() = looks("narrow")
    @Config(qualifiers = "w892dp-h412dp-xhdpi") @Test fun lyingDown() = looks("flat")
    @Config(qualifiers = "w360dp-h780dp-xhdpi") @Test fun withLargeText() = looks("large", 1.6f)
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun withDoubleText() = looks("double", 2f)
    @Config(qualifiers = "w840dp-h1000dp-xhdpi") @Test fun onATablet() = looks("tablet")
}
