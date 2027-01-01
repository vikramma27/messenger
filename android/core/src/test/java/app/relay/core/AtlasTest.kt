package app.relay.core

import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The years, the cards and what is sent of the History Atlas. The cards are those of the app. */
@RunWith(RobolectricTestRunner::class)
class AtlasTest {
    private val phones = ArrayList<Phone>(); private var relay: Relay? = null
    @After fun down() { phones.forEach { it.close() }; relay?.close() }
    private suspend fun pair(): Pair<Phone, Phone> { val r = Relay().also { relay = it }; val a = r.join("Host", "host").also { phones += it }; val b = r.join("Guest", "guest").also { phones += it }; befriend(a, b); return a to b }

    private val atlas by lazy { val f = listOf("../app", "app", "android/app").map { File("$it/src/main/assets/atlas") }.first { it.isDirectory }; Atlas.read(File(f, "cards.txt").readText(), File(f, "realms.txt").readText(), File(f, "routes.txt").readText()) }

    @Test fun theWheelGoesThroughAllYearsAndKnowsNoYearNought() {
        var before = -1f
        for (y in -3000..2100) { if (y == 0) continue; val p = AtlasTime.place(y.toFloat()); assertTrue("$y comes after", p > before); before = p; assertEquals(y, AtlasTime.whole(AtlasTime.year(p))) }
        assertEquals(-3000, AtlasTime.whole(AtlasTime.year(-50f))); assertEquals(2100, AtlasTime.whole(AtlasTime.year(1e6f))); assertEquals(1, AtlasTime.whole(0f))
        assertEquals("1 BC", AtlasTime.words(-1)); assertEquals("AD 476", AtlasTime.words(476)); assertEquals("1010", AtlasTime.words(1010))
        assertEquals("from 1 BC to AD 1", 1, AtlasTime.apart(-1, 1)); assertEquals(10, AtlasTime.apart(1000, 1010)); assertEquals(50, AtlasTime.apart(-300, -250))
        assertEquals(2031, AtlasTime.last(LocalDate.of(2031, 5, 1))); assertEquals("a clock that is wrong", 2026, AtlasTime.last(LocalDate.of(1970, 1, 1)))
    }
    @Test fun theMapIsTheSameThereAndBack() { for (l in listOf(-85f, -58f, -10f, 0f, 11f, 60f, 83f)) assertEquals(l, AtlasMap.lat(AtlasMap.y(l)), 0.05f); assertTrue(AtlasMap.y(60f) < AtlasMap.y(10f)) }
    @Test fun everyCardHasTwoWorksThatCanBeOpened() {
        assertTrue("${atlas.cards.size}", atlas.cards.size >= 400); assertEquals(atlas.cards.size, atlas.byId.size)
        atlas.cards.forEach { c -> assertEquals(c.id, 2, c.sources.map { it.name }.distinct().size); c.sources.forEach { s -> assertTrue("${c.id} ${s.url}", s.url.startsWith("http") && "null" !in s.url && ' ' !in s.url && s.name.length in 4..60) }; assertTrue(c.region in Atlas.REGIONS && c.kind in Atlas.KINDS && c.words.isNotBlank()) }
        (atlas.realms + atlas.routes).forEach { assertNotNull(it.name, atlas.byId[it.card]) }; assertTrue("no realm of today", atlas.realms.all { it.to <= 1949 }); assertEquals(Atlas.REGIONS.keys, atlas.cards.map { it.region }.toSet())
    }
    @Test fun aWorkIsFoundFromItsShortForm() {
        assertEquals("https://en.wikipedia.org/wiki/M%C4%81ori_people", Atlas.source("wp:Māori_people").url); assertEquals("https://openstax.org/books/world-history-volume-2/pages/9-1-x", Atlas.source("ow2:9-1-x").url)
        Atlas.source("tn:7b.12").let { assertEquals("Tamil Nadu schoolbook, class 7", it.name); assertTrue(it.url.endsWith("term-2-2024.pdf#page=12")) }; assertEquals("https://ncert.nic.in/textbook/pdf/lehs201.pdf#page=3", Atlas.source("nc:lehs201.3").url); Atlas.source("A place~https://example.org/a:b").let { assertEquals("A place", it.name); assertEquals("https://example.org/a:b", it.url) }
    }
    @Test fun meanwhileIsElsewhereAndAtTheSameTime() {
        atlas.cards.forEach { c -> val near = atlas.meanwhile(c); assertTrue(c.id, near.size <= 4 && near.none { it.region == c.region } && near.map { it.region }.distinct().size == near.size && near.all { kotlin.math.abs(it.at - c.at) <= 30f }) }
        assertTrue("most have something to tell", atlas.cards.count { atlas.meanwhile(it).isNotEmpty() } > atlas.cards.size * 8 / 10)
    }
    @Test fun aJourneyIsReadAndWhatIsNotHereIsLeftOut() {
        val (x, y, z) = atlas.cards.take(3).map { it.id }; val two = atlas.cards.filter { it.kind == 'P' }.take(3).map { it.id }; fun f(n: String) = listOf("../app", "app", "android/app").map { File("$it/src/main/assets/atlas/$n.txt") }.first { it.exists() }.readText()
        val a = Atlas.read(f("cards"), f("realms"), f("routes"), "# words\n@one|First|About it|9\n$x|a\nnot-here|b\n$y|c\n$z|d\n@two|Too short|x|1\n$x|a", "${two[0]}|100|160\n${two[1]}|150|200\n${two[2]}|158|190")
        assertEquals(listOf("one"), a.journeys.map { it.id }); assertEquals(listOf("a", "c", "d"), a.journeys[0].stops.map { it.told }); assertEquals(7, a.journeys[0].dye)
        assertEquals("two years are too few", listOf(two[1]), a.aliveWith(two[0]).map { it.id }); assertEquals(listOf(two[2], two[0]), a.aliveWith(two[1]).map { it.id }); assertTrue(a.aliveWith("nobody").isEmpty())
    }
    private val finds by lazy { AtlasFinds.read(listOf("../app", "app", "android/app").map { File("$it/src/main/assets/atlas/finds.bin") }.first { it.exists() }.readBytes()) }
    @Test fun theFindsAreWholeAndInTheirOrder() {
        assertTrue("${finds.size}", finds.size > 15_000)
        for (i in 0 until finds.size) { val t = finds.title(i); assertTrue("$i $t", t.length in 3..60 && '\n' !in t && '\t' !in t && finds.about(i).length <= 111 && finds.year(i) in -3000..1949 && finds.year(i) != 0 && finds.kind(i) in Atlas.KINDS && finds.lat[i] in -58f..83.5f && finds.lon[i] in -180f..180f && finds.date(i).isNotEmpty()); if (i > 0) assertTrue(finds.year(i) >= finds.year(i - 1)) }
        assertEquals(finds.size, (0 until finds.size).map { finds.id(it) }.distinct().size); val at = finds.at[9_000]; val k = finds.from(at); assertTrue(finds.at[k] == at && finds.at[k - 1] < at)
    }
    @Test fun aCenturyIsSaidAsPeopleSayIt() { assertEquals("14th century", AtlasFinds.century(1400)); assertEquals("1st century", AtlasFinds.century(1)); assertEquals("6th century BC", AtlasFinds.century(-501)); assertEquals("11th century", AtlasFinds.century(1001)); assertEquals("3rd century BC", AtlasFinds.century(-300)) }
    @Test fun aroundATownLiesWhatIsNear() { val near = finds.near(9.9f, 78.1f, 60f); assertTrue("${near.size}", near.size > 5); assertTrue(near.all { kotlin.math.abs(finds.lat[it] - 9.9f) < 0.55f }); assertTrue(finds.search("madurai").isNotEmpty()); assertTrue("a year is for the cards", finds.search("1010").isEmpty()) }
    @Test fun aBrokenFileIsRefused() { for (b in listOf(ByteArray(0), ByteArray(40), "FND1".toByteArray() + byteArrayOf(0, 0, 9, 0) + ByteArray(30))) assertTrue(runCatching { AtlasFinds.read(b) }.isFailure) }
    @Test fun theTravelsAreWrittenAndRead() {
        val t = AtlasTrail(setOf("a", "b"), setOf(3, 5), mapOf("way" to 4), "Madurai|9.9|78.1"); val u = AtlasTrail.of(t.text()); assertEquals(t, u); assertEquals("Madurai", u.town?.name); assertEquals(AtlasTrail(), AtlasTrail.of(null)); assertEquals(AtlasTrail(), AtlasTrail.of(AtlasTrail().text())); assertEquals(null, AtlasTrail.of("x\ny\nz\nnowhere").town)
    }
    @Test fun fiveQuestionsAreFairAndTheSameForTheSameNumber() {
        for (n in 1L..200L) { val g = AtlasFive.of(atlas, n); assertEquals("$n", 5, g.all.size); val ids = g.all.flatMap { q -> (q.choices + q.card).map { it.id }.distinct() }; assertEquals("nothing twice", ids.size, ids.distinct().size)
            for (q in g.all) when (q.kind) { AtlasFive.Kind.FIRST -> { assertTrue(q.choices[q.right].year < q.choices[1 - q.right].year) }; AtlasFive.Kind.TOGETHER -> { val near = q.choices.map { kotlin.math.abs(it.at - q.card.at) }; assertTrue(near[q.right] < 14f && near.filterIndexed { i, _ -> i != q.right }.all { it > 50f }) }; else -> assertTrue(q.choices.isEmpty()) } }
        assertEquals(AtlasFive.of(atlas, 7).all.map { it.card.id }, AtlasFive.of(atlas, 7).all.map { it.card.id })
    }
    @Test fun pointsAreFair() {
        val c = atlas.cards.first { it.sure == 0 }; assertEquals(100, AtlasFive.forYear(c, c.year)); assertEquals(100, AtlasFive.forPlace(c, c.lat, c.lon)); assertEquals(0, AtlasFive.forPlace(c, -c.lat, if (c.lon > 0) c.lon - 180 else c.lon + 180)); assertTrue(AtlasFive.forYear(c, 1940) in 0..100); assertEquals(1_110f, AtlasFive.km(10f, 78f, 20f, 78f), 5f)
    }
    @Test fun everyCardHasItsDay() {
        val n = atlas.cards.size; val day = LocalDate.ofEpochDay(20_818L / n * n); assertEquals("each once before one comes again", n, (0L until n).map { atlas.ofDay(day.plusDays(it))!!.id }.toSet().size)
        assertEquals("the same on every phone", atlas.ofDay(day)!!.id, atlas.ofDay(day)!!.id); assertNull(Atlas(emptyList(), emptyList(), emptyList()).ofDay(day)); assertNotNull("before 1970", atlas.ofDay(LocalDate.of(1960, 1, 1)))
    }
    @Test fun oneGoesFromMomentToMoment() {
        var c = atlas.beside(-3000, null, true) ?: atlas.cards.first(); var n = 1; val first = atlas.cards.indexOf(c)
        while (true) { c = atlas.beside(c.year, c, true) ?: break; n++ }; assertEquals("none is left out, though many share a year", atlas.cards.size - first, n); assertNull(atlas.beside(atlas.cards.last().year, atlas.cards.last(), true)); assertNull(atlas.beside(atlas.cards.first().year, atlas.cards.first(), false))
        assertTrue(atlas.beside(1000, null, true, setOf("ta"))!!.let { it.region == "ta" && it.year > 1000 })
    }
    @Test fun wordsPlacesAndYearsAreFound() {
        assertTrue(atlas.search("thanjavur").isNotEmpty()); assertTrue("without the marks", atlas.search("potosi").any { it.id == "potosi" }); assertTrue(atlas.search("Tamil Nadu").all { it.region == "ta" || "tamil nadu" in it.words })
        assertEquals(79, atlas.search("79 AD").first().year); assertEquals(-509, Atlas.yearIn("509 BC")); assertEquals(1010, Atlas.yearIn(" 1010 ")); assertNull(Atlas.yearIn("9999")); assertNull(Atlas.yearIn("0")); assertNull(Atlas.yearIn("1010 kings"))
        for (q in listOf("", "   ", "…", "zzzzqq", "🙂")) assertTrue(q, atlas.search(q).isEmpty()); assertTrue(atlas.search("the ".repeat(500)).size <= 60)
    }
    @Test fun onlyFairQuestionsAreAsked() {
        repeat(300) { val c = atlas.toGuess(emptyList())!!; assertTrue(c.sure < 2 && c.title.none(Char::isDigit)) }
        val all = atlas.cards.filter { it.asks }.map { it.id }; val last = all.last(); repeat(20) { assertEquals(last, atlas.toGuess(all - last)!!.id) }; assertNotNull("all had: from the beginning", atlas.toGuess(all)); assertNull(Atlas(emptyList(), emptyList(), emptyList()).toGuess(emptyList()))
    }
    @Test fun whatIsSentComesBackTheSame() {
        for (s in listOf(AtlasSeed.Moment(-3000, -33.9f, 151.2f, "sydney"), AtlasSeed.Moment(1010, 10.8f, 79.1f, null), AtlasSeed.Question("indus", AtlasSeed.key(), -2500), AtlasSeed.Answer("indus", AtlasSeed.key(), -2500, 2026))) assertEquals(s, AtlasSeed.of(s.text()))
        atlas.cards.forEach { c -> val m = AtlasSeed.Moment(c.year, c.lat, c.lon, c.id); assertEquals(m, AtlasSeed.of(m.text())); assertTrue(m.text().length <= WorldCard.SEED && c.title.length <= WorldCard.TITLE) }
    }
    @Test fun nonsenseFromAnotherPhoneIsNothing() {
        for (s in listOf("", "m1", "m1;0;0;0;-", "m1;99999;0;0;-", "m1;-3001;0;0;-", "m1;1010;901;0;-", "m1;1010;0;1801;-", "m1;1010;0;0;../x", "m1;1010;0;0;", "m1;1010;0;0;-;-", "m1;1e3;0;0;-", "m2;1010;0;0;-", "q1;indus;key;5", "q1;indus;abcdefgh;0", "q1;in dus;abcdefgh;5", "a1;indus;abcdefgh;5", "a1;indus;abcdefgh;5;999999999999", ";;;;", "m1;1010;0;0;" + "a".repeat(200), "x".repeat(6000))) assertNull(s.take(40), AtlasSeed.of(s))
    }
    @Test fun theFirstGuessCountsAndGoesWithItsQuestion() = runBlocking {
        val (a, b) = pair(); val key = AtlasSeed.key(); val g = a.e.chats.send(b.id, "In which year?", world = WorldCard(WorldCard.ATLAS, "In which year?", AtlasSeed.Question("indus", key, -2500).text())); until("it came") { b.e.dao.message(g) != null }
        assertNull(AtlasGuesses.flow(b.e, a.id, key).first()); assertEquals(100, AtlasGuesses.keep(b.e, a.id, key, 100)); assertEquals("a second one changes nothing", 100, AtlasGuesses.keep(b.e, a.id, key, 200)); b.down(); b.up(); assertEquals("after a restart", 100, AtlasGuesses.flow(b.e, a.id, key).first())
        b.e.chats.delete(listOf(b.e.dao.message(g)!!), false); until("it goes with the message, once that cannot be taken back any more") { AtlasGuesses.flow(b.e, a.id, key).first() == null }; assertFalse(b.text(a.id).any { it.guid == g })
    }
}
