package app.relay

import android.app.ActivityManager
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import app.relay.ai.Models
import app.relay.ai.offered
import app.relay.core.Relay
import app.relay.ui.Page
import app.relay.ui.Spot
import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.net.InetSocketAddress

/** Choosing a language model by touch: from "Choose a model" to a model that is being fetched. */
@RunWith(RobolectricTestRunner::class)
class ModelListTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private lateinit var relay: Relay
    @Volatile private var there = false
    private val site = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { x ->
            if (!there) x.sendResponseHeaders(503, -1)
            else if (x.requestMethod == "HEAD") { x.responseHeaders.add("X-Linked-Size", "977184032"); x.responseHeaders.add("X-Linked-ETag", "\"" + "a".repeat(64) + "\""); x.responseHeaders.add("Location", "http://127.0.0.1:9/"); x.sendResponseHeaders(302, -1) }
            else ModelListTest::class.java.getResource("/models.json")!!.readBytes().let { b -> x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.use { it.write(b) } }
            x.close()
        }
        start()
    }

    init { modelSite = "http://127.0.0.1:${site.address.port}" } // before the app starts: it asks for the address once

    @Before fun setUp() {
        relay = Relay()
        shadowOf(app.getSystemService(ActivityManager::class.java)).setMemoryInfo(ActivityManager.MemoryInfo().apply { totalMem = 12_000_000_000 })
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true, ai = true) } }
        rule.see("Chats")
    }
    @After fun tearDown() { app.phone.close(); relay.close(); site.stop(0); modelSite = "http://127.0.0.1:9" }

    @Test fun aModelIsChosenAndFetched() {
        rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.tab = Spot.ASSISTANT }
        rule.tap("Choose a model") // did nothing once
        rule.see("could not be reached").performScrollTo(); rule.see("Qwen3 0.6B")
        there = true; rule.tap("Try again")
        rule.see("Qwen3 1.7B").performScrollTo(); rule.shot("models")
        rule.holds("the site has answered") { "could not be reached" !in rule.words() && "Looking for more" !in rule.words() } // the two smallest are known without the site: seeing one says nothing about the answer
        assertFalse("nothing for other machines", Regex("Tensor|Qualcomm|embedding|whisper", RegexOption.IGNORE_CASE).containsMatchIn(rule.words()))
        rule.see("Best for this phone")
        rule.tap("Get it"); rule.see("Not now") // asks before it loads hundreds of megabytes
        assertTrue(rule.words(), Regex("Download .+\\?").containsMatchIn(rule.words()))
    }

    @Test fun aModelThatIsHereCanBeUsedAndRemoved() {
        val m = Models(app); offered.first().let { x -> m.note(x); m.file(x).writeText("x") }
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Settings("assistant")) }
        rule.see("In use")
        rule.tap("Remove Qwen3 0.6B"); rule.see("It frees"); rule.tap("Remove")
        rule.waitUntil(20_000) { rule.waitForIdle(); !m.has(offered.first()) }
        rule.gone("In use"); assertTrue(rule.words().contains("Qwen3 0.6B"))
    }
}
