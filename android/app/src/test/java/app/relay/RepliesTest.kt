package app.relay

import java.io.File
import app.relay.core.TraceKind
import app.relay.core.Trace
import android.location.Location
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import app.relay.ai.Assistant
import app.relay.ai.Brain
import app.relay.ai.MODELS
import app.relay.calls.Call
import app.relay.core.Bond
import app.relay.core.Chat
import app.relay.core.ChatKind
import app.relay.core.Contact
import app.relay.core.FileKind
import app.relay.core.FileRow
import app.relay.core.FileState
import app.relay.core.Member
import app.relay.core.Message
import app.relay.core.Phone
import app.relay.core.Quote
import app.relay.core.Spot
import app.relay.core.until
import app.relay.core.json
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.time.LocalDate
import java.time.ZoneId

/** The answers offered above the text field: the person's own words for this person, nothing of another chat, nothing that is nobody's business, and nothing at all when nothing fits. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class RepliesTest {
    /** A model that never comes to an end, and counts who asks it. */
    private class Stuck : Brain {
        override val name = "Stuck"; override val reach = 5_000
        @Volatile var asked = 0
        override fun ask(rules: String, text: String): Flow<String> = flow { asked++; awaitCancellation() }
        override fun close() = Unit
    }

    private var n = 0
    private lateinit var graphs: Graph
    private fun bench(brain: Brain? = null, work: suspend Phone.(Assistant) -> Unit) {
        val app = ApplicationProvider.getApplicationContext<Application>()
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        val phone = Phone("Local User phone")
        try {
            val g = BenchGraph(app, phone).also { it.state.value = Graph.State.Open(phone.e); graphs = it }
            val a = if (brain == null) Assistant(g, { emptyList() }) else Assistant(g, { emptyList() }, { _, _ -> brain })
            if (brain != null) a.models.file(MODELS.first()).apply { parentFile!!.mkdirs(); writeText("model") }
            runBlocking { phone.e.save { it.copy(ai = true) }; phone.work(a) }
            if (brain != null) a.models.drop(MODELS.first())
        } finally { phone.close() }
    }

    private suspend fun Phone.person(id: String, name: String = id, locked: Boolean = false, timer: Int = 0, bond: Int = Bond.FRIEND) =
        e.tx { put(Contact(id, handle = id, name = name, bond = bond)); put(Chat(id, ChatKind.DIRECT, locked = locked, timer = timer)) }
    private suspend fun Phone.group(id: String, vararg people: String) = e.tx { put(Chat(id, ChatKind.GROUP, title = "Weekend")); people.forEach { put(Member(id, it, false)) } }

    private fun at(day: Int, hour: Int): Long = LocalDate.now(ZoneId.systemDefault()).minusDays(day.toLong()).atTime(hour, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** Some lines a minute apart, "Me: " before one's own, [day] days ago. */
    private suspend fun Phone.said(chat: String, day: Int, vararg lines: String, hour: Int = 13, who: String = chat, timer: Int = 0, forwarded: Int = 0): List<Long> = e.tx {
        lines.mapIndexed { i, s -> val mine = s.startsWith("Me: "); add(Message(guid = "r-${n++}", chat = chat, sender = if (mine) "" else who, mine = mine, at = at(day, hour) + i * 60_000L, body = s.removePrefix("Me: "), timer = timer, forwarded = forwarded)) }
    }
    /** The same talk on many days. */
    private suspend fun Phone.often(chat: String, times: Int, vararg lines: String, hour: Int = 13, from: Int = 2) = repeat(times) { said(chat, from + it, *lines, hour = hour) }
    /** What comes now, some hours after whatever came before, and what is offered for it. */
    private suspend fun Phone.comes(a: Assistant, chat: String, vararg lines: String, who: String = chat): List<String> {
        moved += 3 * 3_600_000L
        e.tx { lines.forEachIndexed { i, s -> add(Message(guid = "r-${n++}", chat = chat, sender = who, mine = false, at = e.now() - (lines.size - i) * 1_000L, body = s)) } }
        return a.replies(chat)
    }
    private fun List<String>.has(part: String) = any { it.contains(part, true) }

    // ---- one's own words

    /** The same question from two people, spelled in two ways: each gets the words this person uses with them. */
    @Test fun eachPersonIsAnsweredInTheWordsUsedWithThem() = bench { a ->
        person("host", "Host"); person("contact", "Contact")
        often("host", 4, "Saptiya da?", "Me: ippo dhaan sapten da machan"); often("contact", 4, "Saptingala?", "Me: Sapten nga, neenga saptingala")
        val h = comes(a, "host", "saapteya da"); val c = comes(a, "contact", "Sapteengala")
        assertTrue("$h", h.first() == "ippo dhaan sapten da machan"); assertFalse("$h", h.has("neenga"))
        assertTrue("$c", c.first() == "Sapten nga, neenga saptingala"); assertFalse("$c", c.has("machan") || c.has(" da"))
    }

    @Test fun tamilLettersAndEnglishAreLearnedToo() = bench { a ->
        person("host", "Host"); person("contact", "Contact")
        often("host", 3, "எங்க இருக்க?", "Me: கடைல நிக்கிறேன்"); often("contact", 3, "Where are you?", "Me: still at the library")
        assertEquals("கடைல நிக்கிறேன்", comes(a, "host", "எங்கே இருக்கே").first())
        assertEquals("still at the library", comes(a, "contact", "where r u").first())
    }

    /** Several short lines in a row are one question, and one answer in several lines is learned line by line. */
    @Test fun severalShortLinesBelongTogether() = bench { a ->
        person("host", "Host")
        often("host", 4, "Dei", "enga iruka", "seekiram vaa", "Me: vandhutte iruken da", "Me: traffic la maatikiten")
        val r = comes(a, "host", "dei", "enga irukka", "sikram va")
        assertTrue("$r", "vandhutte iruken da" in r && "traffic la maatikiten" in r)
    }

    @Test fun atMostThreeAndNoTwoThatSayTheSame() = bench { a ->
        person("host", "Host")
        listOf("seri", "Seri da", "sari", "ok da", "innaiku mudiyadhu", "apram solren", "seri da", "nee poi vaangiko").forEachIndexed { i, s -> said("host", i + 2, "kadaiku polama?", "Me: $s") }
        val r = comes(a, "host", "Kadaikku polaama")
        assertTrue("$r", r.size in 1..3); assertTrue("$r", r.count { it.lowercase().trim().removeSuffix(" da") in setOf("seri", "sari", "ok") } <= 1)
    }

    // ---- when little is known

    @Test fun aNewContactGetsAStartInTheLanguageOfTheChat() = bench { a ->
        person("host", "Host"); person("contact", "Contact"); person("guest", "Guest"); person("player", "Player")
        said("host", 1, "naan ooruku vandhuten da", "Me: super da eppo vandha")
        val tl = comes(a, "host", "Have you eaten?")
        assertTrue("never English in a Tanglish chat: $tl", tl.has("sapten") && !tl.has("yes") && !tl.has("not yet"))
        assertTrue(comes(a, "contact", "Have you had lunch?").has("not yet"))
        assertTrue(comes(a, "guest", "சாப்பிட்டீங்களா?").has("சாப்பிட்டேன்"))
        assertTrue(comes(a, "player", "Thanks a lot!").isNotEmpty())
    }

    /** The start is spelled as this chat spells it. */
    @Test fun theStartTakesOverTheSpellingOfTheChat() = bench { a ->
        person("host", "Host")
        said("host", 1, "naalaiku varren", "Me: sari", "Me: naanum saaptitu varen"); said("host", 2, "bus la iruken", "Me: sari sari")
        val r = comes(a, "host", "milk vaangitu vaa")
        assertTrue("$r", r.any { it.equals("sari", true) } && r.none { it.contains("seri", true) })
    }

    @Test fun whereNothingFitsNothingIsShown() = bench { a ->
        person("host", "Host")
        said("host", 1, "naalaiku varen da", "Me: seri da")
        for (s in listOf("The train to the mountains was late", "Where is the blue folder?", "Blue or green?", "ok", "seri", "Avan nethu oru padam paathan")) assertEquals(s, emptyList<String>(), comes(a, "host", s))
    }

    @Test fun nothingIsOfferedForMoneySecretsPromisesAndLove() = bench { a ->
        person("host", "Host")
        often("host", 4, "Can you send me 500?", "Me: Sure, sending"); often("host", 4, "I love you", "Me: love you too", hour = 15); often("host", 4, "what is the otp", "Me: wait I tell you", hour = 17)
        for (s in listOf("Can you send me 5000 rupees?", "konjam panam anuppuda", "gpay pannu da please", "what is the OTP?", "wifi password enna", "I love you", "Promise me you will come", "sathiyama varuviya?", "un account number anuppu"))
            assertEquals(s, emptyList<String>(), comes(a, "host", s))
    }

    /** What follows money or a password at once may still be about it: nothing is offered until this person has answered. */
    @Test fun afterMoneyItStaysSilentUntilOneAnswers() = bench { a ->
        person("host", "Host"); often("host", 4, "Shall I pick you up?", "Me: Yes please")
        assertEquals(emptyList<String>(), comes(a, "host", "Can you send me 5000 rupees?", "Shall I pick you up?")); assertEquals(emptyList<String>(), comes(a, "host", "The wifi password is Sunflower", "Shall I pick you up?"))
        e.tx { add(Message(guid = "own", chat = "host", sender = "", mine = true, at = e.now(), body = "Good night, see you")) }
        assertTrue(comes(a, "host", "Shall I pick you up?").has("Yes please"))
    }

    @Test fun sadNewsNeverGetsACheerfulAnswer() = bench { a ->
        person("host", "Host"); person("contact", "Contact")
        often("host", 6, "Naan vandhuten da", "Me: super da 😂"); often("host", 6, "match jeyichutom", "Me: semma 🎉", hour = 18)
        for (s in listOf("Thatha irandhutaru da", "My grandfather passed away this morning", "தாத்தா காலமாயிட்டாரு", "appa hospital la irukaru", "exam la fail aayiten da")) for (c in listOf("host", "contact")) {
            val r = comes(a, c, s)
            assertTrue("$s: $r", r.none { x -> listOf("super", "semma", "great", "haha", "thanks", "nice", "seri", "ok", "😂", "🎉", "👍", "😊").any { x.contains(it, true) } })
        }
    }

    // ---- nobody else's business

    @Test fun whatWasSaidInOneChatNeverShowsUpInAnother() = bench { a ->
        person("host", "Host"); person("contact", "Contact"); person("guest", "Guest")
        often("host", 8, "enga iruka?", "Me: lake pakkathula ukkandhuruken"); often("guest", 8, "enga iruka?", "Me: lake pakkathula ukkandhuruken", hour = 16)
        assertTrue(comes(a, "host", "enga iruka").has("lake"))
        val r = comes(a, "contact", "enga irukka?")
        assertFalse("two people are not three: $r", r.has("lake"))
    }

    /** Only a short everyday phrase that three different people have heard goes further, never an unusual one. */
    @Test fun onlyEverydayPhrasesUsedWithThreePeopleCross() = bench { a ->
        listOf("host", "contact", "guest", "player").forEach { person(it, it.replaceFirstChar(Char::uppercase)) }
        for (c in listOf("host", "contact")) { often(c, 4, "eppo varuva?", "Me: innum konja neram aagum"); often(c, 4, "Enna aachu?", "Me: enaku velai pochu", hour = 18) }
        assertFalse(comes(a, "player", "eppo varuva").has("konja neram aagum"))
        often("guest", 4, "eppo varuva?", "Me: innum konja neram aagum"); often("guest", 4, "Enna aachu?", "Me: enaku velai pochu", hour = 18)
        a.forgetReplies() // a new start of the app: the phrases are read anew
        val r = comes(a, "player", "eppo varuva")
        assertTrue("$r", r.has("konja neram aagum"))
        assertFalse("a private matter told to three people stays with them", comes(a, "player", "enna aachu?").has("velai"))
    }

    @Test fun lockedDisappearingAndBlockedChatsTeachNothing() = bench { a ->
        person("host", "Host", locked = true); person("contact", "Contact", timer = 3600); person("guest", "Guest", bond = Bond.BLOCKED); person("player", "Player"); person("other", "Somebody"); person("fourth", "Local User Two")
        for (c in listOf("host", "contact", "guest", "other")) often(c, 5, "eppo varuva?", "Me: innum konja neram aagum")
        assertFalse(comes(a, "player", "eppo varuva").has("konja neram aagum"))
        for (c in listOf("host", "contact")) assertFalse("nor inside the chat itself: $c", comes(a, c, "eppo varuva").has("konja neram aagum"))
        // Open while it was learned, hidden afterwards: forgotten at once, without a new start.
        for (c in listOf("fourth", "third")) { if (c == "third") person(c, "Third"); often(c, 5, "eppo varuva?", "Me: innum konja neram aagum") }
        a.forgetReplies(); assertTrue(comes(a, "player", "eppo varuva da").has("konja neram aagum"))
        e.tx { put(chat("third")!!.copy(locked = true)) }
        assertFalse(comes(a, "player", "eppo varuva").has("konja neram aagum"))
    }

    @Test fun messagesThatDisappearAreForwardedOrOpenOnceTeachNothing() = bench { a ->
        person("host", "Host")
        repeat(4) { said("host", 2 + it, "enna panra?", "Me: secret garden la iruken", timer = 60) }
        repeat(4) { said("host", 2 + it, "enna panra?", "Me: forwarded garden la iruken", hour = 15, forwarded = 1) }
        repeat(4) { val ids = said("host", 2 + it, "enna panra?", "Me: once garden la iruken", hour = 17); e.tx { val m = latest("host", 50).map { x -> x.message }.first { x -> x.id == ids[1] }; add(FileRow(message = m.guid, kind = FileKind.IMAGE, mime = "image/jpeg", size = 1, key = "", state = FileState.READY, once = true)) } }
        assertFalse(comes(a, "host", "enna panra").has("garden"))
    }

    @Test fun neverNumbersCodesAddressesLinksOrNames() = bench { a ->
        person("host", "Host"); person("contact", "Guest Player"); person("third", "Kingfisher")
        val bad = listOf("room 402 la iruken", "https://example.org/map", "sunflower@example", "rs aayiram kudu", "12 Lake Street", "Kingfisher kooda iruken", "Pin 4411", "door no ettu, lake road", "₹ kudukanum", "மீன்கொத்தி வீட்ல ௧௨", "sathiyama veetla dhaan", "guest player kooda iruken", "the password is tulip")
        bad.forEachIndexed { i, s -> repeat(4) { said("host", 2 + it, "enga iruka?", "Me: $s", hour = 8 + i) } }
        val r = comes(a, "host", "enga iruka")
        assertTrue("$r", bad.none { b -> r.has(b) }); assertTrue("$r", r.none { it.any(Char::isDigit) })
        // The word that was told when somebody asked for it is no answer for later.
        person("fourth", "Fourth"); often("fourth", 5, "wifi password enna?", "Me: sunflower"); often("fourth", 3, "enna panra?", "Me: summa iruken", hour = 18)
        assertFalse(comes(a, "fourth", "wifi enna aachu?").has("sunflower"))
    }

    /** In a group the words belong to the person they were said to: "anna" for one is not for the other. */
    @Test fun formsOfAddressBelongToThePersonAlsoInAGroup() = bench { a ->
        person("host", "Host"); person("contact", "Contact"); group("g", "host", "contact")
        repeat(5) { said("g", 2 + it, "naalaiku match ku varuviya?", "Me: kandippa illa anna", who = "host") }
        val r = comes(a, "g", "naalaiku match ku varuviya?", who = "contact")
        assertFalse("$r", r.has("anna"))
        assertTrue(comes(a, "g", "naalaiku match ku varuviya?", who = "host").has("anna"))
        assertFalse("nor in their own chat", comes(a, "host", "naalaiku match ku varuviya?").has("kandippa"))
    }

    @Test fun whatIsDeletedOrChangedIsForgotten() = bench { a ->
        person("host", "Host")
        val ids = (0 until 4).flatMap { said("host", 2 + it, "enga iruka?", "Me: lake pakkathula ukkandhuruken") }
        assertTrue(comes(a, "host", "enga iruka").has("lake"))
        e.tx { latest("host", 50).map { it.message }.filter { it.id in ids && it.mine }.forEach { update(it.copy(body = "", deleted = true)) } }
        assertFalse(comes(a, "host", "enga irukka").has("lake"))
        val more = (0 until 4).flatMap { said("host", 2 + it, "enna panra?", "Me: thottathula velai", hour = 19) }
        assertTrue(comes(a, "host", "enna panra").has("thottathula"))
        e.tx { latest("host", 50).map { it.message }.filter { it.id in more && it.mine }.forEach { update(it.copy(body = "summa iruken", edited = e.now())) } }
        val r = comes(a, "host", "enna pandra")
        assertTrue("$r", !r.has("thottathula") && r.has("summa iruken"))
    }

    /** Nothing is written down: not into the store, so into no backup, and not into Android's log. */
    @Test fun nothingIsKeptAndNothingGoesIntoTheLog() = bench { a ->
        person("host", "Host"); often("host", 4, "enga iruka?", "Me: lake pakkathula ukkandhuruken")
        val before = e.tx { kvStarting("").associate { it.k to it.v.toList() } }
        ShadowLog.clear()
        assertTrue(comes(a, "host", "enga iruka").has("lake")); comes(a, "host", "enga iruka da")
        assertEquals(before, e.tx { kvStarting("").associate { it.k to it.v.toList() } })
        assertTrue(ShadowLog.getLogs().none { (it.msg.orEmpty() + it.throwable).let { m -> "lake" in m || "enga" in m } })
    }

    // ---- it goes on learning

    @Test fun whatIsShownAndNeverTakenGoesDown() = bench { a ->
        person("host", "Host")
        val first = comes(a, "host", "saptiya?").first()
        var r = emptyList<String>()
        repeat(7) { e.tx { add(Message(guid = "r-${n++}", chat = "host", sender = "", mine = true, at = e.now(), body = "pasi illa da")) }; r = comes(a, "host", "saptiya?") }
        assertEquals("what is written instead comes first", "pasi illa da", r.first())
        assertTrue("$first is still first: $r", first !in r)
    }

    // ---- light, and without waiting

    @Test fun theRowDoesNotWaitForAModelAndNoneWritesIt() { val stuck = Stuck(); bench(stuck) { a ->
        person("host", "Host"); often("host", 3, "enga iruka?", "Me: lake pakkathula ukkandhuruken")
        val r = withTimeoutOrNull(1_400) { comes(a, "host", "enga iruka") }
        assertNotNull(r); assertTrue("$r", r!!.has("lake")); assertEquals(0, stuck.asked)
    } }

    @Test fun offMeansOff() = bench { a ->
        person("host", "Host")
        e.save { it.copy(aiReplies = false) }; assertEquals(emptyList<String>(), comes(a, "host", "saptiya?"))
        e.save { it.copy(aiReplies = true, ai = false) }; assertTrue("it needs no assistant", comes(a, "host", "saptiya da?").isNotEmpty())
    }

    /** The answer to a message that is quoted counts for that message, not for the one before it. */
    @Test fun aQuotedMessageIsWhatWasAnswered() = bench { a ->
        person("host", "Host")
        repeat(4) { d -> e.tx {
            val q = "q-$d"
            add(Message(guid = q, chat = "host", sender = "host", mine = false, at = at(2 + d, 13), body = "enga iruka?"))
            add(Message(guid = "x-$d", chat = "host", sender = "host", mine = false, at = at(2 + d, 13) + 60_000, body = "saptiya?"))
            add(Message(guid = "y-$d", chat = "host", sender = "", mine = true, at = at(2 + d, 13) + 120_000, body = "thottathula iruken", reply = json.encodeToString(Quote.serializer(), Quote(q, "host", "enga iruka?"))))
        } }
        assertTrue(comes(a, "host", "enga iruka").has("thottathula")); assertFalse(comes(a, "host", "saptiya").has("thottathula"))
    }

    /** A chat with 50,000 messages, and thirty others: only a bounded part is read. */
    @Test fun aLongChatIsNoSlowerThanAShortOne() = bench { a ->
        person("host", "Host"); repeat(30) { p -> person("p$p", "Person$p"); often("p$p", 20, "saptiya?", "Me: sapten") }
        fun fill(from: Int, to: Int) = runBlocking { e.tx { for (i in from until to) add(Message(guid = "l-$i", chat = "host", sender = if (i % 2 == 0) "host" else "", mine = i % 2 == 1, at = at(1, 12) - (50_000 - i) * 120_000L, body = if (i % 2 == 0) listOf("saptiya?", "enga iruka?", "naalaiku varuviya?", "meeting mudinjidha")[i / 2 % 4] else listOf("sapten da", "office la iruken", "varen", "innum illa")[i / 2 % 4])) } }
        suspend fun time(): Double { repeat(15) { a.replies("host") }; val t = (0 until 15).map { val t0 = System.nanoTime(); assertTrue(a.replies("host").isNotEmpty()); (System.nanoTime() - t0) / 1e6 }; return t.sorted()[7] }
        comes(a, "host", "saptiya da?")
        fill(48_000, 50_000); val short = time()
        fill(0, 48_000); val long = time()
        java.io.File("build/measurements").mkdirs(); java.io.File("build/measurements/replies-time.txt").writeText("2,000 messages: %.1f ms\n50,000 messages: %.1f ms\n".format(short, long))
        println("REPLIES 2,000 messages: %.1f ms, 50,000 messages: %.1f ms".format(short, long))
        assertTrue("$short ms, then $long ms", long < 25 && long < short * 2 + 5)
    }

    // ---- what this person writes by themselves

    private suspend fun Phone.daily(chat: String, text: String, days: IntRange = 1..8, hour: Int = 13, timer: Int = 0) = days.forEach { said(chat, it, "Me: $text", hour = hour, timer = timer) }
    private suspend fun Phone.clock(hour: Int) { moved += at(0, hour) - e.now() }
    private fun place(lat: Double) = Location("gps").apply { latitude = lat; longitude = 80.0; accuracy = 20f; time = System.currentTimeMillis() }

    /** Nobody wrote: what is usually said here at this time stands ready, in its own chat only, and nothing is sent. */
    @Test fun aHabitIsOfferedWhenTheChatIsOpened() = bench { a ->
        person("host", "Host"); person("contact", "Contact"); daily("host", "lunch ku poren da"); daily("contact", "Any updates?", hour = 9); clock(13)
        val before = e.tx { spoken("host", 100) }.size
        assertEquals(listOf("lunch ku poren da"), a.offers("host").texts); assertEquals(emptyList<String>(), a.offers("contact").texts)
        assertEquals("nothing is sent by itself", before, e.tx { spoken("host", 100) }.size)
        clock(16); assertEquals(emptyList<String>(), a.offers("host").texts)
    }

    @Test fun hiddenDisappearingAndBlockedChatsHaveNoHabits() = bench { a ->
        person("host", locked = true); person("contact", timer = 3600); person("guest", bond = Bond.BLOCKED); person("player")
        for (c in listOf("host", "contact", "guest")) daily(c, "lunch ku poren da"); daily("player", "lunch ku poren da", timer = 60); clock(13)
        for (c in listOf("host", "contact", "guest", "player")) assertEquals(c, emptyList<String>(), a.offers(c).texts)
        assertTrue("nor on the page", a.learned().isEmpty())
    }

    @Test fun badNewsIsNoMomentForAHabit() = bench { a ->
        person("host", "Host"); daily("host", "lunch ku poren da 😊"); clock(13)
        e.tx { add(Message(guid = "sad", chat = "host", sender = "host", mine = false, at = e.now() - 4 * 3_600_000L, body = "Thatha irandhutaru")) }
        assertEquals(emptyList<String>(), a.offers("host").texts)
    }

    /** Without a yes the place is not even asked for; with it a place has a number and a point, and nothing else. */
    @Test fun placesOnlyAfterAYes() = bench { a ->
        person("host", "Host"); daily("host", "lunch ku poren da"); daily("host", "Any updates?", hour = 9); clock(13); var looked = 0; a.spot = { looked++; place(13.0) }
        a.offers("host"); assertEquals(0, looked); assertTrue(e.tx { spots() }.isEmpty())
        a.places(true); e.tx { add(Message(guid = "own", chat = "host", sender = "", mine = true, at = e.now(), body = "lunch ku poren da")) }; a.offers("host")
        assertEquals(1, looked); assertEquals(1, e.tx { spots() }.size); assertEquals(1, e.tx { traces("host", listOf(TraceKind.WROTE)) }.size)
        a.spot = { place(13.0008) }; a.offers("host"); assertEquals("ninety metres away is the same place", 1, e.tx { spots() }.size)
        a.spot = { place(13.02) }; a.offers("host"); assertEquals(2, e.tx { spots() }.size)
        a.places(false); assertTrue(e.tx { spots().isEmpty() && traces("host", listOf(TraceKind.WROTE)).isEmpty() })
    }

    /** The offer: not on the first day, once a day whatever is offered, again after three weeks with another example, and then never. */
    @Test fun placesAreOfferedTwiceAndNeverAgain() = bench { a ->
        person("host", "Host"); person("contact", "Contact"); daily("host", "reached office da"); daily("host", "vandhuten", 1..8, hour = 19); clock(14)
        assertEquals("the first day is left alone", null, a.offers("host").place)
        moved += 3_600_000; assertEquals("nothing to show for it here", null, a.offers("contact").place)
        a.keeper.asked("something else"); assertEquals("another offer today", null, a.offers("host").place)
        moved += 86_400_000; val o = a.offers("host").place!!; assertTrue(o.arriving); assertTrue(o.example in listOf("reached office da", "vandhuten"))
        a.placeAsked("host", o.example); assertTrue("no words are kept", e.tx { kvStarting("places") }.none { o.example in it.v.decodeToString() }); assertEquals(null, a.offers("host").place); moved += 20 * 86_400_000L; assertEquals("after twenty days", null, a.offers("host").place)
        moved += 86_400_000L + 3_600_000; val again = a.offers("host").place!!; assertTrue("a new example", again.example != o.example)
        a.placeAsked("host", again.example); moved += 30 * 86_400_000L; assertEquals("never again", null, a.offers("host").place)
    }

    @Test fun afterAnAnswerPlacesAreNotOffered() = bench { a ->
        person("host", "Host"); daily("host", "reached office da"); clock(14); a.offers("host"); moved += 86_400_000L + 3_600_000
        assertTrue(a.offers("host").place != null); a.places(false); assertEquals(null, a.offers("host").place); moved += 22 * 86_400_000L; assertEquals(null, a.offers("host").place); assertFalse(a.keeper.mayAsk(Assistant.PLACE_OFFER))
    }

    /** Without a sentence about coming and going it is offered from the second week on, with what there is. */
    @Test fun atTheLatestInTheSecondWeek() = bench { a ->
        person("host", "Host"); daily("host", "lunch ku poren da"); clock(15); a.offers("host"); moved += 2 * 86_400_000L; assertEquals(null, a.offers("host").place)
        moved += 7 * 86_400_000L; assertEquals("lunch ku poren da", a.offers("host").place!!.example); assertFalse(a.offers("host").place!!.arriving)
    }

    /** Where the words come from is said with the first habit, and once more when a place helped. */
    @Test fun theLearningIntroducesItselfOnce() = bench { a ->
        person("host", "Host"); daily("host", "lunch ku poren da"); clock(13)
        assertEquals(Assistant.Hint.TIME, a.offers("host").hint); assertEquals(null, a.offers("host").hint)
    }

    /** Three hours late, but just arrived where it is always written: the place made it, and that is said once. */
    @Test fun thatAPlaceHelpedIsSaidOnce() = bench { a ->
        person("host", "Host"); daily("host", "reached office da"); a.places(true); clock(16)
        a.spot = { null }; assertEquals("too late for the time alone", emptyList<String>(), a.offers("host").texts)
        val lines = e.tx { spoken("host", 100) }; assertEquals(8, lines.size)
        e.tx {
            put(Spot(id = 1, lat = 13.0, lon = 80.0, since = e.now() - 9 * 3_600_000L, seen = e.now() - 3_600_000L)); put(Spot(id = 2, lat = 13.1, lon = 80.0, since = e.now() - 30 * 3_600_000L, seen = e.now() - 24 * 3_600_000L))
            lines.forEach { add(Trace(kind = TraceKind.WROTE, at = it.at, chat = "host", message = it.guid, place = 2, fresh = true)) }
        }
        a.spot = { place(13.1) }; val o = a.offers("host"); assertEquals(listOf("reached office da"), o.texts); assertEquals(Assistant.Hint.PLACE, o.hint)
        val again = a.offers("host"); assertEquals(listOf("reached office da"), again.texts); assertEquals("once", null, again.hint)
    }

    /** In a call nothing is asked; after it, it is. */
    @Test fun placesAreNotOfferedDuringACall() = bench { a ->
        person("host", "Host"); daily("host", "reached office da"); clock(14); a.offers("host"); moved += 86_400_000L + 3_600_000
        graphs.calls.now.value = Call("c1", "host", false, true, "local", "Host", null, e.now(), false); until("the call is known") { graphs.calls.busy.value }
        assertEquals(null, a.offers("host").place); graphs.calls.now.value = null; until("the call is over") { !graphs.calls.busy.value }; assertTrue(a.offers("host").place != null)
    }

    /** With the rough position a place is a part of the town. */
    @Test fun theRoughPositionTellsPartsOfATownApart() = bench { a ->
        person("host", "Host"); a.places(true); fun rough(lat: Double) = place(lat).apply { accuracy = 2_000f }
        a.spot = { rough(13.0) }; a.offers("host"); a.spot = { rough(13.009) }; a.offers("host"); assertEquals("a kilometre away", 1, e.tx { spots() }.size)
        a.spot = { rough(13.08) }; a.offers("host"); assertEquals("nine kilometres away", 2, e.tx { spots() }.size); assertTrue(e.tx { spots() }.all { it.wide })
    }

    /** What was offered, taken and changed is noted as marks: the table never holds a word. */
    @Test fun theNotesHoldNoWords() = bench { a ->
        person("host", "Host"); person("contact", "Contact"); daily("host", "lunch ku poren da"); daily("contact", "lunch ku poren da"); clock(13); a.places(true); a.spot = { place(13.0) }
        for (c in listOf("host", "contact")) { assertEquals(1, a.offers(c).texts.size); a.took(c, "lunch ku poren da"); e.tx { add(Message(guid = "own-$c", chat = c, sender = "", mine = true, at = e.now(), body = "lunch poren")) }; a.offers(c) }
        val all = e.tx { traces("host", (0..6).toList()) }; assertTrue(all.any { it.kind == TraceKind.CHANGED } && all.any { it.kind == TraceKind.SHOWN } && all.any { it.kind == TraceKind.WROTE }); assertTrue(all.none { "lunch" in it.toString() })
    }

    @Test fun notThisOneAndForgetEverything() = bench { a ->
        person("host", "Host"); person("contact", "Contact"); daily("host", "lunch ku poren da"); daily("contact", "Lunch poren"); clock(13)
        assertEquals(listOf("lunch ku poren da"), a.learned().single { it.chat.id == "host" }.all.map { it.text })
        a.refuse("host", "lunch ku poren da"); assertEquals(emptyList<String>(), a.offers("host").texts); assertEquals("only in that chat", 1, a.offers("contact").texts.size)
        assertTrue(a.learned().none { it.chat.id == "host" })
        a.forgetAll(); assertEquals(emptyList<String>(), a.offers("contact").texts); assertTrue(a.learned().isEmpty()); assertEquals("the messages stay", 8, e.tx { spoken("contact", 100) }.size)
    }

    /** Asked where one is, spoken with each other, and the question still stood there with its answers. */
    @Test fun whatWasAskedBeforeACallIsAnswered() = bench { a ->
        person("host", "Host"); often("host", 8, "enga iruka?", "Me: office la iruken"); clock(13)
        e.tx { add(Message(guid = "asked", chat = "host", sender = "host", mine = false, at = e.now() - 10 * 60_000L, body = "enga iruka?")) }
        assertTrue(a.offers("host").texts.isNotEmpty())
        e.tx { put(app.relay.core.CallRow("short", "host", "host", false, false, e.now() - 9 * 60_000L, 0, e.now() - 8 * 60_000L)) }; assertTrue("not answered", a.offers("host").texts.isNotEmpty())
        e.tx { put(app.relay.core.CallRow("talk", "host", "host", false, false, e.now() - 8 * 60_000L, e.now() - 7 * 60_000L, e.now() - 60_000L, app.relay.core.CallEnd.DONE)) }
        assertEquals(emptyList<String>(), a.offers("host").texts)
    }

    /** What is offered each day and written each day is not worn out by being offered. */
    @Test fun aHabitIsNotWornOutByBeingOffered() = bench { a ->
        person("host", "Host"); daily("host", "lunch ku poren da"); clock(13)
        repeat(15) { d -> assertEquals("day $d", listOf("lunch ku poren da"), a.offers("host").texts); e.tx { add(Message(guid = "day-$d", chat = "host", sender = "", mine = true, at = e.now() + 60_000, body = "lunch ku poren da")) }; moved += 86_400_000L }
    }

    /** At most five thousand notes: the oldest go, what was refused stays. */
    @Test fun theNotesAreBounded() = bench { a ->
        person("host", "Host"); e.tx { add(Trace(kind = TraceKind.REFUSED, at = 1, chat = "host", what = "x")); repeat(5_200) { add(Trace(kind = TraceKind.SHOWN, at = it.toLong(), chat = "host", what = "y")) }; trimTraces(5_000) }
        val all = e.tx { countTraces() }; assertEquals(5_001, all); assertEquals(1, e.tx { traces("host", listOf(TraceKind.REFUSED)) }.size)
    }

    /** Neither a backup nor a linked phone gets a place, or anything else that was noted. */
    @Test fun nothingNotedIsInACopy() {
        val s = File("../core/src/main/java/app/relay/core/Archive.kt").readText()
        val lists = Regex("(TABLES|STATE|HISTORY) = \\w+\\(([^)]*)\\)").findAll(s).toList(); assertEquals(3, lists.size)
        assertTrue(lists.none { "Trace" in it.groupValues[2] || "Spot" in it.groupValues[2] }); assertFalse("the yes to places neither", Regex("KV = listOf\\([^)]*places").containsMatchIn(s))
    }

    @Test fun aLongChatIsOpenedAsFast() = bench { a ->
        person("host", "Host"); daily("host", "lunch ku poren da")
        e.tx { repeat(20_000) { add(Message(guid = "l-$it", chat = "host", sender = if (it % 2 == 0) "" else "host", mine = it % 2 == 0, at = at(9, 1) - it * 60_000L, body = "word${it % 700} andha ${it % 90} veedu")) } }
        clock(13); a.offers("host"); val t = (0 until 5).map { val x = System.nanoTime(); a.offers("host"); (System.nanoTime() - x) / 1_000_000 }.sorted()[2]
        File("build/measurements").mkdirs(); File("build/measurements/habits-time.txt").writeText("a chat of 20,000 messages opened: $t ms on this computer\n"); assertTrue("$t ms", t < 60)
    }
}
