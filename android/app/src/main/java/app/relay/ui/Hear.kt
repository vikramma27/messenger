package app.relay.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.ai.Assistant.Way
import app.relay.ai.BOTH
import app.relay.ai.Spoken
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** What voice can be written down in. */
internal val HEARD = listOf("ta" to "Tamil", "en" to "English", BOTH to "Both")
/** The same for speaking to the assistant, which knows mixed speech as Tanglish. */
internal val SPOKEN = listOf("en" to "English", "ta" to "Tamil", BOTH to "Tanglish")
/** What stops working when the language is removed: one download serves them all. */
internal fun without(name: String) = "One download serves captions in calls, the spoken answer to a wake-up, voice messages as text and speaking to the assistant. All of them stop understanding $name. You can get it again at any time."
internal fun heardIn(code: String) = when (code) { "ta" -> "Tamil"; "en" -> "English"; else -> "Tamil and English" }

/** How far one can trust it. The figures behind it are in docs/TECHNOLOGY_SELECTION.md. */
internal fun trust(code: String) = when (code) {
    "en" -> "Mistakes happen: about one word in ten, more with names, numbers and noise. Listen yourself when it matters."
    "ta" -> "Mistakes happen, and in Tamil about one word in three is wrong, often only its ending. Take it as a help, and listen yourself when it matters."
    else -> "For Tamil and English in one; for only one of them, choose that one. Mistakes happen: about one word in three, and single English words in a Tamil sentence are often missing. Listen yourself when it matters."
}
/** The same in a line under the words. */
internal fun trustShort(code: String) = if (code == "en") "Transcript may contain mistakes" else "Transcript may contain mistakes, in Tamil many more"

/** Fetching one language of the small recogniser: what it is, how large, how far, stop, and remove. [onReady]: the button that is there once it is here. */
@Composable
internal fun ColumnScope.HearPack(code: String, ready: String?, onReady: () -> Unit) {
    val a = LocalActs.current; val c = LocalContext.current; val scribe = a.graph.scribe
    val coming by scribe.coming.collectAsStateWithLifecycle(); val turn by scribe.turn.collectAsStateWithLifecycle()
    val way = remember(code, turn) { a.graph.assistant.way(code) }; val lacks = remember(code, turn) { scribe.lacks(code) }; val it = coming; var ask by remember { mutableStateOf(false) }
    when {
        it != null -> {
            Say((if (it.first == code) "${heardIn(code)} is" else "Another language is") + " on its way, ${(it.second * 100).toInt()} %. You can go on meanwhile.", Type.body, Modifier.padding(horizontal = 20.dp).semantics { liveRegion = LiveRegionMode.Polite })
            Button("Stop the download", Modifier.fillMaxWidth().padding(horizontal = 16.dp), Btn.OUTLINE) { scribe.halt() }
        }
        way != Way.NONE && ready != null -> Button(ready, Modifier.fillMaxWidth().padding(horizontal = 16.dp), icon = R.drawable.ic_text_fields, onClick = onReady)
        way == Way.NONE && !scribe.can -> Say(hearing(false, false), Type.body, Modifier.padding(horizontal = 20.dp))
        way == Way.NONE -> Button("Get ${heardIn(code)}, ${size(c, lacks)}", Modifier.fillMaxWidth().padding(horizontal = 16.dp), icon = R.drawable.ic_download) { ask = true }
    }
    if (ask) Ask("Download ${size(c, lacks)}?", "It is the open recogniser tinyASR, fetched once from GitHub. On mobile data it counts. It stays on this phone, and nothing that is said leaves it.", "Download", danger = false, onNo = { ask = false }) { ask = false; scribe.fetch(code) { x -> a.fault(x) } }
}

/** Which language, and what is needed for it. */
@Composable
internal fun HearSheet(title: String, first: String, ready: String, all: List<Pair<String, String>> = HEARD, onClose: () -> Unit, onReady: (String) -> Unit) = Sheet(onClose) {
    var code by rememberSaveable { mutableStateOf(first) }
    Say(title, Type.title, Modifier.padding(horizontal = 20.dp, vertical = 6.dp).semantics { heading() })
    FlowRow(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) { all.forEach { (x, name) -> Chip(name, x == code) { code = x } } }
    Say("This phone writes it down alone, without the internet. ${trust(code)}", Type.body, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), Ui.c.text2)
    HearPack(code, ready) { onClose(); onReady(code) }
}

/** In the settings: each language, here or not, and how to be rid of it. */
@Composable
internal fun HearPart() {
    val a = LocalActs.current; val c = LocalContext.current; val scribe = a.graph.scribe; val brain = a.graph.assistant; val turn by scribe.turn.collectAsStateWithLifecycle(); val coming by scribe.coming.collectAsStateWithLifecycle()
    var gone by remember { mutableStateOf<String?>(null) }; var gets by remember { mutableStateOf<String?>(null) }
    Say(hearing(brain.ears.can, brain.canHear, scribe.can), Type.bodySmall, Modifier.padding(horizontal = 20.dp, vertical = 4.dp), Ui.c.text2)
    if (!scribe.can) return
    Card { HEARD.forEachIndexed { i, (code, _) ->
        val here = remember(turn, code) { scribe.has(code) }; val lacks = remember(turn, code) { scribe.lacks(code) }; val way = coming?.takeIf { it.first == code }; if (i > 0) Line()
        Item(heardIn(code), if (way != null) "On its way, ${(way.second * 100).toInt()} %" else if (here) (if (code == BOTH) "Here. It also hears which one is spoken." else "Here. Touch to remove it.") else if (code == BOTH) "Needs both languages, and a small part that tells them apart. ${size(c, lacks)} in all." else "${size(c, lacks)}, once, from GitHub", if (here) R.drawable.ic_check_circle else R.drawable.ic_download) { if (way == null && here && code != BOTH) gone = code else if (!here || way != null) gets = code }
    } }
    Say(trust("ta"), Type.bodySmall, Modifier.padding(horizontal = 20.dp, vertical = 4.dp), Ui.c.text2)
    gone?.let { x -> Ask("Remove ${heardIn(x)}?", without(heardIn(x)), "Remove", onNo = { gone = null }) { gone = null; scribe.drop(x) } }
    gets?.let { x -> HearSheet("Which language is spoken?", x, "Done", onClose = { gets = null }) { } }
}

// ---- speaking instead of typing

/** Somebody speaks into a field: the words grow in it. Stop keeps them, and taking them back leaves what stood there before. */
@Stable
internal class Dictation(private val a: Acts) {
    var job by mutableStateOf<Job?>(null); private set
    var asks by mutableStateOf(false)
    var code by mutableStateOf("en"); private set
    private var ends = false; private var before = ""; private var put: (String) -> Unit = {}
    fun begin(language: String, had: String, onText: (String) -> Unit) {
        if (job != null) return
        code = language; before = had.trim(); put = onText; ends = false; val brain = a.graph.assistant; val way = brain.way(language, true)
        if (way == Way.NONE) { asks = true; return }
        job = a.graph.scope.launch {
            try {
                if (way == Way.OWN) {
                    val known = if (language == BOTH) brain.spelling() else emptyMap()
                    if (!a.graph.scribe.listen(language, { ends }) { put("$before ${if (language == BOTH) Spoken.latin(it, known) else it}".trim()) }) a.say("This phone cannot listen now. Perhaps another app uses the microphone.")
                }
                else brain.ears.listen(if (language == "en") "en-IN" else "ta-IN").collect { put("$before $it".trim()) }
            } catch (x: CancellationException) { throw x } catch (x: Exception) { if (x.message == "speech_language" && a.graph.scribe.can) asks = true else a.say(explain(x)) } finally { job = null }
        }
    }
    /** What was said until now is still finished. Android's own recogniser ends at once. */
    fun stop() { if (a.graph.assistant.way(code, true) == Way.OWN && !ends) ends = true else job?.cancel() }
    fun back() { job?.cancel(); put(before) }
    /** Another language: what was heard in the wrong one goes, and it listens anew. */
    fun turn(x: String, keep: () -> Unit) { keep(); val was = job; val had = before; val p = put; a.graph.scope.launch { was?.cancel(); was?.join(); p(had); begin(x, had, p) } }
    fun leave() { job?.cancel() }
}

@Composable
internal fun rememberTalk(): Dictation {
    val a = LocalActs.current; val t = remember { Dictation(a) }
    // Nobody listens on when the page is left or the app goes to the back.
    DisposableEffect(Unit) { onDispose { t.leave() } }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) { t.leave() }
    return t
}

/** The key in the field. */
@Composable
internal fun TalkKey(t: Dictation, language: String, had: () -> String, onText: (String) -> Unit) {
    val a = LocalActs.current; val c = LocalContext.current; val s by a.engine.settings.collectAsStateWithLifecycle(); val code by rememberUpdatedState(s.tongues["me"] ?: if (language == "tl" && a.graph.scribe.can) BOTH else if (language == "en") "en" else "ta"); val text by rememberUpdatedState(onText)
    fun go() = t.begin(code, had()) { text(it) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) go() else a.say("Allow the microphone in Android's settings to speak instead of typing.") }
    val on = t.job != null
    IconBtn(if (on) R.drawable.ic_close else R.drawable.ic_mic, if (on) "Stop listening" else "Speak", tint = if (on) Ui.c.danger else Ui.c.text2) { if (on) t.stop() else if (ContextCompat.checkSelfPermission(c, Manifest.permission.RECORD_AUDIO) == 0) go() else ask.launch(Manifest.permission.RECORD_AUDIO) }
    if (t.asks) HearSheet("Speak instead of typing", code, "Start speaking", SPOKEN, { t.asks = false }) { x -> a.run { engine.save { it.copy(tongues = it.tongues + ("me" to x)) }; t.begin(x, had()) { text(it) } } }
}

/** Over the field while it listens: which language, and the way back. */
@Composable
internal fun TalkBand(t: Dictation, little: Boolean = false) {
    if (t.job == null) return
    val a = LocalActs.current
    Column(Modifier.fillMaxWidth().clip(Shape.m).background(Ui.c.surface2).padding(vertical = 8.dp)) {
        Say(if (little) "Speak now, in ${if (t.code == BOTH) "Tanglish" else heardIn(t.code)}. Read it before you send it." else if (t.code != "en") "Speak now, in ${if (t.code == BOTH) "Tanglish" else "Tamil"}. The words come after each pause. Mistakes happen, so read it before you send it." else "Speak now, in ${heardIn(t.code)}. Mistakes happen, so read it before you send it.", Type.bodySmall, Modifier.padding(horizontal = 14.dp).semantics { liveRegion = LiveRegionMode.Polite })
        val chips: @Composable () -> Unit = {
            SPOKEN.forEach { (x, name) -> Chip(name, x == t.code) { if (x != t.code) t.turn(x) { a.run { engine.save { it.copy(tongues = it.tongues + ("me" to x)) } } } } }
            Chip("Take it back", icon = R.drawable.ic_undo) { t.back() }
        }
        if (little) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp), Arrangement.spacedBy(8.dp)) { chips() }
        else FlowRow(Modifier.padding(horizontal = 10.dp), Arrangement.spacedBy(8.dp)) { chips() }
    }
}
