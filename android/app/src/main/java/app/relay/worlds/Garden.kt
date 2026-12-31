package app.relay.worlds

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.Garden
import app.relay.core.GardenGift
import app.relay.core.GardenJar
import app.relay.core.GardenNote
import app.relay.core.GardenShelf
import app.relay.core.GardenTag
import app.relay.core.newId
import app.relay.ui.Ask
import app.relay.ui.Btn
import app.relay.ui.Button
import app.relay.ui.Card
import app.relay.ui.Dyed
import app.relay.ui.Empty
import app.relay.ui.Field
import app.relay.ui.HEM_ROOM
import app.relay.ui.Hall
import app.relay.ui.IconBtn
import app.relay.ui.LocalActs
import app.relay.ui.LocalNav
import app.relay.ui.Say
import app.relay.ui.Section
import app.relay.ui.Shape
import app.relay.ui.Sheet
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.oneColumn
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// The small garden: the shelf with the gardens somebody keeps, the four beginnings, and one that was sent. The garden itself is in GardenRoom.kt.

internal val GARDEN_STARTS = listOf("Meadow", "Desert", "Island", "Pond")
internal fun aStart(start: Int) = (if (start == Garden.ISLAND) "An " else "A ") + GARDEN_STARTS[start].lowercase()
private val STARTS_NOTE = listOf(
    "Open grass with good and poor ground. Most gardens begin here.",
    "Dry sand around one spring. Every drop of rain counts.",
    "Land with the sea all around. Nobody can get out of the way.",
    "Water in the middle, and green shores that never dry out.",
)

/** [seed]: a garden that somebody sent; empty: the own ones. */
@Composable
fun GardenPage(seed: String) = Dyed(Ui.c.dyes[2]) {
    var open by rememberSaveable { mutableStateOf("") }
    if (open.isNotEmpty()) { BackHandler { open = "" }; GardenRoom(open) { open = "" } }
    else if (seed.isNotEmpty()) Sent(seed) { open = it }
    else Shelf { open = it }
}

/** A garden in a message: what the same number begins with. */
@Composable
internal fun GardenLook(seed: String, modifier: Modifier) {
    val gift = remember(seed) { GardenGift.read(seed) } ?: return
    Glasshouse("${gift.start}/${gift.number}", "${aStart(gift.start)} under glass", modifier.height(132.dp)) { morning(gift.start, gift.number) }
}

/** The first day, a little before noon: nobody should see a new garden in the dark first. */
private fun morning(start: Int, number: Int) = Garden(start, number).also { g -> repeat(Garden.DAY * 2 / 5) { g.step() } }

/** A still picture of a garden, made aside. Nothing stands there until it is ready. */
@Composable
private fun Glasshouse(key: Any, words: String, modifier: Modifier, garden: suspend () -> Garden?) {
    var room by remember { mutableStateOf(IntSize.Zero) }; val dp = LocalDensity.current.density
    val made by produceState<Bitmap?>(null, key, room) { if (room.width > 1 && room.height > 1) value = withContext(Dispatchers.Default) { garden()?.let { gardenPicture(it, room.width, room.height, dp) } } }
    Box(modifier.fillMaxWidth().clip(Shape.m).background(Ui.c.surface2).onSizeChanged { room = it }) { made?.let { Image(it.asImageBitmap(), words, Modifier.matchParentSize(), contentScale = ContentScale.Crop) } }
}

// ---- the shelf

@Composable
private fun Shelf(onOpen: (String) -> Unit) {
    val a = LocalActs.current; val nav = LocalNav.current; val shelf = remember { GardenShelf(a.engine) }
    val tags by remember { shelf.tags }.collectAsStateWithLifecycle(null)
    var new by rememberSaveable { mutableStateOf(-1) }; var away by remember { mutableStateOf<GardenTag?>(null) }
    Hall("Small garden", R.drawable.ic_auto_stories, Ui.dye, { nav.back() }) {
        val all = tags ?: return@Hall
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = HEM_ROOM, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item("what") { Say("Plants, grazers and hunters live here by themselves. You can look on, or reach in with rain, warmth, wind and seeds.", Type.body, Modifier.oneColumn().padding(horizontal = 4.dp), Ui.c.text2) }
            if (all.isNotEmpty()) item("own") { Section("Your gardens", side = 4.dp) }
            items(all, { it.id }) { t -> Jar(t, shelf, { onOpen(t.id) }) { away = t } }
            item("new") { Section("Begin a new one", side = 4.dp) }
            items(4, { "start$it" }) { s ->
                Card(Modifier.oneColumn(), out = 0.dp) { Column(Modifier.clickable(onClickLabel = "Begin", role = Role.Button) { if (all.size >= GardenShelf.MOST) a.say("There are ${GardenShelf.MOST} gardens already. Give one away first.") else new = s }.padding(12.dp), Arrangement.spacedBy(8.dp)) {
                    Glasshouse(s, aStart(s), Modifier.height(118.dp)) { morning(s, 7) }
                    Say(GARDEN_STARTS[s], Type.titleSmall, Modifier.padding(horizontal = 4.dp)); Say(STARTS_NOTE[s], Type.bodySmall, Modifier.padding(horizontal = 4.dp), Ui.c.text2)
                } }
            }
        }
    }
    if (new >= 0) NewGarden(new, { new = -1 }) { id -> new = -1; onOpen(id) }
    away?.let { t -> Ask("Give “${t.name}” away?", "The garden and everything that was written down in it are gone then. This cannot be undone.", "Give it away", onNo = { away = null }) { away = null; a.run { shelf.drop(t.id) } } }
}

@Composable
private fun Jar(t: GardenTag, shelf: GardenShelf, onOpen: () -> Unit, onAway: () -> Unit) = Card(Modifier.oneColumn(), out = 0.dp) {
    Column(Modifier.clickable(onClickLabel = "Open", role = Role.Button, onClick = onOpen).padding(12.dp), Arrangement.spacedBy(8.dp)) {
        Glasshouse("${t.id}/${t.left}", "${t.name}, as you left it", Modifier.height(150.dp)) { shelf.open(t.id)?.garden }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(horizontal = 4.dp)) { Say(t.name, Type.titleSmall, lines = 2); Say("Day ${t.day}. ${counted(t.grazers, "grazer")}, ${counted(t.hunters, "hunter")}", Type.bodySmall, color = Ui.c.text2) }
            IconBtn(R.drawable.ic_delete, "Give ${t.name} away", tint = Ui.c.text2, onClick = onAway)
        }
    }
}

internal fun counted(n: Int, one: String) = if (n == 0) "no ${one}s" else if (n == 1) "1 $one" else "$n ${one}s"

/** The name and the number of a new one. Whoever knows the number can grow the same. */
@Composable
private fun NewGarden(start: Int, onClose: () -> Unit, onMade: (String) -> Unit) = Sheet(onClose) {
    val a = LocalActs.current; val shelf = remember { GardenShelf(a.engine) }
    val luck = rememberSaveable { Random.nextInt(1000, 1_000_000).toString() }
    var number by rememberSaveable { mutableStateOf(luck) }; var name by rememberSaveable { mutableStateOf("${GARDEN_STARTS[start]} $luck") }; var busy by remember { mutableStateOf(false) }
    val n = number.toIntOrNull()?.takeIf { it in 1..Garden.NUMBERS }
    Column(Modifier.padding(horizontal = 20.dp).imePadding(), Arrangement.spacedBy(12.dp)) {
        Say("A new ${GARDEN_STARTS[start].lowercase()}", Type.title)
        Field(name, { name = it.take(60) }, "Name")
        Field(number, { t -> number = t.filter { it in '0'..'9' }.take(9) }, "Number", note = if (n == null) "A number from 1 to 999999999." else "The same number makes the same garden, on every phone.", bad = n == null, keyboard = KeyboardOptions(keyboardType = KeyboardType.Number))
        Button("Begin", enabled = n != null, busy = busy) { if (n != null && !busy) { busy = true; a.run { try { val j = GardenJar(newId(), GardenNote.clean(name).ifEmpty { GARDEN_STARTS[start] }, withContext(Dispatchers.Default) { morning(start, n) }); shelf.add(j); onMade(j.id) } finally { busy = false } } } }
    }
}

// ---- one that was sent

@Composable
private fun Sent(seed: String, onOpen: (String) -> Unit) {
    val a = LocalActs.current; val nav = LocalNav.current; val shelf = remember { GardenShelf(a.engine) }; val gift = remember(seed) { GardenGift.read(seed) }
    val tags by remember { shelf.tags }.collectAsStateWithLifecycle(null); var busy by remember { mutableStateOf(false) }
    Hall("A garden for you", R.drawable.ic_auto_stories, Ui.dye, { nav.back() }) {
        if (gift == null) return@Hall Empty("This garden cannot be opened", if (GardenGift.newer(seed)) "It was made with a newer version of the app. After an update you can grow it here." else "What came is damaged. Ask for it once more.", Modifier.padding(top = HEM_ROOM), "Your own gardens") { nav.replace(app.relay.ui.Page.Garden()) }
        val all = tags ?: return@Hall; val had = all.find { it.start == gift.start && it.number == gift.number }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).oneColumn().padding(start = 16.dp, end = 16.dp, top = HEM_ROOM, bottom = 32.dp).navigationBarsPadding(), Arrangement.spacedBy(14.dp)) {
            Glasshouse(seed, "How this garden begins", Modifier.height(210.dp).border(1.dp, Ui.c.line, Shape.m)) { morning(gift.start, gift.number) }
            Say("${GARDEN_STARTS[gift.start]}, number ${gift.number}", Type.title)
            Say("Yours begins exactly as theirs did, on the first day. As long as nobody reaches in, both go the same way, thread for thread." + (if (gift.day > 0) " Theirs has been kept until day ${gift.day}" + (if (gift.touched) ", and a hand reached into it." else ", untouched.") else ""), Type.body, color = Ui.c.text2)
            if (had != null) Button("Go on with yours, day ${had.day}") { onOpen(had.id) }
            Button(if (had == null) "Grow the same one" else "Begin it once more", kind = if (had == null) Btn.PRIMARY else Btn.OUTLINE, busy = busy) {
                if (!busy) { busy = true; a.run { try { val j = GardenJar(newId(), "${GARDEN_STARTS[gift.start]} ${gift.number}", withContext(Dispatchers.Default) { morning(gift.start, gift.number) }, gift = gift); shelf.add(j); onOpen(j.id) } finally { busy = false } } }
            }
        }
    }
}
