package app.relay

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performTouchInput
import app.relay.ui.LocalHaptics
import app.relay.ui.LocalActs
import app.relay.ui.AppTheme
import app.relay.ui.Acts
import app.relay.calls.Stage
import app.relay.calls.Seat
import app.relay.calls.Place
import app.relay.calls.CallScreen
import app.relay.calls.Call
import androidx.compose.runtime.CompositionLocalProvider
import androidx.activity.compose.setContent
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import app.relay.core.CallEnd
import app.relay.core.CallRow
import app.relay.core.FileKind
import app.relay.core.Online
import app.relay.core.FileState
import app.relay.core.ListItem
import app.relay.core.Phone
import app.relay.core.Place as Where
import app.relay.core.Poll
import app.relay.core.Relay
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.newId
import app.relay.core.online
import app.relay.core.until
import app.relay.ui.Page
import app.relay.ui.Spot
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import androidx.core.view.WindowCompat
import app.relay.calls.CallActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A person's way through the app: the first start, a conversation, and every page once with real data. */
@RunWith(RobolectricTestRunner::class)
class TourTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private lateinit var relay: Relay
    private lateinit var other: Phone

    @Before fun setUp() { relay = Relay(); other = runBlocking { relay.join("Contact", "contact_one") } }
    @After fun tearDown() { other.close(); app.phone.close(); relay.close() }

    /** The first start, as a person does it. */
    private fun begin() {
        app.graph.home = relay.door()
        rule.see("Begin")
        rule.shot("01-welcome")
        rule.tap("I have an invitation")
        rule.tap("Paste the link")
        rule.write("Invitation link", "https://example.com/")
        rule.tap("Continue")
        rule.see("not an invitation")
        rule.shot("02-invitation")
        rule.tap("Back")
        rule.tap("Back")
        rule.tap("Begin")
        rule.see("Make your mark")
        rule.write("Your name", "Local User")
        rule.write("Handle", "local_user")
        rule.shot("03-mark")
        rule.tap("Continue")
        rule.see("Let it reach you")
        rule.shot("04-permissions")
        rule.tap("Start")
        rule.see("No threads yet")
        rule.shot("05-home-empty")
    }

    @Test fun firstStartAndFirstTalk() {
        begin()
        runBlocking { befriend(app.phone, other) }
        rule.tap("Contact")
        rule.write("Message", "Hello there")
        rule.tap("Send")
        runBlocking { until("arrives") { other.text(me).any { it.body == "Hello there" } } }
        runBlocking { other.e.chats.send(me, "Hi! How are you?") }
        rule.see("Hi! How are you?")
        rule.shot("10-talk")
        rule.tap("Attach")
        rule.see("Send something")
        listOf("Gallery", "Camera", "Document", "Location", "Contact", "Audio", "Poll", "Event", "Sticker", "Drawing", "List", "Game", "Worlds").forEach { rule.see(it) }
        rule.shot("12-attach")
        rule.tap("Game")
        rule.see("Homeward")
        rule.shot("13-games")
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.talk(other.id) }
        rule.write("Message", "Good morning, *sunshine*")
        rule.tap("Send later")
        rule.see("Tomorrow")
        rule.shot("14-later")
        rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.talk(other.id) }
        rule.write("Message", "This is *bold*, _slanted_, ~gone~ and `code`")
        rule.tap("Send")
        runBlocking { until("formatted") { other.text(me).any { "slanted" in it.body } } }
        rule.shot("15-format")
        rule.tap("Back")
        rule.see("Chats")
        rule.shot("11-home")
    }

    /** A search hit or a pinned message opens at its place, not at the end; and a long press on what lies inside a message is meant for the message. */
    @Test fun opensAtAMessageAndHoldsAnywhere() {
        begin()
        val (early, late) = runBlocking {
            befriend(app.phone, other)
            for (i in 1..45) other.e.chats.send(me, "Line number $i")
            until("all lines") { e.dao.latest(other.id, 100).count { it.message.body.startsWith("Line") } == 45 }
            val lines = e.dao.latest(other.id, 100).map { it.message }
            lines.first { it.body == "Line number 7" } to lines.first { it.body == "Line number 44" }
        }
        rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.go(Page.Talk(other.id, early.guid)) }
        rule.see("Line number 7"); rule.shot("16-jump")
        rule.onNode(hasContentDescription("Line number 7,", substring = true)).assertIsDisplayed()
        rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.talk(other.id) }
        rule.see("Line number 45")
        runBlocking { e.chats.send(other.id, "This one has a quote", reply = late) }
        rule.see("This one has a quote")
        // Only the quote shows its words as a text of its own; what a message says is in its description.
        val quote = rule.onAllNodesWithText("Line number 44", useUnmergedTree = true)
        fun lowest() = quote.fetchSemanticsNodes(false).withIndex().filter { it.value.size.height > 0 }.maxByOrNull { it.value.positionInRoot.y }?.index
        rule.waitUntil(10_000) { lowest() != null }
        quote[lowest()!!].performTouchInput { longClick() }
        rule.see("Remind me")
        rule.shot("17-hold")
    }

    private val me get() = e.me.value!!.id

    /** From twenty new messages on the chat offers a summary, and only while the assistant is on. One tap leads to it. */
    @Test fun manyNewMessagesCanBeSummedUp() {
        begin()
        rule.work {
            befriend(app.phone, other)
            for (i in 1..24) other.e.chats.send(me, "Line number $i")
            until("all lines") { e.tx { unread(other.id).size } >= 24 }
        }
        rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.talk(other.id) }
        rule.see("new messages"); rule.waitForIdle()
        assertEquals("offered while the assistant is off", 0, rule.onAllNodesWithText("Sum up").fetchSemanticsNodes(false).size)
        rule.work { for (i in 25..48) other.e.chats.send(me, if (i == 33) "Can you bring the tickets tomorrow at 7?" else "Line number $i"); e.save { it.copy(ai = true) } }
        rule.runOnUiThread { rule.activity.nav!!.home() }
        rule.work { until("more lines") { e.tx { unread(other.id).size } >= 24 } }
        rule.runOnUiThread { rule.activity.nav!!.talk(other.id) }
        rule.see("Sum up"); rule.shot("18-sum-up"); rule.tap("Sum up")
        rule.see("tickets"); rule.shot("19-summed")
    }

    /** "Sent" and "delivered" can be milliseconds apart: the chat must never stay on the first of two changes. */
    @Test fun theChatFollowsEveryChange() {
        begin()
        val g = rule.work {
            befriend(app.phone, other)
            val first = e.chats.send(other.id, "Start")
            // A longer chat, so that reading its first page takes a while.
            e.tx { val m = message(first)!!; repeat(150) { add(m.copy(id = 0, guid = newId(), body = "Line $it", at = m.at - 1 - it)) } }
            first
        }
        rule.tap("Contact"); rule.see("Start")
        val stale = (0 until 80).filter { i ->
            rule.work {
                e.tx { update(message(g)!!.copy(body = "First $i")) }
                kotlinx.coroutines.delay(i.toLong())
                e.tx { update(message(g)!!.copy(body = "Then $i")) }
            }
            runCatching { rule.see("Then $i", 2) }.isFailure
        }
        assertEquals("changes the screen did not show", emptyList<Int>(), stale)
    }

    /** The service forgets a photo when everybody has it. Months later a tap still gets it back, from the other phone. */
    @Test fun anOldPhotoComesBackFromTheOtherPhone() {
        begin()
        val old = rule.work {
            befriend(app.phone, other)
            val px = java.io.ByteArrayOutputStream().also { o -> picture(640, 480).compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, o) }.toByteArray()
            val g = other.e.chats.send(me, "The place", listOf(other.e.media.prepare(FileKind.IMAGE, "image/jpeg", width = 640, height = 480) { it.write(px) }))
            until("here") { e.dao.files(g).singleOrNull()?.state == FileState.READY }
            until("forgotten by the service") { relay.count("blobs") == 0 }
            other.e.wanted.value = false
            until("away") { other.e.online.value == Online.OFF }
            e.media.free(e.dao.files(g))
            g
        }
        fun state() = e.dao.files(old).single().state
        rule.tap("Contact")
        rule.tap("Photo")
        rule.see("asked")
        assertEquals(FileState.ASKED, state())
        rule.shot("12-old-photo-asked")
        rule.work { other.e.wanted.value = true; until("back") { state() == FileState.READY } }
        rule.gone("Asking the other phones")
        rule.shot("13-old-photo-back")
        rule.tap("Photo")
        rule.shot("14-old-photo-open")
        rule.tap("Back")
        // Now nobody has it any more, and that is what it says.
        rule.work { other.e.media.free(other.e.dao.files(old)); e.media.free(e.dao.files(old)) }
        rule.see("Tap to load")
        rule.tap("Photo")
        rule.see("No phone has it any more")
        rule.tap("Photo")
        rule.see("No phone in this chat has this file any more")
        assertEquals(FileState.GONE, state())
        rule.shot("15-old-photo-gone")
        val gone = rule.work { e.dao.files(old).single().id }
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Viewer(gone, other.id)) }
        rule.see("No phone has it any more"); rule.see("Forward")
        rule.shot("15-old-photo-gone-viewer")
    }

    /** The top of a call is dyed, in day and night: clock and battery must be white there. The controls below follow the app's own theme, not the phone's. */
    @Test fun marksOnACallAreWhite() {
        begin()
        for (theme in listOf(Theme.LIGHT, Theme.DARK)) {
            runBlocking { e.save { it.copy(theme = theme) } }
            app.graph.calls.now.value = Call("c1", other.id, false, true, other.id, "Contact", null, e.now(), false).also { it.seats += Seat(other.id, "Contact", null) }
            val page = Robolectric.buildActivity(CallActivity::class.java).setup()
            rule.waitForIdle()
            val w = page.get().window
            val c = WindowCompat.getInsetsController(w, w.decorView)
            assertFalse("clock, theme $theme", c.isAppearanceLightStatusBars)
            assertEquals("below, theme $theme", theme == Theme.LIGHT, c.isAppearanceLightNavigationBars)
            app.graph.calls.now.value = null
            page.pause().stop().destroy()
        }
    }

    /** Every page with a field, with the keyboard up: the field is in sight, and between a field that stands at the bottom and the keyboard lies no empty strip. */
    @Test fun nothingIsLostOverTheKeyboard() = overTheKeyboard(300)

    /** The keyboard takes half of the smallest phone: there the assistant's own field lay behind it. */
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun nothingIsLostOverTheKeyboardOnTheSmallestPhone() = overTheKeyboard(275, "small-")
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 1.5f) @Test fun nothingIsLostOverTheKeyboardWithLargeLetters() = overTheKeyboard(275, "small-large-")
    @Config(qualifiers = "w640dp-h360dp-land-xhdpi") @Test fun nothingIsLostOverTheKeyboardOnAPhoneOnItsSide() = overTheKeyboard(190, "side-")

    private fun overTheKeyboard(high: Int, shots: String = "") {
        runBlocking { until("engine") { e.ready.value } }
        val group = rule.work { settle(Theme.LIGHT) }
        val list = runBlocking { e.dao.listsFlow(null).first() }.first()
        val nav = rule.activity.nav!!
        val m = app.resources.displayMetrics
        val top = m.heightPixels - high * m.density
        val bad = ArrayList<String>()
        val fields = hasSetTextAction()
        fun page(name: String, low: Boolean, go: () -> Unit) {
            rule.keyboard(0); go(); rule.waitForIdle()
            val n = try { rule.waitUntil(5_000) { rule.onAllNodes(fields).fetchSemanticsNodes(false).isNotEmpty() }; rule.onAllNodes(fields).fetchSemanticsNodes().size } catch (x: Throwable) { bad += "$name: no field. There is: ${rule.words().take(200)}"; return }
            for (i in 0 until n) {
                try { rule.onAllNodes(fields)[i].performScrollTo() } catch (_: AssertionError) { } // a finger moves the page to a field further down; one that stands fast needs no moving
                rule.onAllNodes(fields)[i].performClick(); rule.keyboard(high); rule.waitForIdle()
                val f = rule.onAllNodes(fields).fetchSemanticsNodes(false).getOrNull(i) ?: continue
                val b = f.boundsInRoot
                if (b.height < minOf(f.size.height.toFloat(), 24 * m.density) - 1 || b.bottom > top + 1) bad += "$name: field ${i + 1} lies behind the keyboard: ${b.top / m.density} to ${b.bottom / m.density} of ${top / m.density} dp"
                if (low && i == n - 1 && top - b.bottom > 44 * m.density) bad += "$name: ${((top - b.bottom) / m.density).toInt()} dp are empty between the field and the keyboard"
                if (i == 0) rule.shot("keyboard-$shots$name")
                rule.keyboard(0)
            }
        }
        fun to(p: Page) = rule.runOnUiThread { nav.home(); nav.go(p) }
        page("assistant", true) { rule.runOnUiThread { nav.home(); nav.tab = Spot.ASSISTANT } }
        page("search", false) { rule.runOnUiThread { nav.home(); nav.tab = Spot.CHATS }; rule.tap("Search") }
        page("talk", true) { to(Page.Talk(other.id)) }
        page("group", true) { to(Page.Talk(group)) }
        page("list", true) { to(Page.OneList(list.id)) }
        page("new-chat", false) { to(Page.NewChat) }
        page("new-group", false) { to(Page.NewGroup()) }
        page("edit-group", false) { to(Page.EditGroup(group)) }
        page("give-card", false) { to(Page.GiveCard(other.id)); rule.tap("Type it in") }
        page("meeting", false) { to(Page.Meeting(other.id)) }
        page("new-status", false) { to(Page.NewStatus(false)) }
        page("profile", false) { to(Page.Profile) }
        page("status-reply", true) { to(Page.Status(other.id)); rule.see("Reply to Contact") }
        page("search-in-chat", false) { to(Page.Talk(other.id)); rule.tap("More"); rule.tap("Search in this chat") }
        page("forward", false) { to(Page.Forward(listOf(e.dao.latest(other.id, 100).first { it.message.body.isNotEmpty() }.message.guid))) }
        page("reminder", false) { to(Page.Nudge(other.id)); rule.see("Remind of") }
        page("place", false) { to(Page.PickPlace(other.id)); rule.see("Send this point") }
        page("check-the-key", false) { to(Page.Backup); rule.tap("Use a folder"); rule.tap("I have written it down"); rule.see("Five letters and digits") }
        rule.work { app.graph.vault.create("258025") }
        page("vault-search", false) { to(Page.Vault); rule.see("Nothing here yet"); rule.tap("Search") }
        page("vault-note", false) { rule.tap("Add"); rule.tap("Note"); rule.see("Title") } // from the search: a vault that is left locks itself
        rule.keyboard(0)
        assertEquals("", bad.joinToString("\n"))
    }

    /** The code is made to be sent: on the smallest phone the ways to send it lay below the edge, and nothing said that there was more. */
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun anInvitationCanBeSentWithoutLookingForTheButton() = invitation("small", true)
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun anInvitationCanBeSentWithTheLargestLetters() = invitation("small-large", false)
    @Config(qualifiers = "w640dp-h360dp-land-xhdpi") @Test fun anInvitationCanBeSentOnAPhoneOnItsSide() = invitation("side", false)

    private fun invitation(name: String, code: Boolean) {
        begin()
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Invite()) }
        rule.see("Invitation code from"); rule.shot("invite-$name")
        for (t in listOf("Send as a link", "Copy", "New code")) assertTrue("$t is in sight: ${rule.words()}", rule.whole(t))
        val rows = listOf("Copy", "New code").map { rule.see(it).fetchSemanticsNode().size.height }
        assertEquals("each word in one line", rows[0], rows[1])
        val b = rule.see("Invitation code from").fetchSemanticsNode()
        if (code) assertTrue("the code too: ${b.boundsInRoot}, its size ${b.size}", b.boundsInRoot.height >= b.size.height - 1)
    }

    /** In a long page the field that is written in does not stand with its frame on the keyboard: a little of the page is seen between the two. */
    @Test fun aFieldInALongPageKeepsSomeAirOverTheKeyboard() {
        runBlocking { until("engine") { e.ready.value } }
        rule.work { settle(Theme.LIGHT) }
        val m = app.resources.displayMetrics; val high = 300; val top = m.heightPixels - high * m.density
        val fields = hasSetTextAction(); val bad = ArrayList<String>(); var pushed = 0
        for ((name, p) in listOf("profile" to Page.Profile, "event" to Page.Meeting(other.id))) {
            rule.keyboard(0); rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.go(p) }
            rule.waitUntil(5_000) { rule.onAllNodes(fields).fetchSemanticsNodes(false).isNotEmpty() }
            for (i in rule.onAllNodes(fields).fetchSemanticsNodes().indices) {
                rule.onAllNodes(fields)[i].performClick(); rule.waitForIdle()
                val before = rule.onAllNodes(fields).fetchSemanticsNodes(false)[i].boundsInRoot
                rule.keyboard(high)
                val b = rule.onAllNodes(fields).fetchSemanticsNodes(false)[i].boundsInRoot
                if (before.bottom > top) pushed++
                if (top - b.bottom < 10 * m.density) bad += "$name: field ${i + 1} ends ${((top - b.bottom) / m.density).toInt()} dp over the keyboard"
                rule.keyboard(0)
            }
        }
        assertEquals("", bad.joinToString("\n"))
        assertTrue("at least one field had to move for the keyboard", pushed > 0)
    }

    /** Opens every page with real data in it, in the light and the dark theme. A page that fails does not hide the next one. */
    private fun sweep(theme: Int, prefix: String) {
        runBlocking { until("engine") { e.ready.value } }
        val group = try { rule.work { settle(theme) } } catch (x: Throwable) { throw AssertionError("online ${e.online.value}, wanted ${e.wanted.value}, other ${other.e.online.value}, waiting ${runBlocking { other.e.dao.outboxFlow().first() }}", x) }
        val talk = e.dao.latest(other.id, 100)
        val photo = talk.flatMap { it.files }.first { it.kind == FileKind.IMAGE }
        val text = talk.first { it.message.mine && it.message.body.isNotEmpty() }.message
        val list = runBlocking { e.dao.listsFlow(null).first() }.first()
        val pages = linkedMapOf<String, Page?>(
            "talk" to Page.Talk(other.id), "group" to Page.Talk(group), "info" to Page.Info(other.id), "group-info" to Page.Info(group), "gallery" to Page.Gallery(other.id), "gallery-all" to Page.Gallery(null),
            "safety" to Page.Safety(other.id), "viewer" to Page.Viewer(photo.id, other.id), "message-info" to Page.MessageInfo(text.guid), "new-chat" to Page.NewChat, "new-group" to Page.NewGroup(), "edit-group" to Page.EditGroup(group),
            "invite" to Page.Invite(), "asked" to Page.Asked, "starred" to Page.Starred, "archive" to Page.Archive(), "waiting" to Page.Waiting(null), "give-card" to Page.GiveCard(other.id), "meeting" to Page.Meeting(other.id), "sketch" to Page.Sketch(other.id), "lists" to Page.Lists, "list" to Page.OneList(list.id), "reminders" to Page.Reminders,
            "status" to Page.Status(other.id), "new-status" to Page.NewStatus(false), "profile" to Page.Profile, "devices" to Page.Devices, "backup" to Page.Backup, "vault" to Page.Vault, "settings" to Page.Settings(),
        )
        listOf("privacy", "chats", "notifications", "calls", "delivery", "assistant", "look", "storage", "about").forEach { pages["settings-$it"] = Page.Settings(it) }
        val bad = ArrayList<String>()
        val hard = LinkedHashSet<String>()
        fun page(name: String, go: () -> Unit) = try { rule.runOnUiThread(go); rule.waitForIdle(); Thread.sleep(250); rule.shot("$prefix-$name"); (rule.stumbles() + rule.crooked()).forEach { hard += "$name: $it" }; println("PAGE $name: ${rule.words().take(600)}") } catch (x: Throwable) { bad += "$name: $x\n${x.stackTrace.take(12).joinToString("\n")}\n cause ${x.cause}" }
        val nav = rule.activity.nav!!
        Spot.entries.forEach { s -> page("tab-${s.name.lowercase()}") { nav.home(); nav.tab = s }; rule.see("You") } // one's own picture is at every place
        pages.forEach { (name, p) -> page(name) { nav.home(); nav.go(p!!) } }
        val acts = Acts(app.graph, app.graph.scope)
        fun call(name: String, group: Boolean = false, video: Boolean = false, set: Call.() -> Unit) = page("call-$name") {
            val c = Call("c1", if (group) "g" else other.id, group, name != "incoming", other.id, if (group) "Weekend circle" else "Contact", null, e.now(), video)
            c.seats += Seat(other.id, "Contact", null); if (group) c.seats += Seat("x", "Guest", null)
            c.set()
            rule.activity.setContent { AppTheme(theme, 1f, true) { CompositionLocalProvider(LocalActs provides acts, LocalHaptics provides false) { CallScreen(c, false, false, {}, {}, {}) } } }
        }
        call("incoming") { }
        call("calling") { seats[0].place = Place.RINGING }
        call("talking") { stage = Stage.ON; since = android.os.SystemClock.elapsedRealtime() - 64_000; seats.forEach { it.place = Place.ON; it.level = 0.7f } }
        call("group", group = true) { stage = Stage.ON; since = 1; muted = true; seats[0].place = Place.ON }
        call("over") { stage = Stage.OVER; note = "No answer" }
        if (bad.isNotEmpty()) throw AssertionError("${bad.size} pages failed:\n" + bad.joinToString("\n\n"))
        if (hard.isNotEmpty()) throw AssertionError("${hard.size} things without a name, too small to touch, or with crooked words:\n" + hard.joinToString("\n"))
    }

    /** An account with a bit of everything. Returns the group. */
    private suspend fun settle(theme: Int): String {
        e.wanted.value = true
        e.account.join(relay.door(), "local_user", "Local User")
        app.phone.online()
        befriend(app.phone, other)
        e.save { it.copy(introDone = true, theme = theme, ai = true) }
        other.e.chats.send(me, "Hey! Are you free on Saturday at 10:30?")
        until("first") { app.phone.text(other.id).size == 1 }
        val first = app.phone.text(other.id)[0]
        e.chats.send(other.id, "Yes, let us meet at the station.", reply = first)
        e.chats.react(first, "\uD83D\uDC4D")
        until("second") { other.text(me).size == 2 }
        other.e.chats.send(me, "நாளை பார்க்கலாம்! Bring *both* books and `the list`.")
        val px = java.io.ByteArrayOutputStream().also { o -> picture(640, 480).compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, o) }.toByteArray()
        other.e.chats.send(me, "The place", listOf(other.e.media.prepare(FileKind.IMAGE, "image/jpeg", width = 640, height = 480) { it.write(px) }))
        e.chats.send(other.id, "", listOf(e.media.prepare(FileKind.VOICE, "audio/mp4", millis = 14_000, wave = "3f7a9c5e2b8d4f6a") { it.write(ByteArray(2000)) }))
        e.chats.send(other.id, "", listOf(e.media.prepare(FileKind.FILE, "application/pdf", "Plan for the trip.pdf") { it.write(ByteArray(48_000)) }))
        val group = e.chats.createGroup("Weekend circle", listOf(other.id), "Trips and food")
        until("group there") { other.e.dao.chat(group) != null }
        e.chats.sendPoll(group, Poll("Where do we go?", listOf("The hills", "The beach", "Stay at home")))
        e.chats.sendPlace(group, Where(13.0827, 80.2707, 12f, "The station"))
        other.e.chats.send(group, "I can bring the food.")
        e.chats.schedule(other.id, e.now() + 50 * 3_600_000L, "Happy birthday! Lunch at twelve.")
        e.chats.schedule(other.id, e.now() + 9 * 3_600_000L, "Are you awake?")
        val list = e.chats.createList(group, "Things to bring")
        listOf("Water", "Fruit", "A map").forEachIndexed { i, t -> e.chats.putItem(e.dao.listsFlow(null).first().first { it.id == list }, ListItem(newId(), list, t, i == 0, i.toDouble(), e.now(), me)) }
        other.e.chats.postStory("A good morning to all", 1, null, 24, emptySet())
        e.chats.star(listOf(first), true)
        e.chats.saveCall(CallRow(newId(), other.id, other.id, false, false, e.now() - 3_600_000, end = CallEnd.MISSED))
        e.chats.saveCall(CallRow(newId(), other.id, me, true, true, e.now() - 7_200_000, e.now() - 7_190_000, e.now() - 6_800_000, CallEnd.DONE))
        until("all here") { app.phone.text(other.id).size >= 6 && e.dao.latest(other.id, 50).flatMap { it.files }.all { it.path != null } }
        return group
    }

    private fun picture(w: Int, h: Int) = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888).also { b ->
        val c = android.graphics.Canvas(b)
        val p = android.graphics.Paint().apply { shader = android.graphics.LinearGradient(0f, 0f, 0f, h.toFloat(), 0xFF7FB2E5.toInt(), 0xFFF6D7A7.toInt(), android.graphics.Shader.TileMode.CLAMP) }
        c.drawPaint(p)
        p.shader = null; p.color = 0xFF3B5D4A.toInt()
        c.drawCircle(w * 0.3f, h * 1.05f, h * 0.55f, p); p.color = 0xFF2F4A3B.toInt(); c.drawCircle(w * 0.8f, h * 1.1f, h * 0.6f, p)
    }

    @Test fun everyPageLight() = sweep(Theme.LIGHT, "light")
    /** Two panes side by side on a wide screen. */
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    @Test fun everyPageOnATablet() = sweep(Theme.LIGHT, "tablet")

    /** A small phone with letters of the usual size, by night: what fits on a usual one by a hair breaks here. */
    @Config(qualifiers = "w360dp-h592dp-xhdpi")
    @Test fun everyPageOnASmallPhone() = sweep(Theme.DARK, "small")

    /** Text at twice the size, on a narrow phone: nothing may be cut off or unreachable. */
    @Config(qualifiers = "w360dp-h740dp-xhdpi", fontScale = 2f)
    @Test fun everyPageWithLargeText() = sweep(Theme.LIGHT, "large")

    @Test fun everyPageDark() = sweep(Theme.DARK, "dark")
}
