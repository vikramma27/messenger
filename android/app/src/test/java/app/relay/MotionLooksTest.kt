package app.relay

import android.provider.Settings.Global
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Theme
import app.relay.ui.AppTheme
import app.relay.ui.Avatar
import app.relay.ui.Btn
import app.relay.ui.Button
import app.relay.ui.Empty
import app.relay.ui.Film
import app.relay.ui.LocalHaptics
import app.relay.ui.Page
import app.relay.ui.PageStage
import app.relay.ui.Say
import app.relay.ui.Shape
import app.relay.ui.Sheet
import app.relay.ui.StatusActs
import app.relay.ui.StatusBoard
import app.relay.ui.StatusBoardState
import app.relay.ui.StatusCard
import app.relay.ui.TopBar
import app.relay.ui.Travel
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.shared
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The movement of the app ("threads", ui/Film.kt) with a paused clock: three moments of every movement, day and night, in
 * build/shots/motion. The pages are the real stage of the app (PageStage) with small stand-ins for the pages around it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h892dp-xhdpi")
class MotionLooksTest {
    @get:Rule val rule = createComposeRule()

    private fun moving() = Global.putFloat(ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f)
    private fun pass(ms: Long) { rule.mainClock.advanceTimeBy(ms); rule.waitForIdle() }
    private fun shot(name: String) = captureScreenRoboImage("build/shots/motion/$name.png")

    /** Three moments of one movement, counted from its start. */
    private fun moments(name: String, vararg at: Long) { var was = 0L; at.forEachIndexed { i, t -> pass(t - was); was = t; shot("$name-${i + 1}-${t}ms") } }

    @Composable
    private fun Lab(night: Boolean, still: Boolean = false, content: @Composable () -> Unit) = AppTheme(if (night) Theme.DARK else Theme.LIGHT, 1f, still) {
        CompositionLocalProvider(LocalHaptics provides false) { Box(Modifier.fillMaxSize().background(Ui.c.bg)) { content() } }
    }

    private val photo: ImageBitmap by lazy {
        val b = android.graphics.Bitmap.createBitmap(640, 480, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(b)
        c.drawColor(0xFF9CC7E4.toInt())
        val p = android.graphics.Paint().apply { isAntiAlias = true }
        p.color = 0xFF3E6B4F.toInt(); c.drawCircle(160f, 520f, 260f, p)
        p.color = 0xFF2F5640.toInt(); c.drawCircle(500f, 560f, 280f, p)
        p.color = 0xFFF4D27A.toInt(); c.drawCircle(470f, 120f, 46f, p)
        b.asImageBitmap()
    }

    private val now = System.currentTimeMillis()
    private val cards = StatusBoardState(emptyList(), emptyList(), listOf(
        StatusCard("c1", "Contact", null, 3, 2, now - 3_600_000, false, "Morning by the river", 2),
        StatusCard("c3", "Host", null, 2, 0, now - 5 * 3_600_000, false, "Seen already", 4),
    ), "All contacts")

    /** A list of people, a person's page, a status and a photo: stand-ins with the same travelling parts as the real pages. */
    @Composable
    private fun Stage(stack: MutableList<NavKey>) = PageStage(stack, { if (stack.size > 1) stack.removeAt(stack.lastIndex) }, entryProvider<NavKey> {
        entry<Page.Home> {
            Column(Modifier.fillMaxSize()) {
                TopBar("Wagtongue")
                for ((id, name) in listOf("c1" to "Contact", "c2" to "Weekend circle", "c3" to "Host")) Row(
                    Modifier.fillMaxWidth().clickable { stack.add(Page.Info(id)) }.padding(16.dp, 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
                ) {
                    Avatar(id, name, null, 52.dp, Modifier.shared(Travel.face(id), Shape.full))
                    Column { Say(name, Type.titleSmall); Say("Bring both books", Type.bodySmall, color = Ui.c.text2) }
                }
                Box(Modifier.padding(16.dp).size(240.dp, 170.dp).shared(Travel.file(7), Shape.m, bounds = true).clip(Shape.m).clickable { stack.add(Page.Viewer(7, "c1")) }) {
                    Image(photo, "Photo", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
            }
        }
        entry<Page.Info> { k ->
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                TopBar("", onBack = { stack.removeAt(stack.lastIndex) })
                Avatar(k.chat, "Contact", null, 120.dp, Modifier.shared(Travel.face(k.chat), Shape.full))
                Spacer(Modifier.height(16.dp)); Say("Contact", Type.headline); Say("last here at 8:38 AM", Type.bodySmall, color = Ui.c.text2)
                Spacer(Modifier.height(24.dp)); Button("Message", Modifier.padding(horizontal = 24.dp), Btn.OUTLINE) { }
            }
        }
        entry<Page.Viewer> { k ->
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                Box(Modifier.fillMaxSize().shared(Travel.file(k.file), bounds = true)) { Image(photo, "Photo, large", Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
            }
        }
        entry<Page.Status> { k ->
            Box(Modifier.fillMaxSize().shared(Travel.status(k.who), bounds = true).background(Ui.c.dyes[2].cloth)) {
                Row(Modifier.padding(16.dp, 40.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    Avatar(k.who, "Contact", null, 40.dp, Modifier.shared(Travel.face("status/" + k.who), Shape.full)); Say("Contact", Type.titleSmall, color = Color.White)
                }
                Say("Morning by the river", Type.headline, Modifier.align(Alignment.Center), Color.White)
            }
        }
    })

    private fun walk(night: Boolean, tag: String) {
        moving()
        val stack = mutableStateListOf<NavKey>(Page.Home)
        rule.setContent { Lab(night) { Stage(stack) } }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        // A face in the list becomes the face on the page; the page is pulled in on a thread.
        rule.onNodeWithText("Contact").performClick()
        moments("$tag-page-in", 70, 150, 260); pass(600)
        // Back: the page is let go, its thread goes slack, the face flies home.
        rule.runOnIdle { stack.removeAt(stack.lastIndex) }
        moments("$tag-page-back", 60, 130, 210); pass(600)
        // A photo grows out of its bubble and goes back into it.
        rule.onNode(hasContentDescription("Photo")).performClick()
        moments("$tag-photo-open", 80, 170, 300); pass(600)
        rule.runOnIdle { stack.removeAt(stack.lastIndex) }
        moments("$tag-photo-close", 80, 170, 280); pass(600)
    }

    @Test fun pagesDay() = walk(false, "day")
    @Test fun pagesNight() = walk(true, "night")

    /** A status card on the status place becomes the status itself. */
    @Test fun statusGrowsOutOfItsCard() {
        moving()
        val stack = mutableStateListOf<NavKey>(Page.Home)
        rule.setContent {
            Lab(false) {
                PageStage(stack, { stack.removeAt(stack.lastIndex) }, entryProvider<NavKey> {
                    entry<Page.Home> { StatusBoard(cards, StatusActs(open = { stack.add(Page.Status(it)) }), head = { TopBar("Status", line = it) }) }
                    entry<Page.Status> { k ->
                        Box(Modifier.fillMaxSize().shared(Travel.status(k.who), bounds = true).background(Ui.c.dyes[2].cloth)) {
                            Row(Modifier.padding(16.dp, 40.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                                Avatar(k.who, "Contact", null, 40.dp, Modifier.shared(Travel.face("status/" + k.who), Shape.full)); Say("Contact", Type.titleSmall, color = Color.White)
                            }
                            Say("Morning by the river", Type.headline, Modifier.align(Alignment.Center), Color.White)
                        }
                    }
                })
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.onNode(hasContentDescription("Contact,", substring = true)).performClick()
        moments("status-open", 90, 180, 300); pass(800)
        rule.runOnIdle { stack.removeAt(stack.lastIndex) }
        moments("status-close", 90, 180, 280); pass(800)
        rule.onNode(hasText("Host")).assertExists()
    }

    /** From one place of the bar to the next: the page comes in from the side the bead travels to. */
    @Test fun placesFollowTheBead() {
        moving()
        var at by mutableIntStateOf(0)
        rule.setContent {
            Lab(false) {
                val still = Ui.still
                AnimatedContent(at, Modifier.fillMaxSize(), { Film.place(targetState - initialState, still) }, label = "place") { i ->
                    if (i == 0) StatusBoard(cards, StatusActs(), head = { TopBar("Status", line = it) })
                    else Empty("No calls yet", "Calls with your contacts are listed here.", action = "Call somebody")
                }
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        at = 1
        moments("place-next", 60, 130, 210); pass(1500)
        at = 0
        moments("place-back", 60, 130, 210)
    }

    /** An empty page draws its loose thread out from the edge once; then it rests. */
    @Test fun emptyThreadIsDrawnOnce() {
        moving()
        rule.mainClock.autoAdvance = false
        rule.setContent { Lab(false) { Empty("No threads yet", "Every person you add gets a thread here, in a colour of their own.", action = "Invite someone", second = "Scan an invitation") } }
        moments("empty", 140, 330, 700)
        pass(2000); shot("empty-4-rest")
    }

    /** A sheet hangs from its handle: the thread takes the weight and swings once. */
    @Test fun sheetHangsFromItsThread() {
        moving()
        var open by mutableStateOf(false)
        rule.setContent { Lab(false) { Button("Open") { open = true }; if (open) Sheet({ open = false }) { Say("Seen by", Type.title, Modifier.padding(20.dp)); Say("Nobody yet", Type.body, Modifier.padding(20.dp)) } } }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        open = true
        moments("sheet", 120, 300, 420)
    }

    /** With movement switched off, pages only fade: no thread, nothing travels, and the end is reached at once. */
    @Test fun stillPagesOnlyFade() {
        val stack = mutableStateListOf<NavKey>(Page.Home)
        rule.setContent { Lab(false, still = true) { Stage(stack) } }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("Contact").performClick()
        pass(60); shot("still-page-in-60ms")
        pass(100)
        assertTrue("the page is there after the short fade", rule.onAllNodes(hasText("last here at 8:38 AM")).fetchSemanticsNodes().isNotEmpty())
    }

    /** A page that is still coming in can be sent back at once: nothing waits for a movement to end. */
    @Test fun aMovementCanBeInterrupted() {
        moving()
        val stack = mutableStateListOf<NavKey>(Page.Home)
        rule.setContent { Lab(false) { Stage(stack) } }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("Contact").performClick()
        pass(100)
        rule.runOnIdle { stack.removeAt(stack.lastIndex) }
        pass(90); shot("interrupted-mid")
        pass(800)
        assertTrue("back on the list", rule.onAllNodes(hasText("Weekend circle")).fetchSemanticsNodes().isNotEmpty())
        assertTrue("the page has gone", rule.onAllNodes(hasText("last here at 8:38 AM")).fetchSemanticsNodes().isEmpty())
    }
}
