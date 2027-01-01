package app.relay

import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Relay
import app.relay.core.online
import app.relay.ui.News
import app.relay.ui.Page
import app.relay.work.Counted
import app.relay.work.StepSource
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flow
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

/** "What is new": once after an update, never for somebody who has just begun, and later in the settings. */
@RunWith(RobolectricTestRunner::class)
class NewsTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private lateinit var relay: Relay

    @Before fun setUp() { quietRig(); relay = Relay() }
    @After fun tearDown() { app.phone.close(); relay.close() }

    private fun installed(first: Long, last: Long) = shadowOf(app.packageManager).getInternalMutablePackageInfo(app.packageName).let { it.firstInstallTime = first; it.lastUpdateTime = last }
    private fun begin() { rule.work { e.account.join(relay.door(), "local_user", "Local User"); app.phone.online(); e.save { it.copy(introDone = true) } } }
    /** This phone counts no steps, unless a test gives it a counter. */
    private val told get() = News.things.filter { it.scene != News.Scene.WALK }
    private val page get() = rule.activity.nav!!.stack.last()

    @Test fun whoUpdatesSeesItOnceAndEachThingHasItsWay() {
        installed(1_000, 9_000); begin()
        rule.see("What is new")
        assertEquals(Page.New, page)
        rule.mainClock.advanceTimeBy(2_500); rule.shot("news-1-top")
        told.forEach { rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(it.title)); rule.see(it.title) }
        rule.mainClock.advanceTimeBy(2_500); rule.shot("news-2-further")
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Start")); rule.mainClock.advanceTimeBy(2_500); rule.shot("news-3-end")
        rule.tap("Start")
        rule.see("Chats")
        rule.idleUntil(5_000) { e.settings.value.newsSeen == News.NOW }
        rule.mainClock.advanceTimeBy(5_000); rule.waitForIdle()
        assertEquals("not a second time", Page.Home, page)
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Settings("about")) }
        rule.tap("What is new")
        assertEquals("but it can be found again", Page.New, page)
    }

    /** Both want to be seen after the update: the question about the walk comes first, and the news when it is answered. Never one upon the other. */
    @Test fun theQuestionAboutTheWalkComesFirst() {
        app.graph.strides.source = object : StepSource { override val there = true; override fun counts() = flow<Counted> { awaitCancellation() } }
        installed(1_000, 9_000); begin()
        rule.see("See how far your day goes"); rule.mainClock.advanceTimeBy(5_000); rule.waitForIdle()
        assertEquals(listOf(Page.Home, Page.WalkOffer), rule.activity.nav!!.stack.toList())
        rule.tap("Not now")
        rule.see("What is new"); rule.see(News.things.first().title); rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Your walk")); rule.see("Your walk")
        assertEquals(listOf(Page.Home, Page.New), rule.activity.nav!!.stack.toList())
        rule.mainClock.advanceTimeBy(2_500); rule.shot("news-5-walk")
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Start")); rule.tap("Start"); rule.see("Chats")
        rule.mainClock.advanceTimeBy(5_000); rule.waitForIdle(); assertEquals("neither of them again", Page.Home, page)
    }

    /** 2.0.0 came with the number of 1.9.0 here, so nobody was told of its news. A small version may leave the number; a larger one may not. */
    @Test fun theNewsBelongToThisVersion() = assertEquals(BuildConfig.VERSION_NAME.split('.').take(2), News.NOW.split('.').take(2))

    @Test fun whoHasJustInstalledIsNotTold() {
        installed(9_000, 9_000); begin()
        rule.see("Chats"); rule.mainClock.advanceTimeBy(5_000); rule.waitForIdle()
        assertEquals(Page.Home, page)
        assertFalse(News.due(app, e.settings.value))
    }

    /** Whoever is in a chat, brought there by a notification, is told when they are back at the list. */
    @Test fun nobodyIsTakenOutOfAChat() {
        installed(1_000, 1_000); begin(); rule.see("Chats")
        rule.runOnUiThread { rule.activity.nav!!.go(Page.NewChat) }; rule.waitForIdle()
        installed(1_000, 9_000); rule.work { e.save { it.copy(newsSeen = "1.4.1") } }
        rule.mainClock.advanceTimeBy(5_000); rule.waitForIdle()
        assertEquals(Page.NewChat, page)
        rule.runOnUiThread { rule.activity.nav!!.back() }
        rule.see("What is new")
    }

    @Config(qualifiers = "w320dp-h640dp-night-xhdpi", fontScale = 1.6f)
    @Test fun itFitsASmallPhoneAtNightWithLargeLetters() {
        installed(1_000, 9_000); begin()
        rule.see("What is new"); rule.mainClock.advanceTimeBy(2_500); rule.shot("news-4-small-night")
        told.forEach { x -> rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(x.use)); rule.see(x.use); assertTrue(x.title, (x.go == null) == x.button.isEmpty()) }
    }
}
