package app.relay.worlds

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.relay.R
import app.relay.core.AtlasCard
import app.relay.core.AtlasFive
import app.relay.core.AtlasFive.Kind
import app.relay.core.AtlasMap
import app.relay.core.AtlasTime
import app.relay.ui.Btn
import app.relay.ui.Button
import app.relay.ui.IconBtn
import app.relay.ui.LocalActs
import app.relay.ui.PickChats
import app.relay.ui.Say
import app.relay.ui.Shape
import app.relay.ui.Tap
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.haptics
import kotlin.math.roundToInt

/** Five questions, one after the other. What was won stays after turning the phone. */
@Composable
internal fun AtlasFivePanel(d: AtlasDesk, number: Long, modifier: Modifier, onAgain: () -> Unit, onClose: () -> Unit) {
    val game = remember(number) { AtlasFive.of(d.atlas, number) }; val a = LocalActs.current; val feel = haptics()
    var at by rememberSaveable(number) { mutableIntStateOf(0) }; var sum by rememberSaveable(number) { mutableIntStateOf(0) }; var won by rememberSaveable(number) { mutableIntStateOf(-1) }; var picked by rememberSaveable(number) { mutableIntStateOf(-1) }; var note by rememberSaveable(number) { mutableStateOf("") }; var sending by rememberSaveable { mutableStateOf(false) }
    val q = game.all.getOrNull(at)
    fun count(n: Int, words: String) { won = n; sum += n; note = words; d.asking = false; feel.play(if (n >= 50) Tap.SEND else Tap.PICK) }
    LaunchedEffect(number, at, won < 0) { if (q == null) { d.asking = false; d.pin = null } else if (won < 0) { d.pin = null; d.asking = q.kind == Kind.PLACE; if (q.kind == Kind.YEAR) d.fly(1, q.card.x, q.card.y, 40f) else d.fly(if (q.kind == Kind.PLACE) q.card.year else d.year, 60f, AtlasMap.y(20f), 84f) } else d.fly(q.card.year, q.card.x, q.card.y, 40f) }
    androidx.compose.runtime.DisposableEffect(d) { onDispose { d.asking = false; d.pin = null } }
    Column(modifier.fillMaxWidth().clip(Shape.l).background(Ui.c.surface).semantics { liveRegion = LiveRegionMode.Polite }) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) { Say(if (q == null) "Five questions" else "Question ${at + 1} of ${game.all.size} · $sum points", Type.labelSmall, Modifier.weight(1f), Ui.c.text2); IconBtn(R.drawable.ic_close, "End the questions", onClick = onClose) }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 14.dp), Arrangement.spacedBy(8.dp)) {
            if (q == null) {
                Say("$sum of ${game.all.size * 100} points", Type.headline, Modifier.semantics { heading() }); Say(AtlasFive.praise(sum), Type.body)
                Button("Five more", Modifier.fillMaxWidth(), onClick = onAgain); Button("Tell somebody", Modifier.fillMaxWidth(), Btn.TONAL, icon = R.drawable.ic_share) { sending = true }; return@Column
            }
            val c = q.card
            when (q.kind) { Kind.YEAR -> Say("In which year was this?", Type.label, color = Ui.c.text2); Kind.PLACE -> Say("Where was this? Touch the map.", Type.label, color = Ui.c.text2); Kind.FIRST -> Say("Which of the two was first?", Type.titleSmall); Kind.TOGETHER -> Say("What happened at about the same time as this?", Type.label, color = Ui.c.text2) }
            if (q.kind != Kind.FIRST) Say(if (q.kind == Kind.PLACE) "${c.title}, ${c.date}" else c.title, Type.title, Modifier.semantics { heading() })
            q.choices.forEachIndexed { i, x -> AtlasChoice(x, won >= 0, i == q.right, i == picked) { picked = i; count(if (i == q.right) 100 else 0, if (i == q.right) "Right." else "Not this time.") } }
            if (won < 0) when (q.kind) {
                Kind.YEAR -> Button("I say ${AtlasTime.words(d.year)}", Modifier.fillMaxWidth()) { val y = d.year; count(AtlasFive.forYear(c, y), "It was ${c.date}. You: ${AtlasTime.words(y)}, ${offBy(c, y)}.") }
                Kind.PLACE -> { val p = d.pin; Button(if (p == null) "Touch the map first" else "It was here", Modifier.fillMaxWidth(), enabled = p != null) { if (p != null) { val km = AtlasFive.km(c.lat, c.lon, AtlasMap.lat(p.y), p.x); count(AtlasFive.forPlace(c, AtlasMap.lat(p.y), p.x), "It was in ${c.place}, ${if (km < 20) "right there" else "${(km / 10).roundToInt() * 10} km away"}.") } } }
                else -> {}
            } else {
                Say(note, Type.body); Say("$won points", Type.titleSmall); if (q.kind != Kind.TOGETHER && q.kind != Kind.FIRST) Say(c.text, Type.bodySmall)
                Button(if (at == game.all.size - 1) "See the result" else "Next question", Modifier.fillMaxWidth()) { won = -1; picked = -1; at++ }
            }
        }
    }
    if (sending) PickChats("Tell whom?", 5, { sending = false }) { ids -> sending = false; val words = "I won $sum of ${game.all.size * 100} points with five questions in the atlas of history. Play > Atlas of history > More > Five questions."; a.run { ids.forEach { chats.send(it, words) }; say("Sent.") } }
}

/** One answer to choose. Afterwards it says what it was, in words and not only by colour. */
@Composable
private fun AtlasChoice(c: AtlasCard, open: Boolean, right: Boolean, picked: Boolean, onPick: () -> Unit) =
    Row(Modifier.fillMaxWidth().clip(Shape.m).background(if (open && right) Ui.c.dyes[2].tint else Ui.c.surface2).clickable(!open, role = Role.Button, onClick = onPick).heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        AtlasKnot(c.kind, 22); Column(Modifier.weight(1f)) { Say(c.title, Type.label); Say(if (!open) c.place else "${c.date}${if (right) " · right" else if (picked) " · your choice" else ""}", Type.caption, color = Ui.c.text2) }
    }
