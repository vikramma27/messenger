package app.relay.worlds

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.FileRow
import app.relay.core.FileState
import app.relay.core.Knot
import app.relay.core.KnotInside
import app.relay.core.Said
import app.relay.core.ThreadBook
import app.relay.core.Threads
import app.relay.ui.Acts
import app.relay.ui.Bobbin
import app.relay.ui.Btn
import app.relay.ui.Button
import app.relay.ui.Choice
import app.relay.ui.Field
import app.relay.ui.Glyph
import app.relay.ui.Line
import app.relay.ui.Loading
import app.relay.ui.LocalActs
import app.relay.ui.Picture
import app.relay.ui.Say
import app.relay.ui.Shape
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.YarnLine

internal fun kindOf(x: KnotInside?) = when (x?.kind) { KnotInside.PICTURE -> "A picture"; KnotInside.VOICE -> "Your voice"; KnotInside.QUESTION -> "A question"; KnotInside.CLUE -> "A clue"; KnotInside.POLL -> "A poll"; else -> "Words" }

/** What lay in a knot. [answers]: this person may answer here. */
@Composable
internal fun InsideView(b: ThreadBook, n: Int, k: Knot, x: KnotInside, said: List<Said>, me: String, names: Map<String, String>, answers: Boolean) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
    val a = LocalActs.current
    if (x.kind == KnotInside.PICTURE || x.kind == KnotInside.VOICE) { val f by remember(k.part) { a.dao.filesFlow(k.part) }.collectAsStateWithLifecycle(emptyList()); f.firstOrNull()?.let { if (x.kind == KnotInside.PICTURE) Sight(b, it, x.text) else Sound(b, it) } ?: Say("It is not on this phone yet. It is asked for.", Type.bodySmall, color = Ui.c.text2) }
    if (x.kind == KnotInside.CLUE) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Glyph(R.drawable.ic_lightbulb, tint = Ui.dye.solid, label = "A clue"); Say(x.text, Type.title, Modifier.weight(1f)) }
    else if (x.text.isNotEmpty()) Say(x.text, if (x.text.length <= 90) Type.title else Type.body)
    if (x.kind == KnotInside.QUESTION) Answering(b, n, k, said, me, names, answers)
    if (x.kind == KnotInside.POLL) Voting(b, n, k, x, said, me, answers)
}

@Composable
private fun Sight(b: ThreadBook, f: FileRow, words: String) {
    val a = LocalActs.current; val shape = if (f.width > 0 && f.height > 0) (f.width.toFloat() / f.height).coerceIn(0.6f, 2.2f) else 1.2f
    Box(Modifier.fillMaxWidth().aspectRatio(shape).clip(Shape.m).semantics { contentDescription = if (words.isEmpty()) "A picture" else "A picture: $words" }, Alignment.Center) { Picture(f, Modifier.fillMaxSize(), side = 1080); if (f.state != FileState.READY) Box(Modifier.fillMaxSize().clickable(onClickLabel = "Load") { a.run { bring(b, f) } }, Alignment.Center) { Loading(f, false, Ui.dye.solid) } }
}
private suspend fun Acts.bring(b: ThreadBook, f: FileRow) { if (engine.media.fetch(f.id) != FileState.READY) { engine.threads.heal(b.chat, b.id); say("The phone it came from is asked for it. It loads by itself as soon as that phone is online.") } }

@Composable
private fun Sound(b: ThreadBook, f: FileRow) {
    val a = LocalActs.current; val now by a.graph.voice.now.collectAsStateWithLifecycle(); val on = now?.takeIf { it.file.id == f.id }; val marks by a.graph.voice.marks.collectAsStateWithLifecycle(); val at = on?.at ?: marks[f.id]; val word = if (on?.playing == true) "Pause" else "Play"
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Bobbin(if (f.millis > 0) 1f - (at ?: 0L).toFloat() / f.millis else 1f, on?.playing == true, on?.speed ?: 1f, Ui.dye.solid, Ui.dye.onSolid, Modifier.size(48.dp).clip(Shape.full).clickable(onClickLabel = word) { if (f.state == FileState.READY) a.graph.voice.play(a.engine, f, b.chat, "Countdown", loose = true) else a.run { bring(b, f) } }) { if (f.state != FileState.READY) Loading(f, false, Ui.dye.onSolid) else Glyph(if (on?.playing == true) R.drawable.ic_pause else R.drawable.ic_play_arrow, tint = Ui.dye.onSolid, label = "$word the voice") }
        YarnLine(f.wave, f.millis, at, on?.playing == true, on?.speed ?: 1f, Ui.c.text, Ui.c.surface, Modifier.weight(1f)) { s -> a.graph.voice.seek(f, s) }
        Say("%d:%02d".format(f.millis / 60_000, f.millis / 1000 % 60), Type.meta, color = Ui.c.text2)
    }
}

@Composable
private fun Answering(b: ThreadBook, n: Int, k: Knot, said: List<Said>, me: String, names: Map<String, String>, may: Boolean) {
    val a = LocalActs.current; val old = said.find { it.who == me }?.text.orEmpty(); var text by rememberSaveable(k.part) { mutableStateOf("") }; var again by rememberSaveable(k.part) { mutableStateOf(false) }; var busy by remember { mutableStateOf(false) }
    if (old.isNotEmpty() && !again) { Told("Your answer", old); if (may) Button("Change it", kind = Btn.TEXT, small = true) { text = old; again = true } }
    else if (may) { Field(text, { text = it.take(Threads.ANSWER) }, "Your answer", single = false, lines = 4, note = if (b.chat == me) null else if (b.open) "Everybody here sees it." else "Only whoever made the countdown and whoever asked see it.", keyboard = KeyboardOptions(KeyboardCapitalization.Sentences))
        Button("Answer", Modifier.fillMaxWidth(), enabled = text.isNotBlank(), busy = busy) { if (!busy) { busy = true; a.run { try { engine.threads.answer(b.chat, b.id, n, text); again = false } finally { busy = false } } } } }
    val others = said.filter { it.who != me && it.text.isNotEmpty() }.sortedBy { it.at }; others.forEach { Told(names[it.who]?.replaceFirstChar(Char::uppercase) ?: "Somebody", it.text) }
    if (!may && others.isEmpty() && k.by == me) Say("No answer yet", Type.bodySmall, color = Ui.c.text2)
}
@Composable
private fun Told(who: String, text: String) = Column(Modifier.fillMaxWidth().clip(Shape.s).background(Ui.dye.tint).padding(horizontal = 12.dp, vertical = 8.dp)) { Say(who, Type.caption, color = Ui.c.text2); Say(text, Type.body) }

@Composable
private fun Voting(b: ThreadBook, n: Int, k: Knot, x: KnotInside, said: List<Said>, me: String, may: Boolean) {
    val a = LocalActs.current; val mine = said.find { it.who == me }?.picks.orEmpty(); val votes = x.options.indices.map { o -> said.count { o in Threads.picked(x, it.picks) } }; val all = said.count { Threads.picked(x, it.picks).isNotEmpty() }
    if (x.many) Say("Choose as many as you like", Type.caption, color = Ui.c.text2)
    Column(Modifier.clip(Shape.m).border(1.dp, Ui.c.line, Shape.m)) { x.options.forEachIndexed { i, o -> if (i > 0) Line(); val on = i in mine
        Choice(o, if (all == 0) null else "${votes[i]} of $all", on, enabled = may) { val p = if (x.many) (if (on) mine - i else mine + i) else listOf(i); if (p.isNotEmpty() && p != mine) a.run { engine.threads.answer(b.chat, b.id, n, picks = p) } } } }
}
