package app.relay

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.relay.core.FileKind
import app.relay.core.FileState
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.online
import app.relay.core.until
import app.relay.ui.Page
import app.relay.ui.Recorder
import app.relay.ui.playedWords
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What a voice message shows before and after it was listened to, on both sides. */
@RunWith(RobolectricTestRunner::class)
class HeardAppTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val me get() = e.me.value!!.id
    private lateinit var relay: Relay
    private lateinit var other: Phone

    @Before fun setUp() {
        quietRig()
        relay = Relay()
        other = runBlocking { relay.join("Contact", "contact_one") }
        rule.work { e.account.join(relay.door(), "local_user", "Local User"); app.phone.online(); befriend(app.phone, other); e.save { it.copy(introDone = true) } }
        rule.see("Chats")
    }
    @After fun tearDown() { rule.runOnUiThread { app.graph.voice.stop() }; other.close(); app.phone.close(); relay.close() }

    private suspend fun Phone.speak(chat: String): String = e.chats.send(chat, "", listOf(e.media.prepare(FileKind.VOICE, "audio/ogg", millis = 14_000, wave = Recorder.wave(List(60) { 20 + (it * 37) % 70 })) { it.write(ByteArray(3000) { b -> b.toByte() }) }))
    private fun open(chat: String = other.id) { rule.runOnUiThread { rule.activity.nav!!.talk(chat) }; rule.see("Record a voice message") }
    private fun there(what: String) = rule.onAllNodes(hasContentDescription(what), useUnmergedTree = true).fetchSemanticsNodes(false).size

    @Test fun whoGotItSeesTheKnotUntilItIsPlayed() {
        val g = rule.work { val g = other.speak(me); until("here") { e.dao.message(g)?.let { m -> e.dao.files(m.guid).all { it.state == FileState.READY } } == true }; g }
        open(); rule.holds("the knot") { there("Not played yet") == 1 }; rule.shot("heard-new")
        rule.onAllNodes(hasContentDescription("Play") and hasClickAction()).onLast().performClick()
        rule.holds("the knot is undone") { there("Not played yet") == 0 }
        rule.work { until("the sender hears it") { me in other.e.chats.heardFlow(g).first() } }
        assertTrue("the own thread says nothing of it", "Played" !in rule.words())
    }

    @Test fun whoSentItReadsPlayed() {
        val g = rule.work { val g = app.phone.speak(other.id); until("there") { other.e.dao.message(g) != null }; g }
        open(); rule.waitForIdle(); assertTrue("nobody has listened", "Played" !in rule.words())
        rule.work { other.e.chats.heard(g) }
        rule.see("Played"); rule.shot("heard-played")
        rule.runOnUiThread { rule.activity.nav!!.go(Page.MessageInfo(g)) }
        rule.see("PLAYED"); rule.see("READ"); rule.shot("heard-details")
        assertEquals(emptyList<String>(), rule.stumbles())
    }

    @Test fun inAGroupByHowMany() {
        assertEquals(listOf("Played", "Played by one", "Played by 12"), listOf(playedWords(1, false), playedWords(1, true), playedWords(12, true)))
        val third = rule.work { relay.join("Guest", "guest_one") }
        try {
            val (id, g) = rule.work {
                befriend(app.phone, third)
                val id = e.chats.createGroup("Rope makers", listOf(other.id, third.id)); until("the group") { listOf(other, third).all { it.e.dao.chat(id) != null } }
                val g = app.phone.speak(id); until("there") { listOf(other, third).all { it.e.dao.message(g) != null } }
                id to g
            }
            open(id); rule.work { other.e.chats.heard(g) }; rule.see("Played by one"); rule.work { third.e.chats.heard(g) }; rule.see("Played by 2"); rule.shot("heard-group")
            rule.runOnUiThread { rule.activity.nav!!.go(Page.MessageInfo(g)) }
            rule.see("PLAYED"); rule.shot("heard-group-details")
        } finally { third.close() }
    }

    private fun looks(name: String) {
        rule.work { val g = app.phone.speak(other.id); other.speak(me); until("there") { other.e.dao.message(g) != null && e.dao.latest(other.id, 9).size == 2 }; other.e.chats.heard(g) }
        for ((n, t) in listOf("day" to Theme.LIGHT, "night" to Theme.DARK)) {
            rule.work { e.save { it.copy(theme = t) } }
            open(); rule.see("Played"); rule.shot("heard-$name-$n")
            assertTrue("read to its end", rule.uncut("Played")); assertEquals(emptyList<String>(), rule.stumbles())
        }
    }
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun onTheNarrowestPhone() = looks("small")
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun onTheNarrowestPhoneWithTheLargestText() = looks("small-large")
    @Config(qualifiers = "w780dp-h360dp-land-xhdpi") @Test fun lyingDown() = looks("lying")
    @Config(qualifiers = "w1000dp-h700dp-xhdpi") @Test fun onATablet() = looks("tablet")
}
