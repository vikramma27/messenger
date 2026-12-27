package app.relay.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.Recorded
import app.relay.core.Settings
import app.relay.record.recording

/** Said wherever the app speaks about privacy, and on the website. */
const val RECORDABLE = "Whoever is in a call with you can record it on their own phone, as with any phone. The app does not tell the others when somebody does."

/** The one card everybody reads before anything is recorded for the first time. What comes back runs its work after that, at once when the card was read before. */
@Composable
fun rememberTold(): (() -> Unit) -> Unit {
    val a = LocalActs.current
    var wish by remember { mutableStateOf<(() -> Unit)?>(null) }
    wish?.let { go ->
        Ask("Before you record", "Some countries demand that you tell the others before you record a call. This app does not tell them: that is up to you. A recording stays on this phone.", "I have read this", danger = false, no = "Not now", onNo = { wish = null }) {
            wish = null; a.run { engine.save { it.copy(recordTold = true) }; go() }
        }
    }
    return { go -> if (a.engine.settings.value.recordTold) go() else wish = go }
}

private fun word(x: Int) = when (x) { Recorded.EVERY -> "every call"; Recorded.CHOSEN -> "only chosen people"; else -> "off" }
/** One line for the way to the choices. */
fun recordLine(s: Settings): String = if (s.recordVoice == s.recordVideo) (if (s.recordVoice == Recorded.NEVER) "Off" else "Voice and video: ${word(s.recordVoice)}") else "Voice: ${word(s.recordVoice)} · Video: ${word(s.recordVideo)}"

/** A choice with its reel: wound full when every call goes on it, bare when none does, and half wound with a loose end when somebody still chooses. */
@Composable
private fun Wound(title: String, note: String?, on: Boolean, what: Int, onClick: () -> Unit) = Item(title, note, modifier = Modifier.selectable(on, role = Role.RadioButton, onClick = onClick), front = {
    val dye = Ui.dye.solid; val wood = Ui.c.lineStrong; val dark = Ui.c.text3
    Box(Modifier.size(34.dp, 28.dp)) {
        if (what == Recorded.NEVER) Canvas(Modifier.fillMaxSize()) { // two pieces of wood and the bare core between them
            val s = 4.dp.toPx(); val r = CornerRadius(1.8.dp.toPx())
            drawRoundRect(wood, Offset(s * 0.7f, size.height * 0.36f), Size(size.width - 1.4f * s, size.height * 0.28f), r)
            for (x in listOf(0f, size.width - s)) { drawRoundRect(dark, Offset(x, 0f), Size(s, size.height), r) }
        } else BobbinPicture("", dye, if (what == Recorded.EVERY) 1f else 0f, Modifier.fillMaxSize())
        if (what == Recorded.CHOSEN) Canvas(Modifier.fillMaxSize()) { val p = Path().apply { moveTo(size.width * 0.62f, size.height * 0.66f); quadraticTo(size.width * 0.7f, size.height * 1.02f, size.width * 0.98f, size.height * 0.9f); quadraticTo(size.width * 1.16f, size.height * 0.84f, size.width * 1.24f, size.height * 1.06f) }; drawPath(p, dye, style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round)) }
    }
}, end = { Tied(on) })

/** The choices about recording calls, a page of the settings. */
@Composable
fun RecordPart(s: Settings, set: ((Settings) -> Settings) -> Unit) {
    val nav = LocalNav.current
    val a = LocalActs.current
    val told = rememberTold()
    @Composable fun kind(title: String, now: Int, icon: Int, change: (Int) -> Unit) {
        Section(title)
        Card {
            Wound("Off", null, now == Recorded.NEVER, Recorded.NEVER) { change(Recorded.NEVER) }; Line()
            Wound("Every call", "Each call is recorded by itself", now == Recorded.EVERY, Recorded.EVERY) { told { change(Recorded.EVERY) } }; Line()
            Wound("Only chosen people", "You choose them on their own page, under \u201cRecord calls\u201d", now == Recorded.CHOSEN, Recorded.CHOSEN) { told { change(Recorded.CHOSEN) } }
        }
    }
    Card { Item("Your recordings", "Listen, search, share, delete", R.drawable.ic_record, end = { Glyph(R.drawable.ic_chevron_right, tint = Ui.c.text3) }) { nav.go(Page.Recordings()) } }
    kind("Voice calls", s.recordVoice, R.drawable.ic_call) { x -> set { it.copy(recordVoice = x) } }
    kind("Video calls", s.recordVideo, R.drawable.ic_videocam) { x -> set { it.copy(recordVideo = x) } }
    Say("In a call you can start and stop a recording yourself: More, then \u201cRecord this call\u201d. The others are not told.", Type.bodySmall, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
    Section("How long they stay")
    Card {
        listOf(0 to "Until I delete them", 30 to "30 days", 90 to "90 days").forEachIndexed { i, (days, name) -> if (i > 0) Line(); Choice(name, if (days > 0) "Those with a star stay" else null, s.recordKeep == days) { set { it.copy(recordKeep = days) } } }
    }
    Section("Where they are")
    Card {
        Item("One encrypted file for each call", if (a.graph.tape.lasting) "In Documents on this phone, under a day and a time. Only this app opens it. They stay when the app is removed." else "In this app's own folder. They are deleted when the app is removed.", R.drawable.ic_folder)
        if (!a.graph.tape.lasting && Build.VERSION.SDK_INT < 29) {
            var asked by remember { mutableStateOf(false) }
            val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { asked = !asked }
            Line(); Item("Keep them in Documents", "Android asks for access to files. Then new recordings stay when the app is removed.", R.drawable.ic_save) { ask.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) }
        }
    }
    Say("They are not in the backup and not in your cloud. On a new phone, copy the files yourself and open them with your recovery key.", Type.bodySmall, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
}

/** On the page of a person or a group: whether calls with them are recorded. */
@Composable
fun RecordItem(chat: String) {
    val a = LocalActs.current
    val s by a.engine.settings.collectAsStateWithLifecycle()
    val told = rememberTold()
    var open by remember { mutableStateOf(false) }
    val voice = s.recordVoiceOf[chat]; val video = s.recordVideoOf[chat]
    fun say(x: Boolean?) = when (x) { null -> "as in settings"; true -> "always"; false -> "never" }
    Item("Record calls", if (voice == video) say(voice).replaceFirstChar(Char::uppercase) else "Voice: ${say(voice)} · Video: ${say(video)}", R.drawable.ic_record) { open = true }
    if (open) Sheet({ open = false }) {
        Column { // the sheet itself scrolls
            Say("Record calls", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp).semantics { heading() })
            @Composable fun kind(title: String, now: Boolean?, general: Int, film: Boolean) {
                Section(title)
                fun pick(x: Boolean?) = a.run { engine.save { it.recording(chat, film, x) } }
                Choice("As in settings", "Now: ${word(general)}", now == null) { pick(null) }
                Choice("Always", if (general == Recorded.NEVER) "Turns recording on, only for chosen people" else null, now == true) { told { pick(true) } }
                Choice("Never", null, now == false) { pick(false) }
            }
            kind("Voice calls", voice, s.recordVoice, false)
            kind("Video calls", video, s.recordVideo, true)
        }
    }
}
