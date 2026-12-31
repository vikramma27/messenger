package app.relay.ui

import android.content.Context
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.ai.Assistant
import app.relay.ai.Rounds
import java.time.LocalDate
import java.time.ZoneId

/** What the suggestions above the text field do, what they have learned with each person, and how to take it away again. */
@Composable
fun LearnedPage() {
    val a = LocalActs.current; val nav = LocalNav.current; val c = LocalContext.current; val brain = a.graph.assistant
    val s by a.engine.settings.collectAsStateWithLifecycle()
    val places by remember { brain.placesFlow }.collectAsStateWithLifecycle(false)
    val yes = rememberPlaceYes()
    var all by remember { mutableStateOf<List<Assistant.Learned>?>(null) }
    var turn by remember { mutableIntStateOf(0) }; var ask by remember { mutableStateOf(false) }
    LaunchedEffect(turn, s.aiReplies) { all = if (s.aiReplies) brain.learned() else emptyList() }
    val dye = Ui.c.dyes[4]; val cloth = rememberCloth()
    PlaceStage("Suggested words", dye, Figure.Icon(R.drawable.ic_lightbulb), cloth = cloth, onBack = { nav.back() }, woven = true) {
        Threaded(cloth, dye.solid, inside = PaddingValues(top = HEM_ROOM, bottom = 32.dp), gap = 12.dp) {
            Card {
                Toggle("Suggest words", "Above the empty text field stand up to three sentences you usually write to this person: as an answer, or at this time of the day.", s.aiReplies) { x -> a.run { engine.save { it.copy(aiReplies = x) } } }
                if (s.aiReplies) { Line(); Toggle("Use my place", "What you write on arriving is ready when you arrive. The rough position is enough: it tells places some kilometres apart, not two in one street. No address and no track is kept, it looks only while the app is open, and nothing leaves this phone.", places) { x -> if (x) yes() else a.run { brain.places(false) } } }
            }
            Card { Toggle("You asked this before", "While you write a question: a quiet line leads to the day you asked much the same in this chat. It compares the words, only on this phone.", s.askedBefore) { x -> a.run { engine.save { it.copy(askedBefore = x) } } } }
            Say("This phone learns it by counting, from the messages in your chats. Nothing is sent anywhere. What you delete is forgotten, and hidden or disappearing chats are never learned from.", Type.bodySmall, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
            val list = all
            if (s.aiReplies && list != null) {
                if (list.isEmpty()) {
                    BareSign(Bare.LOOP, Modifier.fillMaxWidth().height(150.dp))
                    Say("Nothing learned yet", Type.title, Modifier.padding(horizontal = 20.dp))
                    Say("What you write on three different days to the same person will stand here.", Type.body, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
                }
                list.forEach { p ->
                    Section(p.name)
                    Card { p.all.forEachIndexed { i, k ->
                        if (i > 0) Line()
                        Item(k.text, usual(c, k), end = { IconBtn(R.drawable.ic_close, "Do not suggest “${k.text}”", tint = Ui.c.text2) { a.run { brain.refuseMark(p.chat.id, k.key) }; all = list.map { x -> if (x !== p) x else Assistant.Learned(x.chat, x.name, x.all - k) }.filter { it.all.isNotEmpty() } } })
                    } }
                }
                if (list.isNotEmpty()) Button("Forget everything", Modifier.padding(horizontal = 16.dp).fillMaxWidth(), Btn.OUTLINE) { ask = true }
            }
        }
    }
    if (ask) Ask("Forget everything?", "All that was learned goes, places too. Your messages stay. From now on it learns anew, from what you write after this.", "Forget", onNo = { ask = false }) { ask = false; all = emptyList(); a.run { brain.forgetAll() } }
}

private fun usual(c: Context, k: Rounds.Known) = (if (k.minute < 0) "At any time" else "Around " + clock(c, LocalDate.now().atStartOfDay(ZoneId.systemDefault()).plusMinutes(k.minute / 5 * 5L).toInstant().toEpochMilli())) + ", on ${k.days} days"
