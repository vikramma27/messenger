package app.relay

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import app.relay.core.FileKind
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.Page
import app.relay.ui.pull
import app.relay.ui.woveTogether
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Then and now, touched as somebody touches it: old pictures, the bead that weaves one into the other, who may keep them. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThenAppTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private lateinit var relay: Relay
    private lateinit var b: Phone

    @Before fun setUp() {
        quietRig(); relay = Relay()
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
        b = rule.work { relay.join("Host", "host") }; rule.work { befriend(app.phone, b) }; rule.see("Chats")
    }
    @After fun tearDown() { runCatching { b.close() }; runCatching { relay.close() } }

    private fun go(p: Page) { rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.go(p) }; rule.waitForIdle() }
    /** A face in two colours, so that the pictures can be told apart. */
    private fun face(back: Int, front: Int) = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888).also { x -> x.eraseColor(back); Canvas(x).run { val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = front }; drawCircle(256f, 200f, 110f, p); drawOval(90f, 330f, 422f, 640f, p) } }
    private val first = face(0xFFE8B04A.toInt(), 0xFF7A3B1E.toInt()); private val second = face(0xFF2F6F8F.toInt(), 0xFFF2E3CF.toInt()); private val third = face(0xFF5B7F4B.toInt(), 0xFF2B1E16.toInt())
    private suspend fun Phone.wear(x: Bitmap) = e.account.setProfile(e.me.value!!.name, "", e.media.prepare(FileKind.IMAGE, "image/jpeg") { x.compress(Bitmap.CompressFormat.JPEG, 85, it) })
    private suspend fun old(who: String?) = e.faces.flow(who).first().old
    private val bead = SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress) and hasContentDescription("From then to now")
    private fun pull(x: Float) { rule.see("From then to now"); rule.onNode(bead).performSemanticsAction(SemanticsActions.SetProgress) { it(x) }; rule.waitForIdle() }
    private fun said() = rule.onNode(bead).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)

    @Test fun myPicturesAreWovenThreadByThread() {
        rule.work { app.phone.wear(first); app.phone.wear(second); app.phone.wear(third) }; go(Page.You); rule.tap("Then and now"); rule.see("Old picture 2 of 2")
        rule.holds("the first threads went in by themselves") { said() == "50 percent of the picture of today" }; rule.shot("then-1-half")
        pull(0.2f); assertEquals("20 percent of the picture of today", said()); rule.shot("then-2-begun"); pull(0f); assertEquals("Only the picture until today", said()); pull(1f); assertEquals("Only the picture of today", said())
        rule.tap("Old picture 1 of 2"); pull(0.75f); rule.shot("then-3-other"); val x = rule.stumbles(); assertTrue(x.joinToString(), x.isEmpty())
        rule.tap("Delete the picture until today"); rule.see("Delete this picture?"); rule.tap("Cancel"); assertEquals(2, rule.work { old(null) }.size)
        rule.tap("Delete the picture until today"); rule.tap("Delete"); rule.holds("one left") { rule.work { old(null) }.size == 1 }
    }

    @Test fun aContactIsAllowedOnTheirPage() {
        go(Page.Info(b.id)); rule.tap("Then and now"); rule.see("Host does not let others keep old pictures"); rule.see("cannot be prevented"); rule.shot("then-4-off")
        rule.tap("Host may keep my old pictures"); rule.work { until("told") { b.e.faces.flow(app.phone.id).first().may } }
        rule.work { b.e.faces.allow(app.phone.id, true); until("they, too") { e.faces.flow(b.id).first().may } }; rule.see("Host lets you keep old pictures")
        rule.work { b.wear(first); until("first") { e.dao.contact(b.id)?.avatar != null }; b.wear(second); until("kept") { old(b.id).size == 1 } }
        rule.see("From then to now"); rule.shot("then-5-theirs"); go(Page.Settings("storage")); rule.see("Old profile pictures")
        go(Page.Then(b.id)); rule.see("From then to now"); rule.work { b.e.faces.allow(app.phone.id, false) }; rule.see("Host does not let others keep old pictures")
    }

    @Test fun forAllInTheSettings() {
        go(Page.Settings("privacy")); rule.tap("Contacts may keep my old pictures"); rule.work { until("told") { b.e.faces.flow(app.phone.id).first().may } }
        go(Page.Then(b.id)); rule.tap("Host may keep my old pictures"); rule.work { until("not this one") { !b.e.faces.flow(app.phone.id).first().may } }
        go(Page.Then()); rule.see("Not for 1 contact")
    }

    @Test fun withoutMovementItStandsHalfWayAtOnce() {
        rule.work { e.save { it.copy(reduceMotion = true) }; app.phone.wear(first); app.phone.wear(second) }; go(Page.Then()); rule.see("From then to now"); assertEquals("50 percent of the picture of today", said())
    }

    @Test fun withoutAnOldOneThePageSaysWhy() { go(Page.Then()); rule.see("When you change your picture, the old one stays"); rule.shot("then-6-none") }

    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun onASmallPhoneWithLargeLetters() {
        rule.work { app.phone.wear(first); app.phone.wear(second) }; go(Page.Then()); rule.see("From then to now"); rule.shot("then-7-small"); assertEquals(emptyList<String>(), rule.crooked()); assertEquals(emptyList<String>(), rule.stumbles())
    }

    @Test fun halfWayBothAreThereInEqualParts() {
        fun mix(share: Float): Float { // the share of blue points in a red picture into which a blue one is woven
            val n = 440; val out = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888); val old = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.RED) }; val new = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.BLUE) }
            androidx.compose.ui.graphics.drawscope.CanvasDrawScope().draw(androidx.compose.ui.unit.Density(1f), androidx.compose.ui.unit.LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(out.asImageBitmap()), androidx.compose.ui.geometry.Size(n.toFloat(), n.toFloat())) { woveTogether(old.asImageBitmap(), new.asImageBitmap(), share, androidx.compose.ui.graphics.Color.Green) }
            val all = IntArray(n * n).also { out.getPixels(it, 0, n, 0, 0, n, n) }; return all.count { Color.blue(it) > Color.red(it) }.toFloat() / all.size
        }
        assertEquals(0f, mix(0f), 0.001f); assertEquals(0.5f, mix(0.5f), 0.03f); assertEquals(1f, mix(1f), 0.001f); var last = -1f; for (i in 0..20) { val x = mix(i / 20f); assertTrue("never back", x > last); last = x }
        assertEquals("one thread after the other", listOf(1f, 1f, 0f, 0f), (0..3).map { kotlin.math.floor(pull(it, 0, 2.5f / 44)) })
    }
}
