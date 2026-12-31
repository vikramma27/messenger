package app.relay

import android.Manifest
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.relay.ai.Assistant.Way
import app.relay.ai.BOTH
import app.relay.ai.Brain
import app.relay.ai.MODELS
import app.relay.ai.Rules
import app.relay.core.FileKind
import app.relay.core.FileState
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.Page
import app.relay.ui.Spot
import app.relay.ui.Talk
import app.relay.ui.without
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
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSpeechRecognizer

/** Voice messages into text and speaking to the assistant, on a phone without Android's recogniser and without a large model. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp", application = BenchApp::class)
class HearAppTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private lateinit var relay: Relay; private lateinit var b: Phone
    private val e get() = app.phone.e
    private val w get() = (app.graph as BenchGraph).writer
    private val brain get() = app.graph.assistant

    @Before fun up() {
        ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(false); relay = Relay(); rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true, ai = true) } }
        b = rule.work { relay.join("Host", "host_one") }; rule.work { befriend(app.phone, b) }; rule.see("Chats"); shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO); w.can = true
    }
    @After fun down() { Talk.turns.clear(); runCatching { b.close() }; runCatching { relay.close() } }
    private fun voice(): String = rule.work { b.e.chats.send(app.phone.id, "", listOf(b.e.media.prepare(FileKind.VOICE, "audio/ogg", millis = 64_000, wave = "abcabcddefabc") { it.write(ByteArray(3_000)) })).also { g -> until("it is here") { e.dao.files(g).singleOrNull()?.state == FileState.READY } } }
    private fun talk() { rule.runOnUiThread { rule.activity.nav!!.talk(b.id) }; rule.waitForIdle() }
    private fun assistant() { rule.runOnUiThread { rule.activity.nav!!.let { it.home(); it.tab = Spot.ASSISTANT } }; rule.waitForIdle() }
    private fun typed(x: String) = rule.holds("typed: $x") { rule.onAllNodes(hasSetTextAction() and hasText(x)).fetchSemanticsNodes(false).isNotEmpty() }
    private fun fine() { assertEquals(emptyList<String>(), rule.stumbles()); assertEquals(emptyList<String>(), rule.crooked()) }

    @Test fun aVoiceMessageGrowsIntoWordsAfterTheLanguageWasFetched() {
        voice(); talk(); rule.tap("Show text"); rule.see("Which language is spoken?"); rule.see("Mistakes happen"); rule.shot("listen-1-language"); fine()
        rule.tap("English"); rule.tap("Get English"); rule.see("fetched once from GitHub"); assertTrue("nothing before a yes", w.coming.value == null); rule.tap("Download"); rule.see("English is on its way, 40 %"); rule.shot("listen-2-coming"); rule.runOnUiThread { w.arrive() }
        rule.tap("Write it down"); rule.see("Listening"); w.says.trySend("I am on"); rule.see("I am on"); rule.shot("listen-3-growing"); w.says.trySend("I am on my way"); w.says.trySend(null); rule.see("Transcript may contain mistakes"); rule.see("I am on my way"); rule.shot("listen-4-written"); fine()
        assertEquals("kept for this person", "en", e.settings.value.tongues[b.id]); assertEquals(listOf("en"), w.asked.toList()); assertEquals(0, w.open)
    }
    @Test fun aDownloadIsStopped() { voice(); talk(); rule.tap("Show text"); rule.tap("Tamil"); rule.tap("Get Tamil"); rule.tap("Download"); rule.tap("Stop the download"); rule.see("Get Tamil"); assertEquals(1, w.halted) }
    @Test fun stoppedHalfwayTheWordsStay() {
        w.here += "en"; rule.work { e.save { it.copy(tongues = mapOf(b.id to "en")) } }; voice(); talk(); rule.tap("Show text"); w.says.trySend("The first half"); rule.see("The first half"); rule.tap("Listening… Stop"); rule.see("In Tamil"); rule.see("The first half"); rule.holds("it is let go") { w.open == 0 }
        rule.tap("In Tamil"); rule.see("Get Tamil") // that one has to be fetched first
    }
    @Test fun outOfSightNobodyListensOn() { w.here += "en"; rule.work { e.save { it.copy(tongues = mapOf(b.id to "en")) } }; voice(); talk(); rule.tap("Show text"); rule.holds("it listens") { w.open == 1 }; rule.runOnUiThread { rule.activity.nav!!.home() }; rule.holds("no more") { w.open == 0 } }
    @Test fun nothingInItAndNoMemoryAreSaid() {
        w.here += "ta"; rule.work { e.save { it.copy(tongues = mapOf(b.id to "ta")) } }; voice(); talk(); w.fails = "no_ears"; rule.tap("Show text"); rule.see("too little memory"); w.fails = null; w.says.trySend(null); rule.tap("Show text"); rule.see("Nothing could be understood.")
    }
    /** "Show voice messages as text" is on, but the language is not here: no sheet comes by itself. With it, the text comes, and only once. */
    @Test fun byItselfOnlyWhereItCan() {
        rule.work { e.save { it.copy(transcripts = true, tongues = mapOf(b.id to BOTH)) } }; val g = voice(); talk(); rule.see("Show text"); assertFalse("Which language is spoken?" in rule.words()); w.here += listOf("ta", "en", "which"); rule.runOnUiThread { rule.activity.nav!!.home() }; rule.waitForIdle(); w.says.trySend("naan varen. See you there"); w.says.trySend(null); talk(); rule.see("See you there"); rule.see("in Tamil many more")
        rule.runOnUiThread { rule.activity.nav!!.home() }; rule.waitForIdle(); talk(); rule.see("See you there"); assertEquals("not heard again", listOf(BOTH), w.asked.toList()); assertEquals("naan varen. See you there", brain.written(rule.work { e.dao.files(g).single() }, BOTH))
    }

    @Test fun oneSpeaksToTheAssistant() {
        w.here += listOf("ta", "en"); assistant(); rule.tap("Speak"); rule.see("Speak now, in English"); w.says.trySend("when do we"); typed("when do we"); rule.shot("listen-5-speaking"); fine(); w.says.trySend("when do we meet"); typed("when do we meet"); rule.tap("Stop listening"); rule.see("Send"); typed("when do we meet"); rule.holds("let go") { w.open == 0 }
        rule.tap("Speak"); w.says.trySend("tomorrow"); typed("when do we meet tomorrow"); rule.tap("Take it back"); typed("when do we meet"); rule.holds("let go") { w.open == 0 }
        rule.tap("Speak"); w.says.trySend("wrong words"); typed("when do we meet wrong words"); rule.tap("Tamil"); rule.see("Speak now, in Tamil"); typed("when do we meet"); assertEquals("ta", e.settings.value.tongues["me"]); rule.runOnUiThread { rule.activity.nav!!.tab = Spot.CHATS }; rule.holds("the page is left") { w.open == 0 }
    }
    @Test fun speakingOffersWhatItNeedsAndSaysWhenItCannot() { assistant(); rule.tap("Speak"); rule.see("Speak instead of typing"); rule.tap("English"); rule.tap("Get English"); rule.tap("Download"); rule.runOnUiThread { w.arrive() }; w.fails = "microphone"; rule.tap("Start speaking"); rule.see("cannot listen now"); assertEquals("en", e.settings.value.tongues["me"]) }
    private fun wrote(vararg x: String) = rule.work { x.forEach { b.e.chats.send(app.phone.id, it) }; until("the messages are here") { e.tx { written(null, 0, Long.MAX_VALUE, 99) }.count { it.message.body in x } == x.size } }
    private fun asked(chip: String, vararg heard: String) { rule.tap("Speak"); rule.see("Speak now"); if (chip != "English") { rule.tap(chip); rule.see("Speak now, in $chip") }; heard.forEach { w.says.trySend(it) } }
    /** From the voice to the answer, without a large model: the language file alone is enough for questions about chats. */
    @Test fun aSpokenQuestionIsAnsweredFromTheChats() {
        w.here += listOf("ta", "en", "which"); wrote("The wedding is on 12 March at Madurai", "kalyanam 14 April la irukku", "வாடகை 8500 ரூபாய்"); assistant()
        asked("English", "when is the", "when is the wedding"); typed("when is the wedding"); w.says.trySend(null); rule.tap("Send"); rule.see("12 March"); rule.shot("listen-10-answer"); fine()
        asked("Tamil", "வாடகை எவ்வளவு"); typed("வாடகை எவ்வளவு"); w.says.trySend(null); rule.tap("Send"); rule.see("8500")
    }
    @Test fun tanglishIsTypedAsItIsInTheChats() {
        w.here += listOf("ta", "en", "which"); wrote("kalyanam 14 April la irukku", "naan varen"); assistant(); asked("Tanglish", "கல்யாணம் எப்போ"); typed("kalyanam eppo"); assertEquals(BOTH, e.settings.value.tongues["me"]); rule.shot("listen-11-tanglish"); w.says.trySend(null); rule.tap("Send"); rule.see("14 April")
    }
    /** A name or number heard wrong is put right before anything is asked. */
    @Test fun whatWasMisheardIsPutRightFirst() {
        w.here += "en"; wrote("The wedding is on 12 March"); assistant(); asked("English", "when is the wetting"); typed("when is the wetting"); w.says.trySend(null); rule.holds("it is over") { w.open == 0 }
        assertTrue("nothing is asked by itself", Talk.turns.isEmpty()); rule.onNode(hasSetTextAction() and hasText("when is the wetting")).performTextReplacement("when is the wedding"); rule.tap("Send"); rule.see("12 March")
    }
    @Test fun whatNeedsALargeModelSaysSo() { w.here += "en"; assistant(); rule.tap("Rewrite"); rule.tap("Speak"); w.says.trySend("i am come tomorrow"); typed("i am come tomorrow"); w.says.trySend(null); rule.tap("Send"); rule.see("model"); rule.shot("listen-12-needs-model") }
    /** With a large model the spoken question goes to it with what was found, and the answer comes in the language that was chosen for answers, whatever was spoken. */
    @Test fun aSpokenQuestionReachesTheModelInAllThreeChoices() {
        val given = java.util.concurrent.CopyOnWriteArrayList<Pair<String, String>>()
        (app.graph as BenchGraph).thinks = object : Brain {
            override val name = "Pretended"; override val reach = 5_000
            override fun ask(rules: String, text: String) = flow { given += rules to text; emit("Answer number ${given.size}") }
            override fun close() = Unit
        }
        val m = MODELS.first(); brain.models.file(m).apply { parentFile!!.mkdirs(); writeText("model") }
        try {
            w.here += listOf("ta", "en", "which"); wrote("Bring the blue umbrella when you visit", "naan umbrella eduthutu varen", "மழை வரும் குடை எடுத்து வா"); assistant()
            val asks = listOf(Triple("English", "what about the umbrella", "what about the umbrella"), Triple("Tamil", "குடை பற்றி என்ன சொன்னாங்க", "குடை பற்றி என்ன சொன்னாங்க"), Triple("Tanglish", "umbrella பத்தி என்ன சொன்னாங்க", "umbrella"))
            asks.forEachIndexed { i, (chip, said, want) ->
                rule.work { e.save { it.copy(aiLanguage = listOf("en", "ta", "tl")[i]) } }; asked(chip, said); rule.holds("typed: $want") { rule.onAllNodes(hasSetTextAction() and hasText(want, substring = true)).fetchSemanticsNodes(false).isNotEmpty() }
                w.says.trySend(null); rule.holds("it is over") { w.open == 0 }; rule.tap("Send"); rule.see("Answer number ${i + 1}")
                val (rules, text) = given.last(); assertEquals("answered in the chosen language", Rules.of("CHATS", listOf("en", "ta", "tl")[i]), rules); assertTrue(text, want in text.substringAfter("Question: "))
                if (chip == "Tanglish") assertFalse("in Latin letters: $text", Regex("[\u0b80-\u0bff]") in text.substringAfter("Question: "))
            }
        } finally { brain.models.drop(m) }
    }
    @Test fun oneDownloadServesAll() { w.here += "en"; voice(); assertEquals(Way.OWN, brain.way("en")); assertEquals(Way.OWN, brain.way("en", true)); assertEquals(0L, w.lacks("en")); assertEquals("only what is missing is counted", 38_700_000L + 3_900_000L, w.lacks(BOTH)); val all = without("English"); for (x in listOf("captions", "wake-up", "voice messages", "assistant")) assertTrue(x, x in all) }
    @Test fun theSettingsShowWhatIsHere() {
        w.here += "en"; rule.runOnUiThread { rule.activity.nav!!.go(Page.Settings("assistant")) }; rule.see("Tamil and English"); rule.shot("listen-6-settings"); fine(); rule.tap("Here. Touch to remove it."); rule.see("captions in calls"); rule.tap("Remove"); rule.holds("gone") { "en" !in w.here }
        rule.tap("Needs both languages"); rule.tap("Get Tamil and English"); rule.tap("Download"); rule.runOnUiThread { w.arrive() }; rule.tap("Done"); assertEquals(Way.OWN, brain.way(BOTH))
    }
    @Test fun whoWritesItDown() {
        assertEquals(Way.NONE, brain.way("ta")); w.here += "ta"; assertEquals(Way.OWN, brain.way("ta", true)); assertEquals(Way.NONE, brain.way("en")); assertEquals("both needs both", Way.NONE, brain.way(BOTH)); assertTrue(brain.canHear)
        val large = MODELS.first { it.hears }; brain.models.file(large).apply { parentFile!!.mkdirs(); writeText("model") }; try { assertEquals(Way.MODEL, brain.way("en")); assertEquals("a model hears recordings only", Way.NONE, brain.way("en", true)); assertEquals(Way.NONE, brain.way(BOTH)) } finally { brain.models.drop(large) }
    }
    @Test @Config(qualifiers = "w320dp-h568dp-night", fontScale = 2f) fun withLettersTwiceAsLargeAtNight() { w.here += "en"; assistant(); rule.tap("Speak"); rule.see("Speak now"); w.says.trySend("hello"); rule.shot("listen-7-speaking-large")
        val low = with(rule.density) { 568.dp.toPx() }; for (x in listOf(rule.onNode(hasSetTextAction() and hasText("hello")), rule.onNodeWithContentDescription("Stop listening"))) x.fetchSemanticsNode().boundsInRoot.let { assertTrue("in sight: $it", it.height > 40 && it.bottom < low) }
        rule.tap("Take it back"); w.here.clear(); voice(); talk(); rule.tap("Show text"); rule.see("Which language is spoken?"); rule.shot("listen-8-language-large"); fine() }
    @Test @Config(qualifiers = "w900dp-h1200dp") fun onATablet() { w.here += "ta"; rule.work { e.save { it.copy(tongues = mapOf(b.id to "ta")) } }; voice(); talk(); rule.tap("Show text"); w.says.trySend("நான் வரேன்"); w.says.trySend(null); rule.see("in Tamil many more"); rule.shot("listen-9-tablet"); fine() }
}
