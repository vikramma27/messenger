package app.relay.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// The packs of moving emoji that do not lie in the app: each a pouch of linen with six of them sewn on. While one is fetched, a thread runs round its edge; when
// the thread has come round, the pack is here and lies in the shelf beside the emoji.

/** Loads a pack and says how it went. */
private fun Acts.loadPack(p: FreePack) = run {
    try { graph.freeSets.fetch(p.id); say("Loaded: ${p.name}. The pack lies beside the emoji now.") }
    catch (_: NotWhole) { say("The pack did not arrive as it should be, so it was thrown away. Try again later.") }
    catch (_: NotThere) { say("Our website does not have this pack at the moment. Try again later.") }
}

/** All packs of our website. [at]: the one it opens at, or "". */
@Composable
fun PacksPage(at: String) {
    val a = LocalActs.current; val nav = LocalNav.current; val sets = a.graph.freeSets; val c = LocalContext.current
    val packs by produceState(emptyList<FreePack>()) { sets.look(); value = sets.packs }
    val here by sets.here.collectAsStateWithLifecycle(); val going by sets.going.collectAsStateWithLifecycle()
    var sure by rememberSaveable { mutableStateOf<String?>(null) }; var drop by rememberSaveable { mutableStateOf<String?>(null) }; var shown by rememberSaveable { mutableStateOf(false) }
    val grid = rememberLazyGridState(); val dyes = Ui.c.dyes
    LaunchedEffect(packs) { val i = packs.indexOfFirst { it.id == at }; if (i >= 0 && !shown) { shown = true; grid.scrollToItem(i + 1) } }
    fun get(p: FreePack) { if (a.engine.media.metered()) sure = p.id else a.loadPack(p) }
    Hall("Sticker packs", R.drawable.ic_sticker, dyeOf("packs"), { nav.back() }) {
        LazyVerticalGrid(GridCells.Adaptive(320.dp), Modifier.weight(1f).fillMaxWidth(), grid, PaddingValues(start = 16.dp, end = 16.dp, top = HEM_ROOM, bottom = 32.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()), verticalArrangement = Arrangement.spacedBy(14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            item("words", { GridItemSpan(maxLineSpan) }) { Say("Moving emoji by Google. A pack comes once from our website, stays on this phone, and works without internet from then on. Whoever gets one from you needs no pack.", Type.body, Modifier.padding(horizontal = 4.dp), Ui.c.text2) }
            itemsIndexed(packs, { _, p -> p.id }) { i, p -> Pouch(p, dyes[i % dyes.size].solid, p.id in here, going[p.id], { get(p) }, { sets.stop(p.id) }) { drop = p.id } }
        }
    }
    packs.firstOrNull { it.id == sure }?.let { p -> Ask("Use mobile data for it?", "This phone is on mobile data now. The pack takes ${size(c, p.size)}.", "Load it", danger = false, onNo = { sure = null }) { sure = null; a.loadPack(p) } }
    packs.firstOrNull { it.id == drop }?.let { p -> Ask("Remove ${p.name}?", "You can load it again at any time.", "Remove", onNo = { drop = null }) { drop = null; a.run { graph.freeSets.drop(p.id) } } }
}

/** One pack. [share]: how much of it has come, null while nothing is on its way. */
@Composable
private fun Pouch(p: FreePack, thread: Color, here: Boolean, share: Float?, onLoad: () -> Unit, onStop: () -> Unit, onDrop: () -> Unit) {
    val a = LocalActs.current; val c = Ui.c; val context = LocalContext.current
    val six by produceState<ImageBitmap?>(null, p.id) { value = withContext(Dispatchers.IO) { runCatching { decode({ a.graph.freeSets.label(p) }, 576)?.asImageBitmap() }.getOrNull() } }
    val heavy = remember(p.id) { size(context, p.size) }
    Column(Modifier.fillMaxWidth().clip(Shape.m).cloth(linen()).seam(thread, c.text2, if (here) 1f else share ?: 0f).padding(16.dp), Arrangement.spacedBy(10.dp)) {
        Say(p.name, Type.titleSmall, Modifier.semantics { heading() }, c.text)
        Box(Modifier.fillMaxWidth().aspectRatio(6f)) { six?.let { Image(it, null, Modifier.matchParentSize(), contentScale = ContentScale.Fit) } }
        val words = "${p.all.size} that move, $heavy"
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Say(if (share != null) "${(share * 100).toInt()} % of $heavy" else if (here) "$words, on this phone" else words, Type.bodySmall, Modifier.weight(1f).then(if (share == null) Modifier else Modifier.semantics { progressBarRangeInfo = ProgressBarRangeInfo(share, 0f..1f) }), c.text)
            if (share != null) IconBtn(R.drawable.ic_close, "Stop loading ${p.name}", tint = c.text, onClick = onStop)
            else if (here) IconBtn(R.drawable.ic_delete, "Remove the pack ${p.name}", tint = c.text2, onClick = onDrop)
            else IconBtn(R.drawable.ic_download, "Load the pack ${p.name}", tint = c.text, onClick = onLoad)
        }
    }
}

/** The edge of a pouch: basted loosely, and sewn with [thread] as far as [share] goes. */
private fun Modifier.seam(thread: Color, loose: Color, share: Float) = drawWithCache {
    val in_ = 6.dp.toPx(); val r = 11.dp.toPx(); val edge = Path().apply { addRoundRect(RoundRect(in_, in_, size.width - in_, size.height - in_, CornerRadius(r))) }
    val long = PathMeasure().apply { setPath(edge, true) }; val sewn = Path()
    if (share > 0f) long.getSegment(0f, long.length * share.coerceAtMost(1f), sewn, true)
    val end = if (share > 0f) long.getPosition(long.length * share.coerceAtMost(1f)) else Offset.Unspecified
    val basted = Stroke(1.2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx()))); val firm = Stroke(3.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(9.dp.toPx(), 5.dp.toPx())))
    onDrawBehind { drawPath(edge, loose, 0.6f, basted); if (share > 0f) { drawPath(sewn, thread, style = firm); drawCircle(thread, 4.dp.toPx(), end) } }
}
