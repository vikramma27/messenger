package app.relay

import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import app.relay.calls.Call
import app.relay.calls.CallScreen
import app.relay.calls.LocalFilm
import app.relay.calls.Place
import app.relay.calls.Seat
import app.relay.calls.Stage
import app.relay.core.Asking
import app.relay.core.Ballot
import app.relay.core.Bond
import app.relay.core.CallEnd
import app.relay.core.CallRow
import app.relay.core.Chat
import app.relay.core.ChatKind
import app.relay.core.Contact
import app.relay.core.Engine
import app.relay.core.Kv
import app.relay.core.Meet
import app.relay.core.Member
import app.relay.core.Message
import app.relay.core.Phone
import app.relay.core.Poll
import app.relay.core.Relay
import app.relay.core.SendState
import app.relay.core.Theme
import app.relay.core.join
import app.relay.core.json
import app.relay.ui.Acts
import app.relay.ui.AppTheme
import app.relay.ui.Chapter
import app.relay.ui.LocalActs
import app.relay.ui.LocalHaptics
import app.relay.ui.MyPart
import app.relay.ui.MyRing
import app.relay.ui.OnboardingView
import app.relay.ui.Page
import app.relay.ui.PersonFace
import app.relay.ui.Spot
import app.relay.ui.StatusActs
import app.relay.ui.StatusBoard
import app.relay.ui.StatusBoardState
import app.relay.ui.StatusCard
import app.relay.ui.Story
import app.relay.ui.TopBar
import app.relay.ui.Turns
import app.relay.ui.Ui
import app.relay.ui.Wallcloth
import app.relay.ui.Walls
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The pages of people and talks, each by day, by night, on the smallest phone at night and there with the largest letters. */
@RunWith(RobolectricTestRunner::class)
class NinePeopleTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val nav get() = rule.activity.nav!!
    private val me get() = e.me.value!!.id
    private lateinit var relay: Relay
    private val hour = 3_600_000L
    private val low get() = rule.activity.resources.configuration.screenWidthDp < 340

    @Before fun setUp() { relay = Relay() }
    @After fun tearDown() { phones.forEach { it.close() }; app.graph.calls.now.value = null; app.phone.close(); relay.close() }

    private fun begin() {
        rule.work { e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true, backupNoted = true, theme = Theme.LIGHT) } }
        rule.see("Chats")
    }
    /** The first ones have an account: of anybody else the service says that they are gone, and their chat says it, too. */
    private val phones = ArrayList<Phone>()
    private fun real(n: Int) { rule.work { for (i in phones.size until n) phones += relay.join(names[i], handles[i]) } }
    private fun id(i: Int) = phones.getOrNull(i)?.id ?: "guest-$i-".padEnd(26, 'x')
    private fun go(p: Page) { rule.runOnUiThread { nav.home(); nav.go(p) }; rule.waitForIdle() }
    private fun look(theme: Int, scale: Float = 1f) { rule.work { e.save { it.copy(theme = theme, textScale = scale) } }; rule.waitForIdle() }

    private val looks get() = if (low) listOf(Theme.DARK to 1f, Theme.LIGHT to 2f) else listOf(Theme.LIGHT to 1f, Theme.DARK to 1f)
    private fun called(name: String, theme: Int, scale: Float) = "nine-$name-${if (low) "small-" else ""}${if (theme == Theme.LIGHT) (if (scale > 1f) "large" else "light") else "dark"}"

    /** The page as it stands: light and dark, or on the smallest phone dark and with the largest letters. */
    private fun both(name: String, text: String? = null, scroll: Boolean = false) {
        for ((theme, scale) in looks) {
            look(theme, scale); if (scroll) rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text!!, substring = true)); if (text != null) rule.see(text)
            rule.shot(called(name, theme, scale))
            assertEquals("$name, letters $scale: nothing is broken", emptyList<String>(), rule.stumbles())
        }
        look(Theme.LIGHT)
    }

    private var shows = 0
    private fun show(theme: Int, scale: Float = 1f, content: @Composable () -> Unit) {
        val n = ++shows; val acts = Acts(app.graph, app.graph.scope)
        rule.runOnUiThread { rule.activity.setContent { AppTheme(theme, scale, true) { CompositionLocalProvider(LocalActs provides acts, LocalHaptics provides false) { androidx.compose.runtime.key(n) { content() } } } } }
        rule.waitForIdle()
    }
    /** [make] is asked anew for each picture, outside of the drawing. */
    private fun <T> drawn(name: String, make: () -> T, check: () -> Unit = {}, content: @Composable (T) -> Unit) {
        for ((theme, scale) in looks) { val x = make(); show(theme, scale) { content(x) }; check(); rule.shot(called(name, theme, scale)) }
    }

    private val names = listOf("Contact", "Host", "Guest", "Player", "Guest Two", "Player Two")
    private val handles = listOf("contact_one", "host_one", "guest_one", "player_one", "guest_two", "player_two")
    private val said = listOf("The boat leaves at nine.", "I bring the map and the bread.", "See you at the lake", "Is there still room for one?", "The light was on all night.", "That was a long way home.")
    /** Six people one has written with; the first and the fourth have something new. */
    private fun chats(archived: Boolean = false) { real(names.size); rule.work { val t = e.now(); e.tx { for (i in names.indices) {
        val fresh = if (i == 0) 3 else if (i == 3) 1 else 0; var last = 0L; val at = t - (i * 5 + 1) * hour
        put(Contact(id(i), names[i], handles[i], bond = Bond.FRIEND))
        for (k in 0..3) last = add(Message(guid = "m-$i-$k", chat = id(i), sender = id(i), mine = false, at = at + k * 60_000, body = said[(i + k) % said.size], state = SendState.DELIVERED, read = k < 4 - fresh))
        // Three finds in one chat, below each other; the last one is long, and the word breaks into its second line.
        if (i == 1) for ((k, x) in listOf("The lake is still cold.", "Nobody was at the lake.", "When the wind had gone and all the boats were in, the whole lake lay there like glass until the evening.").withIndex()) last = add(Message(guid = "x-$k", chat = id(1), sender = if (k == 1) me else id(1), mine = k == 1, at = at + 200_000 + k * 60_000, body = x, state = SendState.READ))
        put(Chat(id(i), ChatKind.DIRECT, unread = fresh, lastAt = at + 180_000, lastId = last, archived = archived))
    } } } }
    private fun group(n: Int): String { val g = rule.work { e.tx { put(Contact(id(0), names[0], "guest_0", bond = Bond.FRIEND)) }; e.chats.createGroup("Kites over the lake", emptyList()) }
        rule.work { e.tx { for (i in 0 until n) { put(Contact(id(i), if (i < names.size) names[i] else "${listOf("Contact", "Guest", "Host", "Player")[i % 4]} $i", "guest_$i", bond = Bond.FRIEND)); put(Member(g, id(i), i == 2)) } } }; return g }

    // ---- C7: a chat, and the thread that shows how far one has read

    private fun reading() {
        begin(); real(1); val t = e.now()
        rule.work { e.tx {
            put(Contact(id(0), "Contact", "guest_0", bond = Bond.FRIEND)); var last = 0L
            for (k in 0 until 40) last = add(Message(guid = "m-$k", chat = id(0), sender = if (k < 26 && k % 3 == 0) me else id(0), mine = k < 26 && k % 3 == 0, at = t - (41 - k) * 600_000L, body = "${k + 1}. " + said[k % said.size], state = SendState.READ, read = k < 26, pinned = if (k == 3) t else 0))
            put(Chat(id(0), ChatKind.DIRECT, unread = 14, lastAt = t - 600_000, lastId = last))
        } }
        look(if (low) Theme.DARK else Theme.LIGHT); go(Page.Talk(id(0))); rule.see("27. "); rule.shot("nine-chat-${if (low) "small-" else ""}before")
        rule.mainClock.advanceTimeBy(1_500); both("chat", "Pinned")
        for ((theme, scale) in looks) { look(theme, scale); assertTrue("name and state are whole in the bar at $scale", rule.uncut("Contact") && rule.uncut("Encrypted")); assertEquals("at $scale", emptyList<String>(), rule.crooked()) }
        rule.work { Walls.of(app).set(id(0), Wallcloth.KNOTS, null) }; both("chat-wall", "Pinned"); rule.work { Walls.of(app).clear(id(0)) }
        assertEquals(emptyList<String>(), rule.crooked())
    }
    @Test fun aChatWithNewMessages() = reading()
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun aChatWithNewMessagesOnTheSmallestPhone() = reading()

    // ---- C10, C11: a poll and an event, while they are written and in the chat

    private suspend fun poll(g: String, p: Poll): String { e.chats.sendPoll(g, p); return e.dao.latest(g, 5).first { it.message.body == p.question }.message.guid }
    private fun cards() {
        begin(); val g = group(5); val t = e.now()
        rule.work {
            val open = poll(g, Poll("Where do we go on Sunday?", listOf("The hills", "The lake", "The old mill by the river")))
            e.tx { for ((i, p) in listOf(0 to "0", 1 to "1", 2 to "1", 3 to "1")) put(Ballot(open, id(i), p)) }
            val shut = poll(g, Poll("Who brings the bread?", listOf("Contact", "Host", "Guest")))
            e.tx { for ((i, p) in listOf(0 to "2", 1 to "2", 2 to "0", 3 to "2")) put(Ballot(shut, id(i), p)) }
            e.chats.closePoll(e.dao.message(shut)!!)
        }
        go(Page.Talk(g)); rule.see("Who brings the bread?"); both("poll")
        for ((theme, scale) in looks) { look(theme, scale); bar(scale) }
        // Somebody else asked, it is over, and two choices are equal: both are tied.
        rule.work { e.tx {
            val m = latest(g, 5).first { it.message.body == "Who brings the bread?" }.message; val ask = "Which boat do we take?"
            add(m.copy(id = 0, guid = "tie", sender = id(1), mine = false, at = m.at + 1_000, body = ask, extra = m.extra.replace(m.body, ask).replace("\"Contact\"", "\"The early one\"").replace("\"Host\"", "\"The late one\"").replace("\"Guest\"", "\"None\""), state = SendState.READ))
            for ((i, p) in listOf(0 to "0", 1 to "1", 2 to "0", 3 to "1")) put(Ballot("tie", id(i), p))
        } }
        rule.see("Which boat do we take?"); both("poll-tie", "Which boat do we take?")
        rule.work {
            val far = e.chats.sendMeet(g, Meet("Picnic by the lake", t + 26 * hour, t + 29 * hour, "The old boat house", "Bring something warm."))
            e.tx { for ((i, p) in listOf(0 to "0", 1 to "1", 2 to "0", 3 to "2")) put(Ballot(far, id(i), p)) }
        }
        rule.see("Picnic by the lake"); both("event")
        rule.work { val gone = e.chats.sendMeet(g, Meet("The first swim", t + 60_000)); e.tx { for (i in 0..2) put(Ballot(gone, id(i), "0")); message(gone)!!.let { m -> update(m.copy(extra = m.extra.replace("${t + 60_000}", "${t - 50 * hour}"))) } } }
        rule.see("The first swim"); both("event-over")
    }
    @Test fun pollsAndEventsInAChat() = cards()
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun pollsAndEventsOnTheSmallestPhone() = cards()
    /** The name in the bar is read whole, and with usual letters the bar is no higher for it: the arrow stands in its middle. */
    private fun bar(scale: Float): Float {
        assertTrue("the name of the group is whole in the bar at $scale", rule.uncut("Kites over the lake") && rule.uncut("6 members"))
        val high = rule.onNode(hasContentDescription("Back")).fetchSemanticsNode().boundsInRoot.center.y * 2 / rule.activity.resources.displayMetrics.density
        if (scale == 1f) assertTrue("the bar is $high dp high", high <= 65f)
        // How wide the same letter stands in both lines: the size in the style is the one that was asked for, not the one it became.
        fun letter(words: String): Float { val all = mutableListOf<androidx.compose.ui.text.TextLayoutResult>(); rule.onAllNodes(hasText(words, substring = true), useUnmergedTree = true).fetchSemanticsNodes().first().config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult].action!!(all); return all[0].getBoundingBox(words.indexOf('e')).width }
        assertTrue("an e in the name is ${letter("Kites over the lake")} wide, below it ${letter("6 members")}", letter("6 members") < letter("Kites over the lake"))
        if (scale == 2f) { assertTrue("and it does not become tiny to have more words", letter("6 members") > letter("Kites over the lake") * 0.68f); assertTrue(rule.onAllNodes(hasText("6 members · Encrypted", substring = true)).fetchSemanticsNodes(false).isEmpty()) }
        return letter("Kites over the lake")
    }
    /** The name of a group in the bar, beside two keys for calls: whole on a narrow phone with every size of letters, and larger with larger ones. */
    @Config(qualifiers = "w360dp-h640dp-xhdpi") @Test fun theNameOfAGroupInTheBar() {
        begin(); val g = group(5); go(Page.Talk(g)); rule.see("6 members"); val wide = mutableListOf<Float>()
        for ((theme, scale) in listOf(Theme.LIGHT to 1f, Theme.DARK to 1f, Theme.LIGHT to 2f)) {
            look(theme, scale); rule.shot("nine-bar-${if (scale > 1f) "large" else if (theme == Theme.LIGHT) "light" else "dark"}")
            wide += bar(scale)
        }
        assertTrue("the name grows with the letters: an e is ${wide[0]} wide, then ${wide[2]}", wide[2] >= wide[0] * 1.15f)
    }

    private fun forms() {
        begin(); chats(); go(Page.Meeting(id(0))); rule.see("Your event"); both("event-new", "Your event")
        rule.write("What is it?", "Picnic by the lake"); rule.see("Tap to change the time")
        rule.holds("the card says it as well") { rule.onNodeWithTag("event-card").fetchSemanticsNode(); rule.onAllNodes(hasText("Picnic by the lake", substring = true)).fetchSemanticsNodes(false).size >= 2 }
        both("event-form", "Picnic by the lake")
        rule.keyboard(260); look(Theme.DARK); rule.shot("nine-event-form-${if (low) "small-" else ""}keyboard"); rule.keyboard(0); look(Theme.LIGHT)
        go(Page.Talk(id(0))); rule.tap("Attach"); rule.tap("Poll"); rule.write("Question", "Which boat?"); rule.write("Choice 1", "The early one"); rule.write("Choice 2", "The late one"); rule.see("Choice 3")
        look(if (low) Theme.DARK else Theme.LIGHT); rule.shot("nine-poll-form-${if (low) "small-dark" else "light"}")
    }
    @Test fun theFormsShowWhatTheOthersGet() = forms()
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun theFormsOnTheSmallestPhone() = forms()

    // ---- C12: the status board

    private fun board() {
        val now = System.currentTimeMillis()
        val people = listOf(
            StatusCard("c1", "Contact", null, 3, 2, now - hour, false, "Look at this light", 2, ats = listOf(now - 20 * hour, now - 9 * hour, now - hour)),
            StatusCard("c2", "Guest", null, 1, 1, now - 22 * hour, false, "Nearly gone", 4, ats = listOf(now - 22 * hour)),
            StatusCard("c3", "Host", null, 2, 0, now - 5 * hour, false, "The boats are in", 5, ats = listOf(now - 12 * hour, now - 5 * hour)),
        )
        val mine = StatusBoardState(listOf(MyPart("m1", "Hello", 3, null, 4, 2, false, now - 14 * hour), MyPart("m2", "Fog over the lake", 1, null, 2, 0, false, now - 3 * hour)), emptyList(), people, "All contacts", 0, PersonFace("me", "Local User", null), MyRing(2, now - 3 * hour, now + 21 * hour, now, viewers = listOf(Contact("c1", name = "Contact")), news = false))
        val none = StatusBoardState(emptyList(), emptyList(), people, "All contacts", 0, PersonFace("me", "Local User", null), null, now)
        val heights = ArrayList<Float>()
        for ((name, s) in listOf("status" to mine, "status-none" to none)) drawn(name, { s }, { heights += rule.onNodeWithTag("my-day").fetchSemanticsNode().size.height.toFloat() }) { x ->
            Box(Modifier.fillMaxSize().background(Ui.c.bg)) { StatusBoard(x, StatusActs(), head = { TopBar("Status", line = it) }) }
        }
        if (low) { show(Theme.DARK) { Box(Modifier.fillMaxSize().background(Ui.c.bg)) { StatusBoard(mine, StatusActs(), head = { TopBar("Status", line = it) }) } }; rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasContentDescription("Guest", substring = true)); rule.shot("nine-status-small-people") }
        assertEquals("the thread of the day has the same room with a status and without", heights.take(2), heights.drop(2))
    }
    @Test fun theDayOfAStatus() = board()
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun theDayOfAStatusOnTheSmallestPhone() = board()

    // ---- C14, C15: a call of many

    private fun crowd(n: Int, video: Boolean) = Call("c7", "big", true, false, id(1), "Weekend circle", null, System.currentTimeMillis(), video).also { c ->
        for (i in 1 until n) c.seats += Seat("g$i", listOf("Guest", "Contact", "Player", "Host")[i % 4] + " $i", null).also { it.place = if (i == 9 || i == 17) Place.ASKED else Place.ON; it.device = i; it.muted = i % 5 == 0; if (video && i % 3 != 0) { it.camera = true; it.picture = "picture of $i" } }
        c.stage = Stage.ON; c.muted = true
        for (i in listOf(1, 6)) c.seats.getOrNull(i)?.voice?.let { v -> repeat(12) { v.add(0.8f) } }
    }
    private fun calls() {
        drawn("call-voices", { crowd(32, false) }, { rule.see("Weekend circle"); assertTrue("everybody is one touch away", rule.words().contains(" more")) }) { CallScreen(it, false, false, {}, {}) }
        drawn("call-nine", { crowd(9, false) }, { rule.see("Weekend circle") }) { CallScreen(it, false, false, {}, {}) }
        drawn("call-films", { crowd(8, true) }, { rule.see("You") }) { CallScreen(it, false, false, {}, {}) }
    }
    @Test fun aCallOfMany() = calls()
    /** Bright pictures, as by a window: the seam has to be seen on them as well as on dark ones. */
    private val bright: @Composable (Any?, Boolean, Modifier) -> Unit = { who, _, m -> androidx.compose.foundation.Canvas(m) {
        val k = (who.hashCode() and 3) * 0.02f
        drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0.98f - k, 0.98f, 1f), Color(1f, 0.95f - k, 0.86f))))
        val r = size.minDimension * 0.2f; val at = androidx.compose.ui.geometry.Offset(size.width / 2, size.height * 0.36f)
        drawCircle(Color(0xFFE9C7A8), r, at); drawCircle(Color(0xFFF3F0E8), r * 2f, at.copy(y = at.y + r * 3f))
    } }
    private fun brightCall() = drawn("call-bright", { crowd(8, true) }, { rule.see("You") }) { CompositionLocalProvider(LocalFilm provides bright) { CallScreen(it, false, false, {}, {}) } }
    @Test fun aCallWithBrightPictures() = brightCall()
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun aCallWithBrightPicturesOnTheSmallestPhone() = brightCall()
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun aCallOfManyOnTheSmallestPhone() = calls()

    // ---- C3, C4, C5, C6: the lists

    private fun lists() {
        begin(); chats(); rule.see("Contact"); both("list", "Contact")
        rule.tap("Search"); rule.write("Search chats and messages", "lake"); rule.see("MESSAGES"); both("search", "MESSAGES")
        for ((theme, scale) in looks) { // the seam of the cloth runs clear below the field, and there is one
            look(theme, scale); val at = rule.onAllNodes(hasSetTextAction()).onLast().fetchSemanticsNode().boundsInRoot; val dp = rule.activity.resources.displayMetrics.density
            val b = android.graphics.BitmapFactory.decodeFile("build/shots/${called("search", theme, scale)}.png")
            fun thread(from: Float, to: Float) = ((at.bottom + from * dp).toInt()..(at.bottom + to * dp).toInt()).sumOf { y -> ((at.left + 24 * dp).toInt()..(at.right - 24 * dp).toInt()).count { x -> android.graphics.Color.blue(b.getPixel(x, y)) > 110 } }
            assertEquals("letters $scale: nothing of the seam at the field", 0, thread(0.5f, 1.2f)); assertTrue("letters $scale: the seam is below it", thread(1.2f, 10f) > 100)
        }
        look(Theme.LIGHT)
        // Whatever the size of the letters: what was found is read whole, also far inside a long message.
        val laid = ArrayList<androidx.compose.ui.text.TextLayoutResult>()
        for (n in rule.onAllNodes(hasText("the whole lake", substring = true), useUnmergedTree = true).fetchSemanticsNodes(false)) n.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult)?.action?.invoke(laid)
        assertTrue("the found word is whole", laid.isNotEmpty() && laid.all { l -> l.getLineEnd(l.lineCount - 1, visibleEnd = true) >= l.layoutInput.text.text.indexOf("the whole lake") + 14 })
    }
    @Test fun theListAndWhatIsFoundInIt() = lists()
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun theListOnTheSmallestPhone() = lists()

    private fun empty() {
        begin(); rule.work { e.tx { put(Contact(id(1), "Guest", "guest_1", bond = Bond.ASKED)) } }
        rule.see("Waiting for Guest"); both("empty-notice", "Waiting for Guest")
        for (t in listOf("Invite someone", "Scan their invitation")) { rule.see(t); assertTrue("$t is read to its end", rule.uncut(t)) }
        rule.work { e.tx { put(Contact(id(2), "Player", "guest_2", bond = Bond.ASKING, hello = "We met at the lake on Sunday.")); put(Contact(id(3), "Host", "guest_3", bond = Bond.ASKING)) } }
        go(Page.Asked); rule.see("Accept"); both("asked", "Accept")
    }
    @Test fun theEmptyListWithANotice() = empty()
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun theEmptyListWithANoticeOnTheSmallestPhone() = empty()

    private fun away() { begin(); chats(true); go(Page.Archive()); rule.see("Player"); both("archive", "Player") }
    @Test fun whatIsPutAway() = away()
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun whatIsPutAwayOnTheSmallestPhone() = away()

    // ---- C9: the time of a chat

    private fun seek() {
        begin(); real(1); val t = e.now(); val day = Engine.DAY
        rule.work { e.tx {
            put(Contact(id(0), "Contact", "guest_0", bond = Bond.FRIEND)); var last = 0L
            for (k in 0 until 60) last = add(Message(guid = "m-$k", chat = id(0), sender = id(0), mine = false, at = t - (366 - k * 6) * day, body = if (k in listOf(2, 5, 6, 14, 15, 16, 27, 33, 40, 41, 48, 52, 57, 59)) "The lake is calm, day $k." else "Nothing new, day $k.", state = SendState.READ))
            put(Chat(id(0), ChatKind.DIRECT, lastAt = t - 12 * day, lastId = last))
        } }
        go(Page.Talk(id(0), "m-33", find = "lake")); rule.see("7 of 14"); rule.see("day 33"); rule.shot("nine-seek-${if (low) "small-" else ""}open")
        // As it is while one types: the keyboard is up, and the messages get the room of the field below.
        rule.keyboard(if (low) 230 else 280); rule.write("Search in this chat", "lak"); rule.write("Search in this chat", "lake"); rule.tap("Older"); rule.see("8 of 14"); rule.see("day 27"); both("seek", "8 of 14")
        val on = rule.onNodeWithTag("seek-thread", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        rule.write("Search in this chat", "harbour"); rule.see("Nothing found")
        assertEquals("nothing jumps when nothing is found", on, rule.onNodeWithTag("seek-thread", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot)
        rule.shot("nine-seek-${if (low) "small-" else ""}none"); rule.keyboard(0)
    }
    @Test fun whereInTheLifeOfAChat() = seek()
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun whereInTheLifeOfAChatOnTheSmallestPhone() = seek()

    // ---- C13: the calls

    private fun called() {
        begin(); chats(); val t = e.now(); val min = 60_000L
        rule.work {
            // A day of its own, whatever time it is: noon of yesterday, and two days before.
            val noon = java.time.LocalDate.now().minusDays(1).atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            suspend fun put(k: Int, who: Int, at: Long, long: Long, mine: Boolean, end: Int = CallEnd.DONE, video: Boolean = false) = e.chats.saveCall(CallRow("k$k", id(who), if (mine) me else id(who), mine, video, at, if (end == CallEnd.DONE) at + 1_000 else 0, at + 1_000 + long, end, true))
            put(0, 0, t - 60_000, 30_000, true, CallEnd.UNANSWERED)
            put(1, 0, noon, 2 * min, false); put(2, 1, noon - 40 * min, 50 * min, true, video = true); put(3, 2, noon - 90 * min, 0, false, CallEnd.MISSED)
            put(4, 3, noon - 4 * Engine.DAY, 6 * min, false); put(5, 4, noon - 4 * Engine.DAY - hour, 65 * min, false); put(6, 5, noon - 4 * Engine.DAY - 3 * hour, 14 * min, true)
        }
        rule.runOnUiThread { nav.home(); nav.tab = Spot.CALLS }; rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Yesterday", substring = true)); rule.see("3 calls, 52 min"); both("calls", "50 min", scroll = true)
        for (x in listOf("2 min", "50 min")) { rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(x)); assertTrue("$x is read to its end", rule.uncut(x)) }
        assertEquals(emptyList<String>(), rule.crooked())
    }
    @Test fun theDaysOfTheCalls() = called()
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun theDaysOfTheCallsOnTheSmallestPhone() = called()

    // ---- C16, C17: a group and its link

    private fun members() {
        begin(); val g = group(60); go(Page.Members(g)); rule.see("You"); both("members", "You")
        rule.write("Search", "guest 1"); rule.see("Guest 13"); both("members-found", "Guest 13")
    }
    @Test fun theMembersOfAGroup() = members()
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun theMembersOfAGroupOnTheSmallestPhone() = members()

    private fun link() {
        begin(); val g = group(4)
        fun open() { go(Page.Info(g)); rule.tap("Link"); rule.see("Invite with a link") }
        open(); rule.see("Make a link"); rule.onNodeWithTag("link-off", useUnmergedTree = true).fetchSemanticsNode(); both("link-off", "Make a link")
        rule.work { e.joins.make(g) }; open(); rule.onNodeWithTag("link-on", useUnmergedTree = true).fetchSemanticsNode(); both("link-on", "Switch off")
        rule.work { e.tx { for (i in 70..94) put(Kv("gask/$g/${id(i)}", json.encodeToString(Asking.serializer(), Asking(id(i), "Guest $i", "guest_$i", "", e.now() + i)).encodeToByteArray())) } }
        open(); rule.see("25 people ask to join")
        rule.holds("the way to let them all in is in sight without scrolling") { val all = rule.onAllNodes(hasText("Let all 25 in")).fetchSemanticsNodes(false).singleOrNull(); all != null && all.boundsInRoot.height >= all.size.height - 1 }
        both("link-asking", "Let all 25 in")
    }
    @Test fun theLinkOfAGroup() = link()
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun theLinkOfAGroupOnTheSmallestPhone() = link()

    // ---- C2: what the app asks for, in the light of a lamp

    private fun lamps() {
        val s = Story(Chapter.REACH, name = "Local User", handle = "local_user", dye = 4, me = "local-user-id")
        for (i in 0..3) { show(Theme.DARK) { OnboardingView(s.copy(station = i), Turns()) }; rule.mainClock.advanceTimeBy(3_000); rule.shot("nine-reach-${if (low) "small-" else ""}$i-dark") }
        show(Theme.LIGHT) { OnboardingView(s.copy(station = 1), Turns()) }; rule.mainClock.advanceTimeBy(3_000); rule.shot("nine-reach-${if (low) "small-" else ""}1-light")
    }
    @Test fun theFourPlaysAtNight() = lamps()
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun theFourPlaysAtNightOnTheSmallestPhone() = lamps()
}
