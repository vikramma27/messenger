package app.relay

import android.app.Notification
import android.app.NotificationManager
import android.graphics.Bitmap
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import app.relay.core.ChainBook
import app.relay.core.Engine
import app.relay.core.FileKind
import app.relay.core.Kv
import app.relay.core.Letters
import app.relay.core.Phone
import app.relay.core.Plays
import app.relay.core.Relay
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.json
import app.relay.core.until
import app.relay.ui.Page
import app.relay.ui.TAMIL_WORDS
import app.relay.ui.WordBook
import app.relay.ui.hintFor
import app.relay.ui.snake
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** "Guess what I am doing" and the word chain, touched as they are touched. */
@RunWith(RobolectricTestRunner::class)
class PlayAppTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private lateinit var relay: Relay
    private lateinit var b: Phone
    private val notes get() = app.getSystemService(NotificationManager::class.java)
    private val three = listOf("Cooking", "Reading", "Out for a walk")

    @Before fun setUp() {
        quietRig(); relay = Relay()
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
        b = rule.work { relay.join("Host", "host") }; rule.work { befriend(app.phone, b) }; rule.see("Chats")
    }
    @After fun tearDown() { runCatching { b.close() }; runCatching { relay.close() } }

    private fun go(p: Page) { rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.go(p) }; rule.waitForIdle() }
    private fun home() { rule.runOnUiThread { rule.activity.nav!!.home() }; rule.waitForIdle() }
    private fun titles() = notes.activeNotifications.mapNotNull { it.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() }
    private fun words(id: String) = rule.work { b.e.plays.chainOf(app.phone.id, id)?.read()?.words.orEmpty().map { it.text } }
    private fun mine() = rule.work { e.plays.chainsFlow(b.id).first() }
    private suspend fun picture(phone: Phone) = phone.e.media.prepare(FileKind.IMAGE, "image/jpeg", width = 320, height = 240) { o -> Bitmap.createBitmap(320, 240, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF7A9E5B.toInt()) }.compress(Bitmap.CompressFormat.JPEG, 90, o) }
    private fun theirs(first: String, free: Boolean = false): String { val id = rule.work { b.e.plays.begin(app.phone.id, first, free) }; rule.holds("it came") { rule.work { e.plays.chainOf(b.id, id) } != null }; return id }
    private fun answer(id: String, word: String) = rule.work { until("my word is there") { b.e.plays.chainOf(app.phone.id, id)?.read()?.turn == true }; b.e.plays.add(app.phone.id, id, word) }

    @Test fun iAskAndTheyGuess() {
        go(Page.Talk(b.id)); rule.tap("Attach"); rule.tap("Game"); rule.tap("Guess what I am doing"); rule.see("Three different things are needed")
        rule.tap("Cooking"); rule.write("Choice 2", "Reading"); rule.tap("தமிழ்"); rule.tap("சமைக்கிறேன்"); rule.see("Now touch the knot"); rule.tap("Choice 2 is true"); rule.shot("play-1-ask"); rule.tap("Send")
        rule.see("The answer. Only you see this"); rule.see("Host has one guess"); rule.shot("play-2-asked")
        val g = rule.work { until("it came") { b.e.tx { latest(app.phone.id, 9) }.any { it.message.body.startsWith("Guess what") } }; b.e.tx { latest(app.phone.id, 9) }.first { it.message.body.startsWith("Guess what") }.message.guid }
        home(); rule.work { b.e.plays.pick(g, 0) }; rule.holds("told") { "Host has guessed" in titles() }; go(Page.Talk(b.id)); rule.see("Host's guess"); rule.see("Not this time"); rule.shot("play-3-guessed")
    }
    @Test fun theyAskAndIGuessOnceAndThePhotoIsUnveiled() {
        val g = rule.work { b.e.plays.ask(app.phone.id, three, 2, picture(b)) }; go(Page.Talk(b.id)); rule.see("A photo comes with the answer"); rule.shot("play-4-question"); assertTrue("The answer" !in rule.words())
        rule.tap("Reading"); assertEquals("not at the first touch", -1, rule.work { e.plays.guessOf(g).pick }); rule.tap("Out for a walk"); rule.tap("This is my guess"); rule.see("Guessed!"); rule.see("Right"); rule.holds("the photo") { rule.work { e.dao.files(g) }.size == 1 }
        rule.mainClock.advanceTimeBy(3_000); rule.shot("play-5-open"); assertTrue("This is my guess" !in rule.words()); val x = rule.stumbles(); assertTrue(x.joinToString(), x.isEmpty())
    }
    @Test fun theOtherPhoneIsOffAndTheAppSaysSo() {
        val g = rule.work { b.e.plays.ask(app.phone.id, three, 1) }; go(Page.Talk(b.id)); rule.see("You have one guess"); rule.work { b.down() }
        rule.tap("Reading"); rule.tap("This is my guess"); rule.see("Your guess"); rule.see("The answer lies only on Host's phone", 40); rule.shot("play-6-waits"); assertFalse(rule.work { e.plays.guessOf(g).open })
        rule.work { b.up() }; rule.see("Guessed!", 40)
    }
    @Test fun aQuestionCannotBeChangedOrPassedOn() {
        rule.work { e.plays.ask(b.id, three, 1) }; go(Page.Talk(b.id)); rule.see("Guess what I am doing").performTouchInput { longClick() }; rule.waitForIdle(); rule.see("Reply"); val w = rule.words(); assertTrue(w, "Edit" !in w && "Forward" !in w)
    }

    @Test fun aChainFromItsFirstWordToItsPicture() {
        go(Page.Near(b.id)); rule.tap("Word chain"); rule.write("The first word", "zzzz"); rule.tap("Begin"); rule.see("is not in the list"); rule.write("The first word", "Apple"); rule.shot("play-7-begin"); rule.tap("Begin")
        rule.see("It is Host's turn"); val id = mine().single().id; rule.holds("there") { words(id) == listOf("apple") }; answer(id, "eagle"); rule.see("Begins with “e”")
        rule.write("Your word", "tree"); rule.tap("Tie it on"); rule.see("It has to begin with “e”."); rule.write("Your word", "eagle"); rule.tap("Tie it on"); rule.see("is in the thread already"); rule.write("Your word", "early"); rule.tap("Tie it on")
        rule.holds("three") { words(id).size == 3 }; for ((t, m) in listOf("yellow" to "water", "river" to "rain", "north" to "hotel")) { answer(id, t); rule.see("$t, from Host"); rule.write("Your word", m); rule.tap("Tie it on"); rule.holds(m) { m in words(id) } }
        rule.mainClock.advanceTimeBy(2_000); rule.shot("play-8-thread"); rule.tap("End the thread"); rule.tap("Ask Host"); rule.see("You would like to end it here"); rule.work { until("asked") { b.e.plays.chainOf(app.phone.id, id)!!.read().stop != null }; b.e.plays.stop(app.phone.id, id) }
        rule.see("Finished together, with 9 words."); rule.shot("play-9-finished"); rule.tap("Send the picture to a chat"); rule.see("Send to"); rule.see("This goes: 1 photo"); val made = java.io.File(app.noBackupFilesDir, "camera").listFiles()!!.filter { it.extension == "jpg" }.maxBy { it.lastModified() }; made.copyTo(java.io.File("build/shots/play-12-picture.jpg"), true)
        val p = android.graphics.BitmapFactory.decodeFile(made.path); assertEquals(1080, p.width); val cloth = p.getPixel(20, 20)
        fun bare(x: Int, y: Int) = listOf(16, 8, 0).all { s -> kotlin.math.abs((p.getPixel(x, y) shr s and 255) - (cloth shr s and 255)) < 24 }
        assertTrue("the heading stands above the words", (0 until 1080).all { bare(it, 178) }); assertTrue("nothing reaches the edge", (0 until p.height).all { bare(1050, it) && bare(30, it) }); assertTrue("and there is a heading", (72 until 600).any { !bare(it, 104) })
        go(Page.Talk(b.id)); rule.see("Finished, with 9 words"); rule.mainClock.advanceTimeBy(2_000); rule.shot("play-10-card")
    }
    @Test fun theyAskForTheEndAndIGoOnOrAgree() {
        val id = theirs("apple"); go(Page.Chain(b.id, id)); rule.work { b.e.plays.stop(app.phone.id, id) }; rule.tap("Rather go on"); rule.holds("refused") { rule.work { b.e.plays.chainOf(app.phone.id, id)!!.read().stop } == null }; rule.write("Your word", "eagle"); rule.tap("Tie it on"); rule.holds("tied on") { words(id).size == 2 }
        rule.work { b.e.plays.stop(app.phone.id, id) }; rule.tap("Agree and finish"); rule.see("Finished together, with 2 words."); rule.holds("there, too") { rule.work { b.e.plays.chainOf(app.phone.id, id)!!.read().over } }
    }
    @Test fun tamilAndAHintAfterALongWait() {
        val id = theirs("மரம்", true); go(Page.Talk(b.id)); rule.tap("Word chain"); rule.see("Begins with “ம”"); assertTrue("not at once", "Give me a hint" !in rule.words())
        rule.work { e.tx { val k = Plays.CHAIN + b.id + "/" + id; val x = json.decodeFromString(ChainBook.serializer(), kv(k)!!.decodeToString()); put(Kv(k, json.encodeToString(ChainBook.serializer(), x.copy(at = x.at - 7 * Engine.HOUR)).encodeToByteArray())) } }
        rule.tap("Give me a hint"); rule.shot("play-11-tamil"); rule.tap("Tie it on"); rule.holds("tied on") { words(id).size == 2 }; assertTrue(words(id)[1] in TAMIL_WORDS)
    }
    @Test fun aWordIsToldQuietlyAndAHiddenChatSaysNothing() {
        val id = theirs("apple"); rule.work { e.plays.add(b.id, id, "eagle") }; home(); answer(id, "early"); rule.holds("told") { "Host has tied on a word" in titles() }
        rule.work { e.chats.change(b.id) { it.copy(locked = true) } }; notes.cancelAll(); rule.work { e.plays.add(b.id, id, "yellow") }; answer(id, "water"); rule.holds("without a name") { "Your contact has tied on a word" in titles() }
        val all = notes.activeNotifications.joinToString { "${it.notification.extras.getCharSequence(Notification.EXTRA_TITLE)} ${it.notification.extras.getCharSequence(Notification.EXTRA_TEXT)}" }; assertTrue(all, "water" !in all && "Host" !in all)
    }
    @Test fun aReminderIsSwitchedOff() { val id = theirs("apple"); go(Page.Chain(b.id, id)); rule.tap("Remind me when it is my turn"); rule.holds("off") { rule.work { e.plays.chainOf(b.id, id)!!.quiet } } }
    @Test fun aDeletedChainIsSaidOnItsPage() { val id = theirs("apple"); go(Page.Chain(b.id, id)); rule.see("apple"); rule.work { b.e.chats.delete(listOf(b.e.dao.message(id)!!), true) }; rule.see("This thread is no longer on this phone.") }

    private fun looks(name: String) {
        rule.work { b.e.plays.ask(app.phone.id, three, 1) }; val id = theirs("apple"); for ((m, t) in listOf("eagle" to "early", "yellow" to "water")) { rule.work { until("my turn") { e.plays.chainOf(b.id, id)?.read()?.turn == true }; e.plays.add(b.id, id, m) }; answer(id, t) }
        rule.holds("all here") { rule.work { e.plays.chainOf(b.id, id)!!.read() }.words.size == 5 }
        fun check(what: String) { rule.mainClock.advanceTimeBy(3_000); rule.shot("play-$name-$what"); val x = rule.stumbles() + rule.crooked(); assertTrue("$what: " + x.joinToString(), x.isEmpty()) }
        go(Page.Talk(b.id)); rule.see("You have one guess"); check("chat"); go(Page.Guess(b.id)); rule.see("Three different things"); check("ask"); go(Page.NewChain(b.id)); rule.see("The first word"); check("begin"); go(Page.Chain(b.id, id)); rule.see("Tie it on"); check("thread"); assertTrue("the newest word is in sight", rule.whole("water"))
    }
    @Test fun looksAsUsual() = looks("usual")
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun looksSmallWithLargeText() = looks("small-large")
    @Config(qualifiers = "night") @Test fun looksAtNight() = looks("night")

    @Test fun everyLetterHasAHint() = runBlocking {
        val book = WordBook.of(app); assertTrue("${book.all.size}", book.all.size > 10_000); assertTrue("apple" in book.all && "apple" in book.known); assertTrue(book.all.all { it.length in 4..6 && it.all { c -> c in 'a'..'z' } })
        for (l in 'a'..'z') assertNotNull("$l", hintFor("a$l", emptyList(), book)); for (w in TAMIL_WORDS) assertNotNull(w, hintFor(w, listOf(w), book)); assertEquals(TAMIL_WORDS, TAMIL_WORDS.mapNotNull { Letters.word(it) })
    }
    @Test fun noWordLiesOnAnother() {
        val r = java.util.Random(4); val sizes = List(120) { androidx.compose.ui.geometry.Size(40f + r.nextInt(160), 40f) }; val at = snake(sizes, 360f, 12f, 10f)
        for (i in at.indices) { assertTrue("inside", at[i].left >= -0.5f && at[i].right <= 360.5f); for (j in 0 until i) assertFalse("$i on $j", at[i].deflate(0.5f).overlaps(at[j])) }
    }
}
