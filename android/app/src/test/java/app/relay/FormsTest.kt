package app.relay

import app.relay.ui.Dress
import app.relay.ui.bare
import app.relay.ui.dress
import app.relay.ui.lined
import app.relay.ui.links
import app.relay.ui.wears
import app.relay.ui.worn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.random.Random

/** Putting a look on chosen words and taking it off, as text: what is chosen stands between [ and ]. */
@RunWith(RobolectricTestRunner::class)
class FormsTest {
    private fun put(marked: String, d: Dress): String? {
        val a = marked.indexOf('['); val b = marked.indexOf(']') - 1; val t = marked.replace("[", "").replace("]", "")
        return dress(t, a, b, d)?.let { it.text.substring(0, it.from) + "[" + it.text.substring(it.from, it.to) + "]" + it.text.substring(it.to) }
    }
    private fun shows(t: String) = worn(t, links(t).map { it.range }.toList()).map { it.dress to t.substring(it.at.first + 1, it.at.last) }.toSet()

    @Test fun onAndOffAgain() {
        assertEquals("Bring the *[lamp oil]* please", put("Bring the [lamp oil] please", Dress.BOLD))
        assertEquals("Bring the [lamp oil] please", put("Bring the *[lamp oil]* please", Dress.BOLD))
        assertEquals("the signs chosen with it", "Bring the [lamp oil] please", put("Bring the [*lamp oil*] please", Dress.BOLD))
        assertEquals("half a word is the whole word, and blanks at the edge stay outside", "Bring the *[lamp oil]* please", put("Bring the l[amp oil ]please", Dress.BOLD))
        assertEquals("~[Bring]~, then the lamp", put("[Bring], then the lamp", Dress.STRUCK))
        assertEquals("`[code 12]`", put("[code 12]", Dress.CODE))
    }

    @Test fun oneOverTheOther() {
        assertEquals("Bring the *_[lamp oil]_* please", put("Bring the *[lamp oil]* please", Dress.ITALIC))
        assertEquals("a wider choice takes the smaller one in", "*[Bring the lamp]* oil", put("[Bring the *lamp*] oil", Dress.BOLD))
        assertEquals("around what is worn already", "*[Bring _the lamp_]* oil", put("[Bring _the lamp_] oil", Dress.BOLD))
        assertEquals("a part of it comes off", "*Bring* [the] *lamp*", put("*Bring [the] lamp*", Dress.BOLD))
        assertEquals("at its end", "*Bring the* [lamp]", put("*Bring the [lamp]*", Dress.BOLD))
        assertEquals("where it cannot be parted, all of it", "salt-[pepper]", put("*salt-[pepper]*", Dress.BOLD))
    }

    @Test fun lineByLineAndNeverInAnAddress() {
        assertEquals("*[one]*\n\n*two]*".replace("]*\n", "*\n"), put("[one\n\ntwo]", Dress.BOLD))
        assertEquals("[one\n\ntwo]", put("*[one*\n\n*two]*", Dress.BOLD))
        assertEquals("*[Look* https://example.org/a_b_c *now]*", put("[Look https://example.org/a_b_c now]", Dress.BOLD))
        assertNull("only an address", put("[https://example.org/a_b_c]", Dress.ITALIC))
        assertNull("only blanks", put("a[   ]b", Dress.BOLD))
        assertNull("the same sign stands in the words", put("[2 * 3 = 6]", Dress.BOLD))
        assertEquals("another one does no harm", "_[2 * 3 = 6]_", put("[2 * 3 = 6]", Dress.ITALIC))
    }

    @Test fun quotesAndLists() {
        assertEquals("> [He comes]\n> [at nine]".replace("]\n> [", "\n> "), put("[He comes\nat nine]", Dress.QUOTE))
        assertEquals("[He comes\nat nine]", put("> [He comes\n> at nine]", Dress.QUOTE))
        assertEquals("one becomes the other", "- [salt\n- oil]", put("> [salt\noil]", Dress.LIST))
        assertEquals("a line of which one letter is chosen; empty lines stay empty", "first\n- [salt\n\n- o]il", put("first\n[salt\n\n  o]il", Dress.LIST))
        assertEquals(listOf(Dress.QUOTE, Dress.LIST), lined("> a\nb\n- c\n-d\n> \n>e").map { it.dress })
        for (n in listOf("- 5", "> 100", "- 5 °C", "> 12 km", "-> there", "a - b > c", "- ", "")) assertTrue("$n is no line of a list", lined(n).isEmpty())
        assertEquals(1, lined("- 5 eggs").size)
    }

    @Test fun lettersWithMarksStayWhole() {
        val t = "நாளை வணக்கம் சொல்"
        val a = t.indexOf("வண") + 3
        assertEquals("நாளை *வணக்கம்* சொல்", dress(t, a, a + 1, Dress.BOLD)!!.text)
        assertEquals(setOf(Dress.BOLD to "வணக்கம்"), shows("நாளை *வணக்கம்* சொல்"))
    }

    @Test fun whatIsWorn() {
        assertEquals(setOf(Dress.BOLD, Dress.ITALIC, Dress.LIST), wears("- *_salt_*", 4, 8))
        assertEquals("only half of it", emptySet<Dress>(), wears("*salt* oil", 1, 9))
        assertEquals(setOf(Dress.STRUCK), wears("~a b~", 0, 5))
    }

    @Test fun whereNothingCanBeWorn() {
        assertEquals("Bring lamp oil now\nhe said\n- salt", bare("Bring *lamp _oil_* now\n> he said\n- `salt`"))
        for (t in listOf("2 * 3 * 4", "a_b_c", "https://example.org/a_b_", "", "~", ":-* :-*")) assertEquals(t, bare(t))
    }

    /** Whatever is chosen: nothing but signs comes and goes, the choice stays inside the text, and what was put on is on. */
    @Test fun noWordIsEverLost() {
        val r = Random(7); val from = "ab c.*_~`>-\nவ்😀 https://example.org/x_y "
        repeat(4_000) {
            val t = buildString { repeat(r.nextInt(1, 40)) { if (r.nextInt(30) == 0) append(" https://example.org/x_y ") else append(from[r.nextInt(from.length)]) } }
            val a = r.nextInt(t.length); val b = r.nextInt(a + 1, t.length + 1); val d = Dress.entries.random(r)
            val x = dress(t, a, b, d) ?: return@repeat
            fun core(s: String) = s.filter { it !in "*_~`>- \n" }
            assertEquals("words of \"$t\" $a..$b $d", core(t), core(x.text))
            assertTrue("\"$t\" $a..$b $d gives ${x.from}..${x.to} in \"${x.text}\"", x.from in 0..x.to && x.to <= x.text.length)
            if (!d.line && d !in wears(t, a, b)) assertTrue("\"$t\" $a..$b $d is on in \"${x.text}\" at ${x.from}..${x.to}", x.from == x.to || d in wears(x.text, x.from, x.to))
        }
    }
}
