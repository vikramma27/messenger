package app.relay

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Bond
import app.relay.core.Contact
import app.relay.core.Relay
import app.relay.core.Story
import app.relay.core.StoryViewer
import app.relay.core.befriend
import app.relay.core.join
import app.relay.ui.Page
import app.relay.ui.Spot
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Back, by gesture, key or arrow, returns to the place the person came from, as it was: also after turning the phone. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h560dp-xhdpi")
class BackWaysTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private lateinit var relay: Relay

    @Before fun setUp() { relay = Relay() }
    @After fun tearDown() { app.phone.close(); relay.close() }

    private fun signedIn() {
        rule.work { e.account.join(relay.door(), "guest_one", "Guest"); e.save { it.copy(introDone = true) } }
        rule.see("Chats")
    }
    private fun back() { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }
    private fun top() = rule.activity.nav!!.stack.last()
    private fun contact() = rule.work {
        e.tx { put(Contact("c1", name = "Contact", bond = Bond.FRIEND)) }
        e.chats.change("c1") { it }
    }

    /** The key stood at the end of a row that runs out of a narrow screen: nobody saw it. */
    @Config(qualifiers = "w320dp-h568dp-xhdpi")
    @Test fun aTimeCanBeTypedWithoutLookingForTheKey() {
        signedIn()
        val host = rule.work { relay.join("Host", "host_one") } // somebody the service knows: to anybody else nothing can be written
        rule.work { befriend(app.phone, host) }
        rule.runOnUiThread { rule.activity.nav!!.talk(host.id) }
        rule.write("Message", "Good morning")
        rule.tap("Send later")
        val key = rule.see("Type a time")
        rule.shot("later-narrow")
        val n = key.fetchSemanticsNode()
        assertEquals("only a part of the key is on the screen: ${n.boundsInRoot}, its size ${n.size}", n.size.width, Math.round(n.boundsInRoot.width))
        assertEquals("the key is cut at the bottom: ${n.boundsInRoot}, its size ${n.size}", n.size.height, Math.round(n.boundsInRoot.height))
        host.close()
    }

    @Test fun backFromAPageOfMyPageLandsOnMyPage() {
        signedIn()
        rule.tap("You")
        rule.see("Show my invitation")
        assertEquals(Page.You, top())
        rule.tap("Show my invitation")
        rule.see("Your invitation")
        back()
        rule.see("Show my invitation")
        assertEquals(Page.You, top())
        back()
        rule.see("Chats")
        assertEquals(Page.Home, top())
    }

    @Test fun myPageKeepsItsScrollPlace() {
        signedIn()
        rule.tap("You")
        rule.tap("Settings") // far down: the page scrolls to it
        assertEquals(Page.Settings(), top())
        back()
        assertEquals(Page.You, top())
        rule.onNode(hasText("Settings")).assertIsDisplayed() // still scrolled down, not at the top again
    }

    @Test fun myPageComesBackAfterTurningThePhone() {
        signedIn()
        rule.tap("You")
        rule.tap("Show my invitation")
        rule.activityRule.scenario.recreate()
        rule.see("Your invitation")
        back()
        rule.see("Show my invitation")
        assertEquals(Page.You, top())
    }

    @Test fun theSheetOfNewThingsIsThereAgainAfterBack() {
        signedIn()
        contact() // the button for new things shows once there is a chat
        rule.tap("New chat")
        rule.see("Scan an invitation")
        rule.tap("Temporary chat")
        rule.see("Temporary group")
        back()
        rule.see("Scan an invitation")
        assertEquals(Page.Home, top())
    }

    @Test fun aChatOpenedFromWhoSawMyStatusGoesBackToThatList() {
        signedIn()
        contact()
        val me = e.me.value!!.id
        val now = e.now()
        rule.work { e.tx { add(Story("s1", me, now, now + 86_400_000, "Hello", 0, true)); put(StoryViewer("s1", "c1", now)) } }
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Status(me, seen = true)) }
        rule.see("Seen by")
        rule.tap("Contact")
        assertEquals(Page.Talk("c1"), top())
        back()
        assertEquals(Page.Status(me, seen = true), top())
        rule.see("Seen by")
        rule.see("Contact")
    }

    @Test fun aStatusFromANotificationGoesBackToTheStatusPlace() {
        signedIn()
        contact()
        val now = e.now()
        rule.work { e.tx { add(Story("s2", "c1", now, now + 86_400_000, "Morning", 0, false)) } }
        rule.runOnUiThread { rule.activity.door.value = Door.Open("status/c1") }
        rule.waitUntil(10_000) { top() == Page.Status("c1") }
        assertEquals(Spot.STATUS, rule.activity.nav!!.tab)
        back()
        rule.waitUntil(10_000) { top() == Page.Home }
        assertEquals(Page.Home, top())
        assertEquals(Spot.STATUS, rule.activity.nav!!.tab)
    }
}
