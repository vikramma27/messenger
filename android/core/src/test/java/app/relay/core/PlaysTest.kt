package app.relay.core

import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** "Guess what I am doing" and the word chain, between real phones. */
@RunWith(RobolectricTestRunner::class)
class PlaysTest {
    private val phones = ArrayList<Phone>()
    private lateinit var relay: Relay
    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }
    private suspend fun person(name: String, wired: Boolean = false) = relay.join(name, name.lowercase(), wired).also { phones += it }
    private suspend fun pair(wired: Boolean = false): Pair<Phone, Phone> { val a = person("Host", wired); val b = person("Guest", wired); befriend(a, b); return a to b }
    private val three = listOf("Cooking", "Reading", "Out for a walk")
    private suspend fun Phone.photo() = e.media.prepare(FileKind.IMAGE, "image/jpeg", width = 40, height = 30, thumb = ByteArray(90) { 5 }) { it.write(ByteArray(5_000) { x -> (x * 7).toByte() }) }
    private suspend fun Phone.has(g: String) = until("the message is there") { e.dao.message(g) != null }
    private suspend fun Phone.raw(to: Phone, b: Content) = e.tx { with(e.chats) { say(chat(to.id)!!, b) } }
    /** Everything said until now has been read by the other one. */
    private suspend fun Phone.mark(to: Phone) { val g = e.chats.send(to.id, "Mark"); to.has(g) }
    private suspend fun Phone.words(with: Phone, id: String) = e.plays.chainOf(with.id, id)?.read()?.words.orEmpty().map { it.text }
    private suspend fun Phone.read(with: Phone, id: String) = e.plays.chainOf(with.id, id)!!.read()
    private suspend fun two(): Triple<Phone, Phone, Phone> = coroutineScope {
        val (a, b) = pair(); a.mark(b); val n = Phone("Tablet").also { phones += it }
        val code = a.e.account.openLink(); val joining = async { n.e.account.link(code) {} }
        a.e.account.admit(code, a.e.account.awaitNewcomer(code)!!, history = true); joining.await(); n.online()
        until("copied") { n.e.dao.contact(b.id)?.bond == Bond.FRIEND }; n.over(relay); a.e.chats.change(b.id) { it.copy(dye = 3) }; until("both know each other") { n.e.dao.chat(b.id)?.dye == 3 }
        Triple(a, b, n)
    }

    // ---- guess

    @Test fun theAnswerOpensWithTheGuessOnBothPhones() = runBlocking {
        val (a, b) = pair(); val g = a.e.plays.ask(b.id, three, 1, a.photo()); b.has(g)
        val m = b.e.dao.message(g)!!; assertEquals(three, m.play()!!.ask!!.choices); assertEquals("Guess what I am doing: Cooking, Reading or Out for a walk?", m.body)
        val sealed = b.e.plays.guessOf(g); assertEquals("nothing here says which is right", -1, sealed.right); assertTrue(b.e.dao.files(g).isEmpty())
        val p = m.play()!!.ask!!.photo!!; assertTrue("the place of the photo without its key", p.blob.isNotEmpty() && p.key.isEmpty() && p.thumb.isEmpty()); assertFalse(a.e.dao.files(g).single().key in m.extra)
        b.e.plays.pick(g, 0); until("open on both") { a.e.plays.guessOf(g).open && b.e.plays.guessOf(g).open }
        assertEquals(1, b.e.plays.guessOf(g).right); assertEquals(0, a.e.plays.guessOf(g).guess); assertFalse(b.e.plays.guessOf(g).bad)
        until("and the photo") { b.e.dao.files(g).singleOrNull()?.let { it.state == FileState.READY || runCatching { b.e.media.fetch(it.id) }.isSuccess } == true }
        b.e.plays.pick(g, 1); assertEquals("one guess", 0, b.e.plays.guessOf(g).pick)
    }
    @Test fun theOneWhoAskedIsAwayAndTheGuessWaits() = runBlocking {
        val (a, b) = pair(true); val g = a.e.plays.ask(b.id, three, 2); b.has(g); a.offline()
        b.e.plays.pick(g, 2); b.e.plays.pick(g, 1); val x = b.e.plays.guessOf(g); assertEquals("sealed in", 2, x.pick); assertFalse("nobody can open it but the other phone", x.open)
        a.back(); until("opens by itself") { b.e.plays.guessOf(g).open && a.e.plays.guessOf(g).open }; assertEquals(2, b.e.plays.guessOf(g).right)
    }
    @Test fun aRestartInBetweenLosesNothing() = runBlocking {
        val (a, b) = pair(); val g = a.e.plays.ask(b.id, three, 2, a.photo()); b.has(g); a.down()
        b.e.plays.pick(g, 0); b.down(); b.up(); assertEquals(0, b.e.plays.guessOf(g).pick); a.up()
        until("open", 40) { b.e.plays.guessOf(g).open && a.e.plays.guessOf(g).open }; assertEquals(1, b.e.dao.files(g).size)
    }
    @Test fun anAnswerThatWasChangedIsNotBelieved() = runBlocking {
        val (a, b) = pair(); val g = a.e.plays.ask(b.id, three, 1); b.has(g); val k = a.e.plays.guessOf(g)
        a.e.tx { put(Kv(Plays.GUESS + g, json.encodeToString(GuessBook.serializer(), k.copy(right = 0)).encodeToByteArray())) } // a changed app says another one
        b.e.plays.pick(g, 1); until("noticed") { b.e.plays.guessOf(g).bad }; assertFalse(b.e.plays.guessOf(g).open)
        a.raw(b, GuessMove(g, Plays.OPEN, 1, 1, 1, k.salt)); until("the true one is still taken") { b.e.plays.guessOf(g).open }; assertFalse(b.e.plays.guessOf(g).bad)
        a.raw(b, GuessMove(g, Plays.OPEN, 1, 1, 2, k.salt)); a.mark(b); assertEquals("and stays", 1, b.e.plays.guessOf(g).right)
    }
    @Test fun nonsenseTwiceAndFromTheWrongSideIsLeftOut() = runBlocking {
        val (a, b) = pair(); val g = a.e.plays.ask(b.id, three, 1); b.has(g)
        a.raw(b, GuessMove(g, Plays.PICK, 2, 5)); a.raw(b, GuessMove("../x", Plays.OPEN, 1, 1, 1, "s")); a.raw(b, GuessMove(g, "something new")); a.mark(b); assertEquals("nobody guesses for somebody else", -1, b.e.plays.guessOf(g).pick)
        b.raw(a, GuessMove(g, Plays.PICK, 7, 5)); b.raw(a, GuessMove(g, Plays.OPEN, 1, 1, 0, "s")); b.mark(a); a.e.plays.guessOf(g).let { assertEquals(-1, it.pick); assertEquals(1, it.right) }
        b.e.plays.pick(g, 1); b.raw(a, GuessMove(g, Plays.PICK, 0, 1)); b.mark(a); until("the first one counts") { a.e.plays.guessOf(g).guess == 1 && b.e.plays.guessOf(g).open }
        a.e.tx { with(a.e.chats) { say(chat(b.id)!!, Text("words", play = Play(ask = GuessAsk(listOf("", "b"), "x"))), shows = true) } }
        until("as plain words") { b.text(a.id).any { "Guess what I am doing" in it.body && it.play() == null } }
    }
    @Test fun anAnswerBeforeItsGuessStaysHidden() = runBlocking {
        val (a, b) = pair(); val g = a.e.plays.ask(b.id, three, 1); b.has(g); val k = a.e.plays.guessOf(g)
        a.raw(b, GuessMove(g, Plays.OPEN, 0, 1, 1, k.salt)); a.mark(b); assertFalse("not shown before the guess", b.e.plays.guessOf(g).open)
        b.e.plays.pick(g, 0); assertTrue(b.e.plays.guessOf(g).open); assertEquals(0, b.e.plays.guessOf(g).guess)
    }
    @Test fun aDeletedQuestionTakesItsAnswerAlong() = runBlocking {
        val (a, b) = pair(); val g = a.e.plays.ask(b.id, three, 1, a.photo()); b.has(g)
        a.e.chats.delete(listOf(a.e.dao.message(g)!!), true); assertEquals(GuessBook(), a.e.plays.guessOf(g)); until("deleted there") { b.e.dao.message(g)!!.deleted }
        assertTrue(runCatching { b.e.plays.pick(g, 1) }.isFailure); b.raw(a, GuessMove(g, Plays.PICK, 1, 5)); b.mark(a); assertEquals("a late guess brings nothing back", GuessBook(), a.e.plays.guessOf(g))
    }
    @Test fun twoQuestionsAtOnceAndNeitherIsLost() = runBlocking {
        val (a, b) = pair(); val x = a.e.plays.ask(b.id, three, 1); val y = b.e.plays.ask(a.id, three.reversed(), 0); a.has(y); b.has(x)
        a.e.plays.pick(y, 0); b.e.plays.pick(x, 0); until("both open") { listOf(a, b).all { it.e.plays.guessOf(x).open && it.e.plays.guessOf(y).open } }; assertEquals(0, a.e.plays.guessOf(y).right); assertEquals(1, b.e.plays.guessOf(x).right)
    }
    @Test fun whatIsAskedHasThreeDifferentChoices() = runBlocking {
        val (a, b) = pair()
        for (c in listOf(listOf("a", "b"), listOf("a", "A", "b"), listOf("a", " ", "b"), listOf("a", "b", "c".repeat(Plays.CHOICE + 1)))) assertEquals("guess_three", runCatching { a.e.plays.ask(b.id, c, 0) }.exceptionOrNull()?.message)
        assertTrue(runCatching { a.e.plays.ask(b.id, three, 3) }.isFailure); val g = a.e.plays.ask(b.id, three, 0); b.has(g)
        a.e.chats.edit(a.e.dao.message(g)!!, "other words"); assertEquals("a sealed question stays as it was", three, a.e.dao.message(g)!!.play()!!.ask!!.choices); assertEquals(0L, a.e.dao.message(g)!!.edited)
        b.e.chats.block(a.id, true); assertTrue("not while blocked", runCatching { b.e.plays.pick(g, 0) }.isFailure); assertEquals(-1, b.e.plays.guessOf(g).pick)
        b.e.chats.block(a.id, false); b.e.plays.pick(g, 0); until("afterwards") { b.e.plays.guessOf(g).open }
    }
    @Test fun anOlderAppReadsWordsAndNeverTheAnswer() {
        val f = FileRef(FileKind.IMAGE, "image/jpeg", 9, "blob", "secret-key", "hash", thumb = "small-picture")
        val s = Packet("g", 1, Text("x", listOf(f), play = Play(ask = GuessAsk(three, Plays.seal(three, 1, "salt", "hash", "secret-key"))))).toBytes().decodeToString().substringBefore('\uFFFD')
        assertFalse("secret-key" in s || "small-picture" in s); assertTrue("blob" in s); val t = json.decodeFromString(Packet.serializer(), s).body as Text
        assertTrue("an older app takes a photo from here", t.files.isEmpty()); assertTrue(t.text.startsWith("Guess what I am doing:\n1. Cooking\n2. Reading") && "newest version" in t.text)
        assertTrue("begin with “apple”" in Play(chain = ChainStart("apple")).plain)
    }
    @Test fun forwardedAndAnsweredItGivesNothingAway() = runBlocking {
        val (a, b) = pair(); val c = person("Player"); befriend(a, c); val g = a.e.plays.ask(b.id, three, 1, a.photo())
        a.e.chats.forward(listOf(a.e.dao.message(g)!!), listOf(c.id)); until("words only") { c.text(a.id).any { "Cooking" in it.body } }; val m = c.text(a.id).first { "Cooking" in it.body }; assertNull(m.play()); assertTrue(c.e.dao.files(m.guid).isEmpty())
        val r = a.e.chats.send(b.id, "Well?", reply = a.e.dao.message(g)); b.has(r); assertTrue("no small picture in the quote", b.e.dao.message(r)!!.quoted()!!.thumb.isEmpty())
    }
    @Test fun aSecondPhoneAnswersToo() = runBlocking {
        val (a, b, n) = two(); val g = a.e.plays.ask(b.id, three, 1, a.photo()); n.has(g); b.has(g); until("the tablet knows the answer and has the photo") { n.e.plays.guessOf(g).right == 1 && n.e.dao.files(g).size == 1 }
        a.down(); b.e.plays.pick(g, 0); until("the tablet opens it") { b.e.plays.guessOf(g).open && n.e.plays.guessOf(g).open }; a.up(); until("and the phone hears of it", 40) { a.e.plays.guessOf(g).open }
        val y = b.e.plays.ask(a.id, three, 2); a.has(y); n.has(y); n.e.plays.pick(y, 1); until("guessed on the tablet, seen on the phone") { a.e.plays.guessOf(y).open && a.e.plays.guessOf(y).pick == 1 }
    }

    // ---- word chain

    @Test fun lettersAsAReaderSeesThem() {
        assertEquals(listOf("மா", "லை"), Letters.of("மாலை")); assertEquals("ல", Letters.base("லை")); assertTrue(Letters.follows("மாலை", "லட்டு")); assertTrue(Letters.follows("மரம்", "மாலை")); assertFalse(Letters.follows("மரம்", "ரயில்"))
        assertTrue("no word begins with ன்", Letters.follows("மான்", "நரி")); assertTrue(Letters.follows("பள்", "லட்டு")); assertTrue(Letters.follows("café", "egg")); assertTrue(Letters.follows("apple", "egg")); assertFalse(Letters.follows("apple", "tree"))
        assertEquals("apple", Letters.word("  Apple ")); for (x in listOf("", "a", "two words", "it's", "a1", "🙂🙂", "x".repeat(41), "\u0BCDம")) assertNull(x, Letters.word(x))
        assertTrue("one word in two spellings", Letters.same(Letters.word("cafe\u0301")!!, Letters.word("café")!!))
    }
    @Test fun aThreadGrowsWordByWord() = runBlocking {
        val (a, b) = pair(); val g = a.e.plays.begin(b.id, "Apple", false); until("begun") { b.words(a, g) == listOf("apple") }
        assertEquals("chain_turn", runCatching { a.e.plays.add(b.id, g, "egg") }.exceptionOrNull()?.message)
        for ((w, why) in listOf("tree" to "chain_letter", "two words" to "chain_word", "élan" to "chain_word")) assertEquals(why, runCatching { b.e.plays.add(a.id, g, w) }.exceptionOrNull()?.message)
        b.e.plays.add(a.id, g, "Eagle"); until("came") { a.words(b, g).size == 2 }; assertTrue(a.read(b, g).turn); assertEquals("chain_twice", runCatching { a.e.plays.add(b.id, g, "eagle") }.exceptionOrNull()?.message)
        a.e.plays.add(b.id, g, "early"); until("three") { b.words(a, g) == listOf("apple", "eagle", "early") }
        b.down(); b.up(); assertEquals("after a restart", 3, b.words(a, g).size); assertTrue(b.read(a, g).turn)
    }
    @Test fun tamilWordsInAFreeChain() = runBlocking {
        val (a, b) = pair(); val g = a.e.plays.begin(b.id, "மரம்", true); until("begun") { b.words(a, g).size == 1 }; b.e.plays.add(a.id, g, "மான்"); until("two") { a.words(b, g).size == 2 }
        a.e.plays.add(b.id, g, "நரி"); until("three") { b.words(a, g) == listOf("மரம்", "மான்", "நரி") }; assertEquals("chain_word", runCatching { a.e.plays.begin(b.id, "மரம்", false) }.exceptionOrNull()?.message)
    }
    @Test fun inAnyOrderAndTwiceItIsTheSameThread() {
        fun w(id: String, on: String, t: String, at: Long, mine: Boolean) = ChainItem(id, 0, on, t, at, mine)
        val all = listOf(w("b", "g", "egg", 2, false), w("c", "b", "green", 3, true), w("d", "c", "nest", 4, false), w("x", "b", "gold", 2, true), w("y", "c", "egg", 1, false), w("z", "d", "tea", 5, false), ChainItem("s", 1, "", at = 6, mine = true))
        val b = ChainBook("g", "p", ChainStart("apple"), true, 1); val want = listOf("apple", "egg", "green", "nest")
        repeat(40) { n -> val t = b.copy(items = all.shuffled(java.util.Random(n.toLong()))).read(); assertEquals(want, t.words.map { it.text }); assertEquals("s", t.stop?.id) }
        assertTrue("a missing link is noticed", b.copy(items = all - all[1]).lacks); assertFalse(b.copy(items = all).lacks)
        // the other phone sees the same from its side
        assertEquals(want, b.copy(mine = false, items = all.map { it.copy(mine = !it.mine) }).read().words.map { it.text })
    }
    @Test fun aLostWordIsAskedForAndNobodySpeaksForTheOther() = runBlocking {
        val (a, b) = pair(); val g = a.e.plays.begin(b.id, "apple", false); until("begun") { b.words(a, g).size == 1 }
        val lost = ChainItem(newId(), 0, g, "egg", b.e.now()); b.e.tx { val k = Plays.CHAIN + a.id + "/" + g; val x = json.decodeFromString(ChainBook.serializer(), kv(k)!!.decodeToString()); put(Kv(k, json.encodeToString(ChainBook.serializer(), x.copy(items = listOf(lost))).encodeToByteArray())) }
        b.raw(a, ChainMove(g, Plays.ADD, listOf(ChainItem(newId(), 1, "", at = b.e.now()), ChainItem(newId(), 0, lost.id, "goose", b.e.now(), mine = false)))); b.mark(a); assertEquals("a word in somebody's mouth", listOf("apple"), a.words(b, g))
        b.raw(a, ChainMove(g, Plays.ADD, listOf(ChainItem(newId(), 0, newId(), "nest", b.e.now())))); until("asked for and there") { a.words(b, g) == listOf("apple", "egg") }
    }
    @Test fun nonsenseOfAChangedAppChangesNothing() = runBlocking {
        val (a, b) = pair(); val g = a.e.plays.begin(b.id, "apple", false); until("begun") { b.words(a, g).size == 1 }; val t = b.e.now()
        b.raw(a, ChainMove(g, Plays.ADD, listOf(ChainItem(newId(), 0, g, "tree", t), ChainItem(newId(), 0, g, "e g", t), ChainItem("../x", 0, g, "egg", t), ChainItem(newId(), 9, g, "egg", t), ChainItem(newId(), 0, g, "ecru", t + 99 * Engine.DAY), ChainItem(newId(), 0, g, "எறும்பு", t))))
        b.raw(a, ChainMove("no", Plays.ADD)); b.raw(a, ChainMove(g, "new")); b.raw(a, ChainMove(g, Plays.ADD, start = ChainStart("zebra"), first = true)); repeat(3) { b.raw(a, ChainMove(newId(), Plays.ADD, listOf(ChainItem(newId(), 0, g, "egg", t)))) }
        b.mark(a); assertEquals(listOf("apple"), a.words(b, g)); assertFalse(a.read(b, g).turn); b.e.plays.add(a.id, g, "egg"); until("and a true word still comes") { a.words(b, g).size == 2 }
    }
    @Test fun theEndIsAgreedOn() = runBlocking {
        val (a, b) = pair(); val g = a.e.plays.begin(b.id, "apple", false); until("begun") { b.words(a, g).size == 1 }
        a.e.plays.stop(b.id, g); until("asked") { b.read(a, g).stop?.mine == false }; assertFalse(a.read(b, g).over); b.e.plays.goOn(a.id, g); until("refused") { a.read(b, g).stop == null }
        b.e.plays.add(a.id, g, "egg"); until("it goes on") { a.words(b, g).size == 2 }; b.e.plays.stop(a.id, g); until("asked again") { a.read(b, g).stop != null }; b.e.plays.goOn(a.id, g); until("taken back") { a.read(b, g).stop == null }
        b.e.plays.stop(a.id, g); until("a third time") { a.read(b, g).stop != null }; a.e.plays.stop(b.id, g); until("over on both") { a.read(b, g).over && b.read(a, g).over }; assertEquals("chain_over", runCatching { a.e.plays.add(b.id, g, "goat") }.exceptionOrNull()?.message)
    }
    @Test fun bothAskForTheEndAtOnce() = runBlocking {
        val (a, b) = pair(true); val g = a.e.plays.begin(b.id, "apple", false); until("begun") { b.words(a, g).size == 1 }; a.offline(); b.offline()
        a.e.plays.stop(b.id, g); b.e.plays.add(a.id, g, "egg"); b.e.plays.stop(a.id, g); a.back(); b.back(); until("over", 40) { a.read(b, g).over && b.read(a, g).over }; assertEquals(a.words(b, g), b.words(a, g)); assertEquals(2, a.words(b, g).size)
    }
    @Test fun bothBeginAtOnceAndTwoThreadsGrow() = runBlocking {
        val (a, b) = pair(); val x = a.e.plays.begin(b.id, "apple", false); val y = b.e.plays.begin(a.id, "river", false); until("both on both") { a.words(b, y).size == 1 && b.words(a, x).size == 1 }
        a.e.plays.add(b.id, y, "rain"); b.e.plays.add(a.id, x, "egg"); until("each its own") { b.words(a, y).size == 2 && a.words(b, x).size == 2 }
        repeat(Plays.CHAINS - 2) { a.e.plays.begin(b.id, "apple", false) }; assertEquals("chain_many", runCatching { a.e.plays.begin(b.id, "apple", false) }.exceptionOrNull()?.message)
    }
    @Test fun aDeletedChainEndsOnBothAndNothingComesBack() = runBlocking {
        val (a, b) = pair(); val g = a.e.plays.begin(b.id, "apple", false); until("begun") { b.words(a, g).size == 1 }; a.e.chats.delete(listOf(a.e.dao.message(g)!!), true); until("gone there") { b.e.plays.chainOf(a.id, g) == null }; assertNull(a.e.plays.chainOf(b.id, g))
        b.raw(a, ChainMove(g, Plays.ADD, listOf(ChainItem(newId(), 0, g, "egg", b.e.now())))); b.mark(a); assertNull(a.e.plays.chainOf(b.id, g))
        val h = a.e.plays.begin(b.id, "apple", false); until("begun again") { b.words(a, h).size == 1 }; a.e.chats.clear(b.id, true); assertNull("the chat took it along", a.e.plays.chainOf(b.id, h))
        b.e.plays.add(a.id, h, "egg"); until("the other one is told") { b.read(a, h).gone }; assertNull(a.e.plays.chainOf(b.id, h)); assertNull("and no deleted chat comes back", a.e.dao.chat(b.id))
    }
    @Test fun whileBlockedNothingGoesAndAfterwardsItGoesOn() = runBlocking {
        val (a, b) = pair(); val g = a.e.plays.begin(b.id, "apple", false); until("begun") { b.words(a, g).size == 1 }; b.e.chats.block(a.id, true); assertTrue(runCatching { b.e.plays.add(a.id, g, "egg") }.isFailure)
        b.e.chats.block(a.id, false); b.e.plays.add(a.id, g, "egg"); until("afterwards") { a.words(b, g).size == 2 }
    }
    @Test fun aSecondPhonePlaysTheSameThread() = runBlocking {
        val (a, b, n) = two(); val g = a.e.plays.begin(b.id, "apple", false); until("on all three") { listOf(b).all { it.words(a, g).size == 1 } && n.words(b, g).size == 1 }; b.e.plays.add(a.id, g, "egg"); until("everywhere") { a.words(b, g).size == 2 && n.words(b, g).size == 2 }
        assertTrue(n.read(b, g).turn); n.e.plays.add(b.id, g, "goat"); until("from the tablet") { a.words(b, g).size == 3 && b.words(a, g).size == 3 }; assertFalse(a.read(b, g).turn)
    }
    @Test fun aReminderComesByDayOnceAndCanBeSwitchedOff() = runBlocking {
        val (a, b) = pair(); val g = a.e.plays.begin(b.id, "apple", false); until("begun") { b.words(a, g).size == 1 }; val zone = ZoneId.of("Asia/Kolkata"); val d = LocalDate.now(zone).plusDays(3)
        fun at(h: Int, plus: Long = 0) = d.plusDays(plus).atTime(h, 0).atZone(zone).toInstant().toEpochMilli()
        val now = System.currentTimeMillis(); assertNull("not at once", b.e.plays.due(now, zone)); val first = b.e.plays.next(now, zone)!!; assertTrue("not before twenty hours", first - now >= 19 * Engine.HOUR); assertNull("it is the other one's turn", a.e.plays.next(now, zone))
        assertNull("not at night", b.e.plays.due(at(3), zone)); assertEquals(g, b.e.plays.due(at(11), zone)?.id); assertNull("once a day", b.e.plays.due(at(15), zone)); assertEquals(g, b.e.plays.due(at(12, 1), zone)?.id); assertEquals(g, b.e.plays.due(at(13, 2), zone)?.id); assertNull("three times and no more", b.e.plays.next(at(14, 2), zone))
        b.e.plays.add(a.id, g, "egg"); until("came") { a.words(b, g).size == 2 }; assertEquals(g, a.e.plays.chainOf(b.id, g)?.id); a.e.plays.remind(b.id, g, false); assertNull("switched off", a.e.plays.next(now, zone)); a.e.plays.remind(b.id, g, true); assertNotNull(a.e.plays.next(now, zone))
    }
    @Test fun aChainStaysWhereMessagesDisappear() = runBlocking {
        val (a, b) = pair(); a.e.chats.setTimer(b.id, 3600); val g = a.e.plays.begin(b.id, "apple", false); val q = a.e.plays.ask(b.id, three, 1); b.has(q); b.has(g)
        for (x in listOf(a, b)) { assertEquals(0, x.e.dao.message(g)!!.timer); assertEquals("a question does not stay", 3600, x.e.dao.message(q)!!.timer) }
    }
    @Test fun aLongThreadIsFullInTime() {
        val b = ChainBook("g", "p", ChainStart("aa", true), true, 1); var on = "g"
        val items = (1..Plays.WORDS + 20).map { i -> ChainItem("i$i", 0, on, "a" + ('a' + i / 26 % 26) + ('a' + i % 26) + "a", i + 1L, i % 2 == 0).also { on = it.id } }
        val t0 = System.nanoTime(); val t = b.copy(items = items).read(); assertEquals(Plays.WORDS, t.words.size); assertTrue(t.full && t.over && !t.turn); assertTrue("quickly", System.nanoTime() - t0 < 1_000_000_000)
    }
}
