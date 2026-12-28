package app.relay.ui

import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActionScope
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.editableText
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction

/**
 * A field whose text the page holds: [value] goes in, [onChange] hears of every key at once. The field below keeps the text itself, so no key is lost,
 * however fast they come. Compose's older field took the next key together with the text of the last picture: keys from a connected keyboard or a scanner
 * that came between two pictures overtook each other. What the page makes of a text (shorter, small letters, empty) goes back into the field.
 * [secret]: a password; true hides it, false shows it, and either way it cannot be copied.
 */
@Composable
internal fun TypedText(
    value: String, onChange: (String) -> Unit, modifier: Modifier, style: TextStyle, cursor: Brush, lines: TextFieldLineLimits,
    keyboard: KeyboardOptions = KeyboardOptions.Default, actions: KeyboardActions = KeyboardActions.Default, secret: Boolean? = null, decorator: TextFieldDecorator? = null,
) {
    val held = remember { HeldText(value) }
    held.turn // the page is asked again after each key, also when it left its own text as it was
    SideEffect { held.tell = onChange; held.take(value) }
    LaunchedEffect(held) { snapshotFlow { held.state.text.toString() }.collect { held.hear(it) } } // what came without a key: taken back with Ctrl and Z
    val key = actions.of(keyboard.imeAction)
    // On the screen a hidden password is a row of dots, but to whatever reads the screen aloud this field would tell the word itself.
    val at = if (secret == true) modifier.semantics { editableText = AnnotatedString("•".repeat(value.length)) } else modifier
    if (secret == null) BasicTextField(held.state, at, inputTransformation = held.keys, textStyle = style, keyboardOptions = keyboard, onKeyboardAction = key, lineLimits = lines, cursorBrush = cursor, decorator = decorator)
    else BasicSecureTextField(held.state, at, inputTransformation = held.keys, textStyle = style, keyboardOptions = keyboard, onKeyboardAction = key, cursorBrush = cursor, decorator = decorator, textObfuscationMode = if (secret) TextObfuscationMode.Hidden else TextObfuscationMode.Visible)
}

/** The text of one field between the keyboard and the page. */
internal class HeldText(first: String) {
    val state = TextFieldState(first)
    var tell: (String) -> Unit = {}
    var turn by mutableIntStateOf(0)
        private set
    /** The last text that both sides know. */
    private var told = first
    val keys = InputTransformation { hear(asCharSequence().toString()) }

    fun hear(now: String) { if (now != told) { told = now; turn++; tell(now) } }

    /** What the page holds now. Only what is different is replaced, so the cursor stays where the person writes. */
    fun take(value: String) {
        val was = state.text.toString()
        if (value == was || was != told) return // the page has not heard of the last change yet: it is asked right after this
        told = value
        val most = minOf(was.length, value.length)
        var a = 0; while (a < most && was[a] == value[a]) a++
        var z = 0; while (z < most - a && was[was.length - 1 - z] == value[value.length - 1 - z]) z++
        state.edit { replace(a, was.length - z, value.substring(a, value.length - z)); if (was.isEmpty()) selection = TextRange(length) }
    }
}

/** What the key at the corner of the keyboard does, put in the words of the older field, which all pages use. */
private fun KeyboardActions.of(key: ImeAction): KeyboardActionHandler? {
    val act = when (key) { ImeAction.Go -> onGo; ImeAction.Next -> onNext; ImeAction.Previous -> onPrevious; ImeAction.Search -> onSearch; ImeAction.Send -> onSend; else -> onDone } ?: return null
    return KeyboardActionHandler { usual -> act(object : KeyboardActionScope { override fun defaultKeyboardAction(imeAction: ImeAction) = usual() }) }
}
