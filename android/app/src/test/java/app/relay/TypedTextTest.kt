package app.relay

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.relay.core.Theme
import app.relay.ui.AppTheme
import app.relay.ui.Field
import app.relay.ui.HeldText
import app.relay.ui.Ui
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The field for names, searches and notes, between a keyboard of any speed and the page that holds the text. */
@RunWith(RobolectricTestRunner::class)
class TypedTextTest {
    @get:Rule val rule = createComposeRule()
    private var text by mutableStateOf("")
    private var did by mutableStateOf("")

    private fun field(first: String = "", keyboard: KeyboardOptions = KeyboardOptions.Default, actions: KeyboardActions = KeyboardActions.Default, secret: Boolean? = null, makes: (String) -> String = { it }) {
        text = first
        rule.setContent { AppTheme(Theme.LIGHT, 1f, true) { Column(Modifier.fillMaxSize().background(Ui.c.bg).padding(16.dp)) { Field(text, { text = makes(it) }, "Name", keyboard = keyboard, actions = actions, secret = secret) } } }
        rule.waitForIdle()
    }
    private fun node() = rule.onNode(hasSetTextAction() and hasContentDescription("Name"))
    private fun shown() = node().fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text
    /** Every letter by itself, and not one picture in between. */
    private fun hammer(words: String) { rule.mainClock.autoAdvance = false; words.forEach { node().performTextInput(it.toString()) }; rule.mainClock.autoAdvance = true; rule.waitForIdle() }

    /** A connected keyboard and a scanner send their keys faster than the screen is drawn. In the older field nine words of 42 were not whole. */
    @Test fun noKeyIsLostHoweverFastTheyCome() { field(); hammer("River Stone by the lake"); assertEquals("River Stone by the lake", text); assertEquals("River Stone by the lake", shown()) }

    /** What the page makes of it stands in the field: small letters, no more than there is room for, nothing that does not belong there. */
    @Test fun whatThePageMakesOfItStandsThere() {
        field { t -> t.lowercase().filter { it in 'a'..'z' || it == '_' }.take(8) }
        hammer("Riv!er_Stone"); assertEquals("river_st", text); assertEquals("river_st", shown())
        node().performTextInput("?"); rule.waitForIdle(); assertEquals("refused: the page left its text as it was", "river_st", shown())
    }

    /** In the middle of a word the cursor stays where one writes, also when the page changes a letter. */
    @Test fun theCursorStaysWhereOneWrites() {
        field("rivstone") { it.lowercase() }
        node().performTextInputSelection(TextRange(3)); hammer("ER"); node().performTextInput("_"); rule.waitForIdle()
        assertEquals("river_stone", text); assertEquals("river_stone", shown())
    }

    /** "Add" and "Clear" empty the field while one is writing, and it goes on from there. */
    @Test fun thePageEmptiesIt() {
        field(keyboard = KeyboardOptions(imeAction = ImeAction.Done), actions = KeyboardActions { did += "$text;"; text = "" })
        for (w in listOf("Bread", "Milk")) { hammer(w); node().performImeAction(); rule.waitForIdle(); assertEquals("", shown()) }
        assertEquals("Bread;Milk;", did)
        rule.runOnUiThread { text = "Eggs" }; rule.waitForIdle(); node().performTextInput("!"); rule.waitForIdle(); assertEquals("written on at its end", "Eggs!", text)
    }

    @Test fun aPasswordIsNotShown() { field(secret = true); hammer("a7 long word"); assertEquals("a7 long word", text); assertEquals("•".repeat(12), shown()) }
    @Test fun aPasswordThatIsAskedForIsShown() { field(secret = false); hammer("a7 long word"); assertEquals("a7 long word", shown()) }

    /** A change that the page has not heard of is not overwritten with what it held before. */
    @Test fun whatThePageHasNotHeardOfStays() {
        val held = HeldText("one"); var heard = ""; held.tell = { heard = it }
        held.state.edit { append(" two") }; held.take("one"); assertEquals("one two", held.state.text.toString())
        held.hear("one two"); assertEquals("one two", heard); held.take("one"); assertEquals("one", held.state.text.toString())
    }
}
