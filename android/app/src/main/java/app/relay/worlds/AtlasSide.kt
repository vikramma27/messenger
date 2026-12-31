package app.relay.worlds

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import app.relay.R
import app.relay.core.Atlas
import app.relay.core.AtlasCard
import app.relay.core.AtlasTime
import app.relay.ui.Btn
import app.relay.ui.Button
import app.relay.ui.Chip
import app.relay.ui.LocalActs
import app.relay.ui.Say
import app.relay.ui.Shape
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.fades
import kotlin.math.abs
import kotlinx.coroutines.flow.collectLatest

/** What happened at about the same time stands in one row, at most one card for each place. */
internal class AtlasBeat(val cards: List<AtlasCard?>) { val year = cards.firstNotNullOf { it }.year; val at = cards.firstNotNullOf { it }.at }

internal fun beats(all: Atlas, places: List<String>): List<AtlasBeat> {
    val out = ArrayList<AtlasBeat>(); var row = arrayOfNulls<AtlasCard>(places.size); var from = 0f; var any = false
    for (c in all.cards) { val i = places.indexOf(c.region); if (i < 0) continue
        if (any && (row[i] != null || c.at - from > 24f)) { out += AtlasBeat(row.toList()); row = arrayOfNulls(places.size); any = false }
        if (!any) { from = c.at; any = true }; row[i] = c }
    if (any) out += AtlasBeat(row.toList())
    return out
}

/** Two or three places on one cord of time. The wheel below pulls the cord, and a finger on the cord turns the wheel. */
@Composable
internal fun AtlasSide(d: AtlasDesk, onMap: (AtlasCard) -> Unit) {
    var said by rememberSaveable { mutableStateOf("ta,eu") }; val places = remember(said) { said.split(',').filter { it in Atlas.REGIONS } }; val a = LocalActs.current
    val rows = remember(d.atlas, places) { beats(d.atlas, places) }; val list = rememberLazyListState(rows.nearest(d.place)); val held by list.interactionSource.collectIsDraggedAsState(); var open by rememberSaveable { mutableStateOf<String?>(null) }
    var byHand by remember { mutableStateOf(false) } // else the wheel would pull the cord and the cord the wheel
    LaunchedEffect(held) { if (held) byHand = true }; LaunchedEffect(list) { snapshotFlow { list.isScrollInProgress }.collect { if (!it) byHand = false } }
    LaunchedEffect(rows) { snapshotFlow { d.place }.collectLatest { p -> if (!byHand && rows.isNotEmpty()) { val i = rows.nearest(p); if (i != list.firstVisibleItemIndex) list.scrollToItem(i) } } }
    LaunchedEffect(rows) { snapshotFlow { if (byHand) list.firstVisibleItemIndex else -1 }.collect { i -> if (i >= 0) rows.getOrNull(i)?.let { d.hold(); d.turn(it.at) } } }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), Arrangement.spacedBy(8.dp)) {
            Atlas.SHORT.forEach { (key, name) -> Chip(name, key in places) {
                if (key in places) { if (places.size > 2) said = (places - key).joinToString(",") else a.say("Two places at least stand side by side. Choose another one first.") }
                else said = (if (places.size == 3) places.drop(1) + key else places + key).joinToString(",")
            } }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val letters = LocalDensity.current.fontScale; val narrow = (maxWidth - 40.dp) / places.size < (118 * letters).dp
            Column(Modifier.fillMaxSize()) {
                if (!narrow) Row(Modifier.fillMaxWidth().padding(start = 34.dp, end = 10.dp, bottom = 4.dp), Arrangement.spacedBy(8.dp)) { places.forEachIndexed { i, p -> Say(Atlas.SHORT.getValue(p), Type.captionBold, Modifier.weight(1f), Ui.c.dyes[DYES[i]].solid) } }
                LazyColumn(Modifier.weight(1f).fillMaxWidth().fades(list), list, PaddingValues(bottom = 220.dp)) {
                    itemsIndexed(rows, key = { _, r -> r.cards.firstNotNullOf { it }.id }) { i, r -> AtlasBeatRow(r, places, narrow, i == 0, open, { open = if (open == it) null else it }, onMap) }
                }
            }
        }
    }
}

private val DYES = intArrayOf(0, 4, 2)
private fun List<AtlasBeat>.nearest(place: Float): Int = if (isEmpty()) 0 else indices.minBy { abs(this[it].at - place) }

@Composable
private fun AtlasBeatRow(r: AtlasBeat, places: List<String>, narrow: Boolean, first: Boolean, open: String?, onOpen: (String) -> Unit, onMap: (AtlasCard) -> Unit) {
    val c = Ui.c
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(end = 10.dp)) {
        // The cord, with a knot for this moment.
        Canvas(Modifier.width(34.dp).fillMaxHeight()) { val x = 17.dp.toPx(); val y = 20.dp.toPx(); drawLine(c.dyes[1].solid, Offset(x, if (first) y else 0f), Offset(x, size.height), 3.dp.toPx(), StrokeCap.Butt); drawCircle(c.bg, 8.dp.toPx(), Offset(x, y)); drawCircle(c.dyes[1].solid, 6.dp.toPx(), Offset(x, y)) }
        Column(Modifier.weight(1f).padding(vertical = 5.dp), Arrangement.spacedBy(6.dp)) {
            Say(AtlasTime.words(r.year), Type.labelSmall, color = c.text2)
            if (narrow) r.cards.forEachIndexed { i, k -> if (k != null) AtlasPiece(k, i, Atlas.SHORT[places[i]], open == k.id, { onOpen(k.id) }, { onMap(k) }) }
            else {
                val big = r.cards.indexOfFirst { it != null && it.id == open }
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { r.cards.forEachIndexed { i, k -> Box(Modifier.weight(1f)) { if (k != null) AtlasPiece(k, i, null, i == big, { onOpen(k.id) }, { onMap(k) }, brief = true) } } }
                if (big >= 0) { val k = r.cards[big]!!; AtlasWords(k, big) { onMap(k) } }
            }
        }
    }
}

/** One card on the cord. A touch opens it in its place. */
@Composable
private fun AtlasPiece(k: AtlasCard, at: Int, place: String?, open: Boolean, onOpen: () -> Unit, onMap: () -> Unit, brief: Boolean = false) {
    val dye = Ui.c.dyes[DYES[at]]
    Column(Modifier.fillMaxWidth().clip(Shape.s).background(dye.tint).clickable(onClickLabel = if (open) "Close" else "Open", onClick = onOpen).semantics { stateDescription = if (open) "Open" else "Closed" }.padding(10.dp), Arrangement.spacedBy(3.dp)) {
        if (place != null) Say(place, Type.captionBold, color = dye.solid)
        Say(k.title, Type.label); Say(k.date, Type.caption, color = Ui.c.text2)
        if (open && !brief) AtlasInner(k, onMap)
    }
}
/** The words of a card in a column too slim for them: below the row, from side to side. */
@Composable
private fun AtlasWords(k: AtlasCard, at: Int, onMap: () -> Unit) = Column(Modifier.fillMaxWidth().clip(Shape.s).background(Ui.c.dyes[DYES[at]].tint).padding(12.dp), Arrangement.spacedBy(3.dp)) { AtlasInner(k, onMap) }
@Composable
private fun AtlasInner(k: AtlasCard, onMap: () -> Unit) { Say(k.text, Type.bodySmall); AtlasSources(k); Button("Show on the map", kind = Btn.TEXT, small = true, icon = R.drawable.ic_map, onClick = onMap) }
