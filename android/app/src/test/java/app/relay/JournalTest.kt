package app.relay

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performFirstLinkClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.test.core.app.ApplicationProvider
import app.relay.core.FileKind
import app.relay.core.ListItem
import app.relay.core.Memory
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Reminder
import app.relay.core.Shared
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.memory
import app.relay.core.until
import app.relay.ui.Page
import app.relay.ui.Taken
import app.relay.ui.leaves
import app.relay.ui.shortWeb
import app.relay.ui.webIn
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
import java.io.ByteArrayOutputStream
import java.time.LocalDate

/** Addresses in lists, notes and reminders open with a touch; and the journal of a list with its photos, videos and words. */
@RunWith(RobolectricTestRunner::class)
class JournalTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val bench get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = bench.phone.e
    private val nav get() = rule.activity.nav!!
    private lateinit var relay: Relay
    private lateinit var other: Phone

    @Before fun setUp() {
        relay = Relay(); other = rule.work { relay.join("Contact", "contact_one") }
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) }; befriend(bench.phone, other) }
        rule.see("Chats")
    }
    @After fun tearDown() { other.close(); bench.phone.close(); relay.close() }

    private fun go(p: Page) { rule.runOnUiThread { nav.home(); nav.go(p) }; rule.waitForIdle() }
    private fun opened(): Uri? { rule.waitForIdle(); return shadowOf(rule.activity).nextStartedActivity?.takeIf { it.action == Intent.ACTION_VIEW }?.data }
    private fun wish(kind: Int, vararg texts: String, chat: String = other.id) = rule.work {
        val l = e.together.create(chat, kind, "One day"); texts.forEachIndexed { i, t -> e.chats.putItem(e.dao.list(l)!!, ListItem("item-number00000$i", l, t, false, i + 1.0, 0, "")) }; l
    }
    private fun items(l: String) = rule.work { e.tx { allItems(l) } }
    private fun picture(hue: Int): ByteArray = ByteArrayOutputStream().also { o ->
        Bitmap.createBitmap(640, 420, Bitmap.Config.ARGB_8888).apply { val c = android.graphics.Canvas(this); val p = android.graphics.Paint(1); c.drawColor(hue); p.color = 0xFF3A4A3A.toInt(); c.drawRect(0f, 330f, 640f, 420f, p) }.compress(Bitmap.CompressFormat.JPEG, 85, o)
    }.toByteArray()
    private suspend fun Phone.look(hue: Int = 0xFFB8CBC4.toInt()) = e.media.prepare(FileKind.IMAGE, "image/jpeg", "lake.jpg", width = 640, height = 420) { it.write(picture(hue)) }

    @Test fun whatIsAnAddress() {
        fun all(t: String) = webIn(t).map { it.second }
        assertEquals(listOf("https://www.instagram.com/reel/Ab_1/"), all("This one: https://www.instagram.com/reel/Ab_1/"))
        assertEquals(listOf("https://youtu.be/a1B2?t=4"), all("youtu.be/a1B2?t=4, please")); assertEquals(listOf("https://www.example.org"), all("see www.example.org."))
        assertEquals(listOf("https://www.youtube.com/watch?v=a", "https://instagram.com/p/x/"), all("www.youtube.com/watch?v=a and instagram.com/p/x/"))
        assertEquals("once, not twice", 1, webIn("https://example.org/example.org/a").size)
        for (none in listOf("Lake at 9.30", "Buy milk.Bread", "name" + "@example.org/x", "v1.2/3", "", "...")) assertEquals(none, emptyList<String>(), all(none))
        val (at, _) = webIn("go to youtu.be/a1 now").single(); assertEquals("youtu.be/a1", "go to youtu.be/a1 now".substring(at))
        assertEquals("youtube.com/watch", shortWeb("https://www.youtube.com/watch?v=abc"))
    }

    /** In every kind of list: the address opens and nothing is ticked; the rest of the row ticks and opens nothing. */
    @Test fun anAddressOpensAndTheRestTicks() {
        for ((n, kind) in listOf(Shared.BUCKET, Shared.TODO, Shared.LIST).withIndex()) {
            val url = "https://www.instagram.com/reel/Ab$n/"; val l = wish(kind, "Make this $url")
            go(Page.OneList(l, other.id)); rule.see("Make this"); shadowOf(rule.activity).clearNextStartedActivities()
            rule.onAllNodes(hasText("Make this", substring = true), useUnmergedTree = true).onLast().performFirstLinkClick()
            assertEquals(Uri.parse(url), opened()); assertFalse("kind $kind: the address ticked it", items(l).single().done)
            rule.onAllNodes(isToggleable() and hasText("Make this", substring = true)).onLast().performTouchInput { click(androidx.compose.ui.geometry.Offset(12f, height / 2f)) }; rule.holds("kind $kind: the rest of the row ticks") { items(l).single().done }
            assertEquals("and opens nothing", null, opened())
        }
    }

    @Test fun anAddressInANoteAndInReminders() {
        val n = rule.work { e.together.create(other.id, Shared.NOTE, "Films", "First youtu.be/a1B2\nthen www.example.org/film") }
        go(Page.OneList(n, other.id)); rule.see("youtu.be/a1B2"); shadowOf(rule.activity).clearNextStartedActivities()
        rule.tap("example.org/film"); assertEquals(Uri.parse("https://www.example.org/film"), opened())
        rule.work { e.tx { put(Reminder(text = "Watch https://youtu.be/xyz", at = e.now() + 86_400_000)) } }
        go(Page.Reminders); rule.see("Watch https")
        rule.onAllNodes(hasText("Watch https", substring = true), useUnmergedTree = true).onLast().performFirstLinkClick(); assertEquals(Uri.parse("https://youtu.be/xyz"), opened())
        go(Page.Nudge(other.id)); rule.write("Remind of", "Look at instagram.com/p/abc"); rule.tap("instagram.com/p/abc"); assertEquals(Uri.parse("https://instagram.com/p/abc"), opened())
    }

    /** From the row of a bucket list to its words, for a day that is over, and on the other phone. */
    @Test fun wordsAreAddedForADay() {
        val l = wish(Shared.BUCKET, "See the lake")
        go(Page.OneList(l, other.id)); rule.tap("Photos and words of See the lake"); rule.see("No photos or words yet"); rule.see("Still to do")
        rule.tap("Words"); rule.see("How was it?"); rule.write("How was it?", "Cold, and wonderful"); rule.tap("Today"); rule.see("When was it?")
        val first = LocalDate.now().minusYears(1); rule.tap("Year"); rule.tap("${first.year}"); rule.tap(app.relay.ui.named("LLLLyyyy", first)); rule.tap(app.relay.ui.named("EEEEdMMMMyyyy", first.withDayOfMonth(3)))
        rule.tap("Save"); rule.see("Cold, and wonderful")
        val day = first.withDayOfMonth(3).toEpochDay().toInt()
        rule.work { until("on the other phone") { other.text(e.me.value!!.id).any { it.body == "Cold, and wonderful" && it.memory() == Memory(l, "item-number000000", day) } } }
        rule.tap("Still to do"); rule.see("Done, Today"); assertTrue(items(l).single().done)
        rule.runOnUiThread { nav.talk(other.id) }; rule.see("One day: See the lake"); rule.tap("One day: See the lake"); assertEquals(Page.Journal(other.id, l, "item-number000000"), nav.stack.last())
    }

    /** A picture goes through the last look with its day, and stands in the list, in its journal and on the page of all lists. */
    @Test fun aPhotoIsAddedAndStandsEverywhere() {
        val l = wish(Shared.BUCKET, "See the lake", "Climb the hill"); val m = Memory(l, "item-number000000")
        val f = Taken.fresh(bench, video = false, vault = false); bench.contentResolver.openOutputStream(Uri.fromFile(f))!!.use { it.write(picture(0xFFB8CBC4.toInt())) }
        rule.runOnUiThread { nav.home(); nav.go(Page.Journal(other.id, l, m.item)); nav.go(Page.Camera(other.id, Uri.fromFile(f).toString(), m)) }
        rule.see("Today"); assertFalse("nothing here is seen only once", rule.words().contains("View once")); assertFalse(rule.words().contains("Send later"))
        rule.tap("Send"); rule.see("Photos, videos and words")
        rule.work { until("on the other phone") { other.e.dao.files(other.text(e.me.value!!.id).lastOrNull { it.memory() == m }?.guid.orEmpty()).size == 1 } }
        rule.holds("the picture") { rule.onAllNodes(hasContentDescription("Photo")).fetchSemanticsNodes(false).isNotEmpty() }
        rule.tap("Photo"); assertTrue("it opens large", nav.stack.last() is Page.Viewer)
        go(Page.OneList(l, other.id)); rule.see("1 photo or video"); go(Page.Lists); rule.see("1 photo or video")
        go(Page.Journal(other.id, l)); rule.see("See the lake"); rule.tap("Add to a thing"); rule.see("Which thing is it about?"); rule.tap("Climb the hill"); rule.see("No photos or words yet")
    }

    /** The menu of the leaf with these words: two of the same moment may stand in either order. */
    private fun moreOf(words: String) {
        val top = rule.onAllNodes(hasText(words)).onLast().fetchSemanticsNode().boundsInRoot.top
        val all = rule.onAllNodes(hasContentDescription("More")); val n = all.fetchSemanticsNodes().withIndex().filter { it.value.boundsInRoot.center.y > top }.minBy { it.value.boundsInRoot.top }.index
        all[n].performTouchInput { click() }; rule.waitForIdle()
    }
    /** Taking one out asks first; one of the other person's goes from here. A list that is deleted closes its journal. */
    @Test fun takingItOut() {
        val l = wish(Shared.BUCKET, "See the lake"); val m = Memory(l, "item-number000000")
        rule.work { e.chats.send(other.id, "Mine", memory = m); until("list") { other.e.dao.allItems(l).size == 1 }; other.e.chats.send(e.me.value!!.id, "Theirs", memory = m); until("both") { e.dao.latest(other.id, 9).any { it.message.body == "Theirs" } } }
        go(Page.Journal(other.id, l, m.item)); rule.see("Mine"); rule.see("Theirs"); rule.see("Contact"); rule.see("You")
        moreOf("Mine"); rule.tap("Delete"); rule.see("Take this out of the journal?"); rule.tap("Cancel"); rule.see("Mine")
        moreOf("Mine"); rule.tap("Delete"); rule.tap("Delete")
        rule.holds("the older one went") { !rule.words().contains("Mine") }; rule.see("Theirs")
        rule.work { until("there as well") { other.text(e.me.value!!.id).none { it.body == "Mine" && !it.deleted } } }
        rule.work { e.chats.changeList(e.dao.list(l)!!.copy(gone = true)) }; rule.holds("the page closed") { nav.stack.last() !is Page.Journal }
    }

    @Test fun nothingOfAHiddenChatStaysOpen() {
        val l = wish(Shared.BUCKET, "See the lake"); rule.work { e.chats.change(other.id) { it.copy(locked = true) } }
        for (top in listOf(Page.OneList(l, other.id), Page.Journal(other.id, l), Page.Journal(other.id, l, "item-number000000"))) {
            go(top); rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED); rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED); rule.waitForIdle()
            assertEquals("$top", listOf<Any>(Page.Home), nav.stack.toList())
        }
    }

    @Test fun theOrderOfTheLeaves() {
        val l = wish(Shared.BUCKET, "See the lake", "Climb the hill"); val today = LocalDate.now().toEpochDay()
        rule.work {
            e.chats.send(other.id, "long ago", memory = Memory(l, "item-number000000", (today - 400).toInt())); e.chats.send(other.id, "now", memory = Memory(l, "item-number000001"))
            e.chats.putItem(e.dao.list(l)!!, e.dao.allItems(l).first { it.id.endsWith("1") }) { it.copy(done = true) }
        }
        val all = rule.work { e.tx { allItems(l) } }; val said = rule.work { e.dao.latest(other.id, 50) }
        val shown = leaves(all, said); assertEquals(listOf(today, today, today - 400), shown.map { it.day }); assertEquals("both of today first", setOf(null, "now"), shown.take(2).map { it.x?.message?.body }.toSet()); assertEquals("long ago", shown.last().x?.message?.body)
        assertEquals(1, leaves(all, said, "item-number000000").size); assertEquals("a thing that was taken out is not done", 2, leaves(all.map { it.copy(gone = true) }, said).size)
    }

    // ---- how it looks: light, dark, a small phone, large text

    private fun scene(dark: Boolean, name: String) {
        if (dark) rule.work { e.save { it.copy(theme = Theme.DARK) } }
        val me = e.me.value!!.id; val today = LocalDate.now().toEpochDay().toInt()
        val l = wish(Shared.BUCKET, "See the lake at sunrise https://www.instagram.com/reel/Ab_1/", "Climb the hill", "Learn to row, all of us together, and win against the neighbours youtu.be/a1B2")
        rule.work {
            until("list") { other.e.dao.allItems(l).size == 3 }
            e.chats.send(other.id, "Cold, and wonderful", listOf(bench.phone.look(), bench.phone.look(0xFFE0B090.toInt()), bench.phone.look(0xFF90A0C0.toInt())), memory = Memory(l, "item-number000000", today - 30))
            other.e.chats.send(me, "", listOf(other.look(0xFFC0A0B0.toInt())), memory = Memory(l, "item-number000001"))
            until("the picture") { e.dao.latest(other.id, 9).any { !it.message.mine && it.files.singleOrNull()?.state == app.relay.core.FileState.READY } }
            e.chats.putItem(e.dao.list(l)!!, e.dao.allItems(l).first { it.id.endsWith("1") }) { it.copy(done = true) }
        }
        fun look(what: String) { rule.shot("journal/$name-$what"); assertEquals("$name $what", emptyList<String>(), rule.stumbles()) }
        go(Page.OneList(l, other.id)); rule.see("Climb the hill"); look("list")
        go(Page.Journal(other.id, l)); rule.see("Add to a thing"); look("whole")
        go(Page.Journal(other.id, l, "item-number000000")); rule.see("Cold, and wonderful"); look("thing")
        go(Page.Journal(other.id, l, "item-number000002")); rule.see("No photos or words yet"); look("empty"); rule.tap("Words"); rule.see("How was it?"); look("words")
        go(Page.Lists); rule.see("One day"); look("lists")
        rule.runOnUiThread { nav.talk(other.id) }; rule.see("One day: Climb the hill"); look("chat")
    }
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun looksLight() = scene(false, "light")
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun looksDark() = scene(true, "dark")
    @Config(qualifiers = "w320dp-h640dp-xhdpi") @Test fun looksOnASmallPhone() = scene(false, "small")
    @Config(qualifiers = "w412dp-h892dp-xhdpi", fontScale = 2f) @Test fun looksWithLargeText() = scene(false, "large")
}
