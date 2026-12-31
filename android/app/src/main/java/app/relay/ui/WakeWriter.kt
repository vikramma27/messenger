package app.relay.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.Wakes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** What is said when no model on this phone may write in a language. [about]: what the person typed, or nothing. */
internal object WakeLines {
    private val EN = listOf("Good morning. A new day is waiting for you. Time to get up.", "Rise slowly, open the curtains, and let the light in.", "You wanted to be up now. You can do this.", "The bed will still be there tonight. Come, get up.")
    private val TA = listOf("காலை வணக்கம். எழுந்திரு, புது நாள் காத்திருக்கு.", "மெதுவா எழுந்து, ஜன்னலைத் திற. வெளிச்சம் வரட்டும்.", "நீ எழணும்னு சொன்ன நேரம் இது. எழுந்திரு.")
    private val TL = listOf("Kaalai vanakkam. Ezhundhiru, pudhu naal kaathirukku.", "Medhuva ezhundhu, jannal thira. Velicham varattum.", "Nee ezhanum nu sonna neram idhu. Ezhundhiru.")
    fun of(language: String, turn: Int, about: String): String {
        val all = when (language) { "ta" -> TA; "tl" -> TL; else -> EN }
        val line = all[Math.floorMod(turn, all.size)]; val own = about.trim()
        return (if (own.isEmpty() || all.any { it in own }) line else "$line $own").take(Wakes.TEXT)
    }
}

/** Words for the morning, written on this phone by its assistant, or taken from the app's own when there is no model. They only fill the field: nothing is sent before the person sends it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WakeWriter(text: String, minute: Int, name: String?, onText: (String) -> Unit) {
    val a = LocalActs.current; val c = LocalContext.current; val scope = rememberCoroutineScope()
    val s by a.engine.settings.collectAsStateWithLifecycle()
    var open by rememberSaveable { mutableStateOf(false) }; var turn by rememberSaveable { mutableIntStateOf(0) }
    var given by rememberSaveable { mutableStateOf("") }; var made by rememberSaveable { mutableStateOf("") } // what the person typed, and what was made of it
    var work by remember { mutableStateOf<Job?>(null) }; var note by remember { mutableStateOf("") }
    fun write(language: String) {
        work?.cancel()
        if (text != made) given = text // changed by hand since: that is what it is about now
        val about = given; val n = turn++
        work = scope.launch {
            note = "Writing…"
            val out = try {
                if (!s.ai) null else a.graph.assistant.wakeWords("Time: ${minuteWords(c, minute)}\n" + (if (name != null) "Who is woken: $name\n" else "") + "What it is about: ${about.ifBlank { "nothing special" }}", language)?.let { f -> var x = ""; f.collect { x = it }; x }
            } catch (x: CancellationException) { throw x } catch (_: Exception) { null }
            val line = out?.trim()?.trim('"', '“', '”')?.takeIf { it.isNotEmpty() && it.length <= Wakes.TEXT }
            made = line ?: WakeLines.of(language, n, about); onText(made)
            note = if (line != null) "Written on this phone. Read it before you send it." else "One of the app's own sentences. Touch again for another one."
        }
    }
    Column(Modifier.fillMaxWidth().animateContentSize(), Arrangement.spacedBy(8.dp)) {
        if (!open) Button("Write it for me", Modifier.fillMaxWidth(), Btn.TONAL, icon = R.drawable.ic_assist) { open = true }
        else {
            Say("Write it in", Type.label, color = Ui.c.text2)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf("en" to "English", "ta" to "தமிழ்", "tl" to "Tanglish").forEach { (k, t) -> Chip(t, false) { write(k) } } }
        }
        if (note.isNotEmpty()) Say(note, Type.caption, Modifier.padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }, Ui.c.text3)
    }
}
