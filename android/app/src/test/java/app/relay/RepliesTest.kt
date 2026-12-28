package app.relay

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import app.relay.ai.Assistant
import app.relay.ai.Brain
import app.relay.ai.MODELS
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
    private fun bench(brain: Brain? = null, work: suspend Phone.(Assistant) -> Unit) {
        val app = ApplicationProvider.getApplicationContext<Application>()
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        val phone = Phone("Local User phone")
        try {
            val g = BenchGraph(app, phone).also { it.state.value = Graph.State.Open(phone.e) }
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
        e.save { it.copy(aiReplies = true, ai = false) }; assertEquals(emptyList<String>(), comes(a, "host", "saptiya da?"))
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
}
