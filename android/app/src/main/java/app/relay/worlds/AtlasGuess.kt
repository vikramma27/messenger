package app.relay.worlds

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.relay.R
import app.relay.core.Atlas
import app.relay.core.AtlasCard
import app.relay.core.AtlasGuesses
import app.relay.core.AtlasSeed
import app.relay.core.AtlasTime
import app.relay.core.WorldCard
import app.relay.ui.Btn
import app.relay.ui.Button
import app.relay.ui.LocalActs
import app.relay.ui.PickChats
import app.relay.ui.Say
import app.relay.ui.Shape
import app.relay.ui.Type
import app.relay.ui.Ui
import kotlinx.coroutines.flow.first

/** Older apps show these words, and they end with this. */
internal const val ATLAS_NEWER = "\n\nTo guess here on the map, the newest version of the app is needed."
internal fun askWords(c: AtlasCard) = "In which year was this? ${c.title} (${c.place}). I have guessed already. Which year do you say?$ATLAS_NEWER"
internal fun answerWords(c: AtlasCard, first: Int, second: Int) = "“${c.title}”: you said ${AtlasTime.words(first)}, I said ${AtlasTime.words(second)}. It was ${c.date}. " + when (val w = AtlasTime.apart(c.year, first) - AtlasTime.apart(c.year, second)) { 0 -> "We are equally close."; else -> if (w > 0) "I am closer." else "You are closer." }

/** How far off a guess was. Where the year is not known exactly, a few years count for nothing. */
internal fun offBy(c: AtlasCard, guess: Int): String { val n = AtlasTime.apart(c.year, guess); return if (n == 0) "exactly right" else if (c.sure > 0 && n <= 10) "as good as right" else if (n == 1) "1 year off" else "$n years off" }

/** One question: alone, or between two. [own] is the guess of this person, [other] that of the other one; [first] is what a question that came brought along. */
@Stable
internal class AtlasRound(private val all: Atlas, id: String?, val key: String?, private val first: Int?, own: Int?, other: Int?, val asked: Boolean, private val had: MutableList<String>, val lost: Boolean) {
    var card by mutableStateOf(id?.let(all.byId::get)); private set
    var own by mutableStateOf(own); private set
    var other by mutableStateOf(other); private set
    /** The answer may be seen. The one who asked waits for the other one, and has seen the answer already. */
    val open get() = own != null
    /** Of this question somebody else waits for the answer. */
    var between by mutableStateOf(key != null); private set
    fun tie(year: Int) { own = year; other = first }
    fun next() { val c = all.toGuess(had); card = c; own = null; other = null; between = false; if (c != null) { had += c.id; if (had.size > 60) had.removeAt(0) } }
    fun leave() { card = null; own = null; other = null; between = false }
    companion object {
        fun saver(all: Atlas) = listSaver<AtlasRound, Any?>({ r -> listOf(r.card?.id, if (r.between) r.key else null, r.first, r.own, r.other, r.asked, ArrayList(r.had), r.lost) },
            { @Suppress("UNCHECKED_CAST") AtlasRound(all, it[0] as String?, it[1] as String?, it[2] as Int?, it[3] as Int?, it[4] as Int?, it[5] as Boolean, (it[6] as List<String>).toMutableList(), it[7] as Boolean) })
    }
}

@Composable
internal fun rememberRound(all: Atlas, seed: AtlasSeed?, chat: String, mine: Boolean): AtlasRound {
    val a = LocalActs.current
    val r = rememberSaveable(saver = AtlasRound.saver(all)) { when (seed) {
        is AtlasSeed.Question -> AtlasRound(all, seed.card, seed.key, seed.first, if (mine) seed.first else null, null, mine, mutableListOf(seed.card), all.byId[seed.card] == null)
        is AtlasSeed.Answer -> AtlasRound(all, seed.card, seed.key, null, if (mine) seed.second else seed.first, if (mine) seed.first else seed.second, false, mutableListOf(seed.card), all.byId[seed.card] == null)
        else -> AtlasRound(all, null, null, null, null, null, false, mutableListOf(), false)
    } }
    if (seed is AtlasSeed.Question && !mine) LaunchedEffect(seed) { AtlasGuesses.flow(a.engine, chat, seed.key).first()?.let { if (r.between && !r.open) r.tie(it) } } // guessed once before
    return r
}

@Composable
internal fun AtlasGuess(d: AtlasDesk, r: AtlasRound, chat: String, modifier: Modifier, onNext: () -> Unit) {
    val c = r.card; val a = LocalActs.current; var asks by rememberSaveable { mutableStateOf(false) }; var busy by remember { mutableStateOf(false) }
    LaunchedEffect(c, r.open) { if (c != null) { if (r.open && !r.asked) d.show(c) else d.fly(if (r.open) d.year else 1, c.x, c.y, 40f) } }
    Column(modifier.fillMaxWidth().clip(Shape.l).background(Ui.c.surface).verticalScroll(rememberScrollState()).padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(8.dp)) {
        if (c == null) {
            Say(if (r.lost) "This question is about a card that this version of the app does not have. After an update you can guess." else "There is nothing to guess.", Type.body)
            Button("Another question", Modifier.fillMaxWidth(), Btn.TONAL, onClick = onNext); return@Column
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { if (r.open) AtlasKnot(c.kind, 26); Say(c.place, Type.labelSmall, color = Ui.c.text2) }
        Say(c.title, Type.title, Modifier.semantics { heading() })
        val own = r.own; val other = r.other
        if (own == null) {
            Say(if (r.between) "In which year was this? The other one has guessed. You see it after your own guess." else "In which year was this? Turn the wheel. The realms on the map may help.", Type.body, color = Ui.c.text2)
            Button("I say ${AtlasTime.words(d.year)}", Modifier.fillMaxWidth(), busy = busy) {
                val y = d.year
                if (!r.between || r.key == null) r.tie(y) else { busy = true; a.run { try {
                    val counts = AtlasGuesses.keep(engine, chat, r.key, y); r.tie(counts); val first = r.other
                    if (first != null && chat.isNotEmpty() && counts == y) { chats.send(chat, answerWords(c, first, y), world = WorldCard(WorldCard.ATLAS, "Answer: ${c.title}".take(WorldCard.TITLE), AtlasSeed.Answer(c.id, r.key, first, y).text())); say("Your guess is sent.") }
                } finally { busy = false } } }
            }
        } else if (r.asked && other == null) {
            Say("You said ${AtlasTime.words(own)}. When the other one has guessed, the answer comes into the chat.", Type.body)
            Button("Another question", Modifier.fillMaxWidth(), Btn.TONAL, onClick = onNext)
        } else {
            Say("It was ${c.date}.", Type.titleSmall)
            Say("You: ${AtlasTime.words(own)}, ${offBy(c, own)}", Type.body)
            if (other != null) { Say("The other one: ${AtlasTime.words(other)}, ${offBy(c, other)}", Type.body); val w = AtlasTime.apart(c.year, own) - AtlasTime.apart(c.year, other); Say(if (w == 0) "Equally close." else if (w < 0) "You are closer." else "The other one is closer.", Type.titleSmall) }
            Say(c.text, Type.bodySmall); AtlasSources(c)
            if (!r.between) Button("Ask somebody the same", Modifier.fillMaxWidth(), Btn.TONAL, icon = R.drawable.ic_share) { asks = true }
            Button("Another question", Modifier.fillMaxWidth(), Btn.TONAL, onClick = onNext)
        }
    }
    val own = r.own
    if (asks && c != null && own != null) PickChats("Who shall guess?", 5, { asks = false }) { ids -> asks = false
        a.run { ids.forEach { chats.send(it, askWords(c), world = WorldCard(WorldCard.ATLAS, "In which year? ${c.title}".take(WorldCard.TITLE), AtlasSeed.Question(c.id, AtlasSeed.key(), own).text())) }; say("Sent. They guess before they see yours.") } }
}
